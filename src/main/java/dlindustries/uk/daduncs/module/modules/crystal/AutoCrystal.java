/*
 * This file is part of System Client (https://github.com/daduncs/system)
 * Website: https://download.daduncs.cloud/
 *
 * Copyright (c) 2024 - 2026 DLindustries and project contributors.
 *
 * System Client is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * System Client is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with System Client. If not, see <https://www.gnu.org/licenses/>.
 */

package dlindustries.uk.daduncs.module.modules.crystal;

import dlindustries.uk.daduncs.event.events.BlockBreakingListener;
import dlindustries.uk.daduncs.event.events.ItemUseListener;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.managers.InputContext;
import dlindustries.uk.daduncs.managers.SlotManager;
import dlindustries.uk.daduncs.mixin.KeyBindingAccessor;
import dlindustries.uk.daduncs.mixin.MinecraftClientAccessor;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.modules.client.ClickGUI;
import dlindustries.uk.daduncs.module.modules.sword.SilentHitbox;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.bind;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.*;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.SlimeEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.List;

public final class AutoCrystal extends Module implements TickListener, ItemUseListener, BlockBreakingListener {
	private static final double BOP_HARD_MAX_REACH = 3.0;
	private static final double BOP_HITBOX_INSET = 0.03;
	private static final double BOP_MAX_PREDICT_STEP = 0.8;
	private static final float BOP_MAX_STEP_PER_TICK = 60.0f;
	private static final int BOP_MAX_AIM_TICKS = 6;
	private static final double RELEASE_FALLBACK_MAX_ANGLE = 90.0;
	private static final int RELEASE_SPAWN_WAIT_TICKS = 4;
	private static final int RECENT_BREAK_IGNORE_TICKS = 2;

	private enum BopStage {
		IDLE,
		AIMING,
		HOLD_ATTACK,
		RETURNING
	}

	private record BopCandidate(EndCrystalEntity crystal, SilentHitbox.AimResult currentAim, boolean directAbove) {
	}
	private final bind activateKey = new bind(EncryptedString.of("Activate Key"), GLFW.GLFW_MOUSE_BUTTON_RIGHT, false)
			.setDescription(EncryptedString.of("Key that does the crystalling"));

	private final number placeDelay = new number(EncryptedString.of("Place Delay"), 0, 20, 3, 1);
	private final number breakDelay = new number(EncryptedString.of("Break Delay"), 0, 20, 2, 1);

	private final number placeChance = new number(EncryptedString.of("Place Chance"), 0, 100, 100, 1)
			.setDescription(EncryptedString.of("Randomization"));
	private final number breakChance = new number(EncryptedString.of("Break Chance"), 0, 100, 100, 1)
			.setDescription(EncryptedString.of("Randomization"));

	private final bool friendSafe = new bool(EncryptedString.of("Friend Safe"), true)
			.setDescription(EncryptedString.of("Doesn't crystal next to a friend"));
	private final bool stopOnKill = new bool(EncryptedString.of("Stop on Kill"), false)
			.setDescription(EncryptedString.of("Won't crystal if a dead player is nearby"));
	private final bool fakePunch = new bool(EncryptedString.of("Fake Punch"), false)
			.setDescription(EncryptedString.of("Will hit every entity and block if you miss a hitcrystal"));
	private final bool damageTick = new bool(EncryptedString.of("Damage Tick"), false)
			.setDescription(EncryptedString.of("Times your crystals for a perfect d-tap"));
	private final bool antiWeakness = new bool(EncryptedString.of("Anti-Weakness"), false)
			.setDescription(EncryptedString.of("Silently switches to a sword and then hits the crystal if you have weakness"));
	private final bool autoBop = new bool(EncryptedString.of("AutoBop"), false)
			.setDescription(EncryptedString.of("Silently breaks crystals on obsidian or bedrock surfaces you look at while holding the activate key"));

	private final number particleChance = new number(EncryptedString.of("Particle Chance"), 0, 100, 20, 1)
			.setDescription(EncryptedString.of("Adds block breaking particles to make it seem more legit from your POV (Only works with fake punch)"));

	private TimerUtils placeTimer = new TimerUtils();
	private TimerUtils breakTimer = new TimerUtils();
	public boolean crystalling;

	private boolean wasPressed;
	private boolean hasPlacedInHold;
	private boolean hasBrokenInHold;
	private int antiWeaknessRestoreSlot = -1;
	private int antiWeaknessSwordSlot = -1;

	private BopStage bopStage = BopStage.IDLE;
	private EndCrystalEntity bopTarget;
	private boolean bopReleaseBreak;
	private int bopStartTick = -1;
	private int bopLastStepTick = -1;
	private int bopReturnStartAge = -1;
	private float bopYaw;
	private float bopPitch;

	private BlockPos lastPlacedObsidianPos;
	private int lastPlacedTick = -1;
	private EndCrystalEntity lastAimedCrystal;
	private BlockPos pendingReleasePlacePos;
	private int pendingReleaseExpireAge = -1;
	private int depletedCrystalSlot = -1;
	private int pendingHotbarSlot = -1;
	private BlockPos queuedPlacement;
	private int lastBrokenCrystalId = -1;
	private int lastBrokenCrystalAge = -1;

	public AutoCrystal() {
		super(EncryptedString.of("Auto Crystal"),
				EncryptedString.of("Automatically crystals fast for you"),
				-1,
				Category.CRYSTAL);
		addSettings(activateKey, placeDelay, breakDelay, placeChance, breakChance, friendSafe, stopOnKill, fakePunch, damageTick, antiWeakness, autoBop, particleChance);
	}

	@Override
	public void onEnable() {
		pendingHotbarSlot = -1;
		queuedPlacement = null;
		eventManager.add(TickListener.class, this);
		eventManager.add(ItemUseListener.class, this);
		eventManager.add(BlockBreakingListener.class, this, 1);

		placeTimer.reset();
		breakTimer.reset();
		crystalling = false;
		wasPressed = false;
		hasPlacedInHold = false;
		hasBrokenInHold = false;
		antiWeaknessRestoreSlot = -1;
		antiWeaknessSwordSlot = -1;
		resetBop();
		resetReleaseTracking();
		super.onEnable();
	}

	@Override
	public void onDisable() {
		queuedPlacement = null;
		eventManager.remove(TickListener.class, this);
		eventManager.remove(ItemUseListener.class, this);
		eventManager.remove(BlockBreakingListener.class, this);
		if (bopStage != BopStage.IDLE && SilentRot.isOwnedBy(this)
				&& mc.player != null && mc.world != null
				&& mc.player.isAlive() && !mc.player.isDead()
				&& !mc.player.isSpectator() && !mc.player.isRiding()) {
			SilentRot.releaseGracefully(this);
		} else {
			SilentRot.stop(this);
		}
		restoreAntiWeaknessSlot();
		resetBop();
		resetReleaseTracking();
		crystalling = false;
		wasPressed = false;
		hasPlacedInHold = false;
		hasBrokenInHold = false;
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		pendingHotbarSlot = -1;
		queuedPlacement = null;
		SlotManager.cancel(this, false);
		SilentRot.stop(this);
		resetBop();
		resetReleaseTracking();
		placeTimer.reset();
		breakTimer.reset();
		crystalling = false;
		wasPressed = false;
		hasPlacedInHold = false;
		hasBrokenInHold = false;
		antiWeaknessRestoreSlot = -1;
		antiWeaknessSwordSlot = -1;
	}

	public boolean isAutoBopActive() {
		return bopStage != BopStage.IDLE;
	}

	static boolean manualHitPending() {
		var mc = net.minecraft.client.MinecraftClient.getInstance();
		if (!dlindustries.uk.daduncs.managers.InputContext.hasQueuedAttack()
				|| ((MinecraftClientAccessor) mc).getAttackCooldown() > 0) return false;
		WorldUtils.refreshCrosshairTarget();
		if (mc.crosshairTarget instanceof EntityHitResult hit)
			return !(hit.getEntity() instanceof EndCrystalEntity);
		var silent = dlindustries.uk.daduncs.System.INSTANCE.getModuleManager().getModule(SilentHitbox.class);
		return silent != null && silent.hasAttackTarget();
	}

	void yieldToManualHit() {
		SilentRot.stop(this);
		resetBop();
		clearPendingRelease();
	}

	public boolean hasPendingReleasePlace() {
		return pendingReleasePlacePos != null;
	}

	boolean isFinishingLastCrystal() {
		return depletedCrystalSlot >= 0 && (hasPendingReleasePlace() || isAutoBopActive())
				&& (antiWeaknessRestoreSlot == depletedCrystalSlot
					|| (mc.player.getInventory().getSelectedSlot() == depletedCrystalSlot
						&& mc.player.getMainHandStack().isEmpty()));
	}

	public void clearExternalState() {
		queuedPlacement = null;
		if (bopStage != BopStage.IDLE && SilentRot.isOwnedBy(this)
				&& mc.player != null && mc.world != null
				&& mc.player.isAlive() && !mc.player.isDead()
				&& !mc.player.isSpectator() && !mc.player.isRiding()) {
			SilentRot.releaseGracefully(this);
		} else {
			SilentRot.stop(this);
		}
		restoreAntiWeaknessSlot();
		resetBop();
		clearPendingRelease();
		crystalling = false;
		wasPressed = false;
		hasPlacedInHold = false;
		hasBrokenInHold = false;
		lastPlacedObsidianPos = null;
		lastPlacedTick = -1;
		lastAimedCrystal = null;
	}

	private void restoreAntiWeaknessSlot() {
		int restoreSlot = antiWeaknessRestoreSlot;
		int swordSlot = antiWeaknessSwordSlot;
		antiWeaknessRestoreSlot = -1;
		antiWeaknessSwordSlot = -1;
		if (SlotManager.isActive(this)) {
			SlotManager.cancel(this, true);
			return;
		}
		if (restoreSlot < 0 || restoreSlot > 8 || mc.player == null || mc.world == null) {
			return;
		}
		if (mc.player.getInventory().getSelectedSlot() != swordSlot || !WorldUtils.isSword(mc.player.getMainHandStack())) {
			return;
		}
		if (!mc.player.isUsingItem() && AntibanbyDaduncs.canSwapSlotNow() && !AntibanbyDaduncs.isSlotPending()) {
			InventoryUtils.setInvSlot(restoreSlot);
		}
	}

	public boolean hasPendingAntiWeaknessRestore() {
		return antiWeaknessRestoreSlot != -1;
	}

	@Override
	public void onBlockBreaking(BlockBreakingEvent event) {
		if (bopStage != BopStage.IDLE) {
			event.cancel();
		}
	}

	@Override
	public void onTick() {
		pendingHotbarSlot = -1;
		queuedPlacement = null;
		if (mc.player == null || mc.world == null) {
			SlotManager.cancel(this, false);
			if (bopStage != BopStage.IDLE) {
				SilentRot.stop(this);
				resetBop();
			}
			clearPendingRelease();
			wasPressed = false;
			crystalling = false;
			hasPlacedInHold = false;
			hasBrokenInHold = false;
			lastPlacedObsidianPos = null;
			lastPlacedTick = -1;
			lastAimedCrystal = null;
			antiWeaknessRestoreSlot = -1;
			antiWeaknessSwordSlot = -1;
			return;
		}

		if (mc.player.isSpectator() || !mc.player.isAlive() || mc.player.isDead() || mc.player.isRiding()) {
			SlotManager.cancel(this, false);
			if (bopStage != BopStage.IDLE) {
				SilentRot.stop(this);
				resetBop();
			}
			clearPendingRelease();
			wasPressed = false;
			crystalling = false;
			hasPlacedInHold = false;
			hasBrokenInHold = false;
			lastPlacedObsidianPos = null;
			lastPlacedTick = -1;
			lastAimedCrystal = null;
			antiWeaknessRestoreSlot = -1;
			antiWeaknessSwordSlot = -1;
			return;
		}

		if (mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused()) {
			if (bopStage != BopStage.IDLE) {
				if (SilentRot.isOwnedBy(this)) {
					SilentRot.set(bopYaw, bopPitch, this);
					bopStage = BopStage.RETURNING;
					bopTarget = null;
					bopReleaseBreak = false;
					bopReturnStartAge = -1;
				} else {
					resetBop();
				}
			}
			restoreAntiWeaknessSlot();
			clearPendingRelease();
			wasPressed = false;
			crystalling = false;
			hasPlacedInHold = false;
			hasBrokenInHold = false;
			lastPlacedObsidianPos = null;
			lastPlacedTick = -1;
			lastAimedCrystal = null;
			return;
		}

		if (antiWeaknessRestoreSlot != -1) {
			if (mc.player.getInventory().getSelectedSlot() != antiWeaknessSwordSlot || !WorldUtils.isSword(mc.player.getMainHandStack())) {
				SlotManager.cancel(this, false);
				antiWeaknessRestoreSlot = -1;
				antiWeaknessSwordSlot = -1;
			} else if (!mc.player.isUsingItem() && AntibanbyDaduncs.canSwapSlotNow() && !AntibanbyDaduncs.isSlotPending()) {
				if (SlotManager.isActive(this)) {
					SlotManager.cancel(this, true);
				} else if (InventoryUtils.setInvSlot(antiWeaknessRestoreSlot)) {
					antiWeaknessRestoreSlot = -1;
					antiWeaknessSwordSlot = -1;
				}
			}
		}

		// Wait for the actual selection. DtapSetup can call this while
		// disabled, in which case no hotbar callback is registered.
		if (isEnabled() && bopStage == BopStage.IDLE && antiWeaknessRestoreSlot == -1
				&& !isFinishingLastCrystal() && activationHeld()) {
			int slot = InputContext.queuedHotbarSlot();
			var inventory = mc.player.getInventory();
			if (slot >= 0 && slot != inventory.getSelectedSlot()
					&& (mc.player.getMainHandStack().isOf(Items.END_CRYSTAL)
					|| inventory.getStack(slot).isOf(Items.END_CRYSTAL))) {
				pendingHotbarSlot = slot;
				return;
			}
		}
		processHold();
	}

	public void onHotbarSelected(int slot) {
		if (slot != pendingHotbarSlot) return;
		pendingHotbarSlot = -1;
		processHold();
	}

	private boolean activationHeld() {
		boolean right = mc.isWindowFocused() && mc.getWindow() != null
				&& GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
		return right || (activateKey.getKey() != -1 && KeyUtils.isKeyPressed(activateKey.getKey()));
	}

	private void processHold() {
		long placeDelayMs = placeDelay.getValueLong() * 50L;
		long breakDelayMs = breakDelay.getValueLong() * 50L;

		if (ClickGUI.randomisedTiming.getValue()) {
			long variance = ClickGUI.variance.getValueLong();
			long randomOffset = (long) (Math.random() * variance);
			if (placeDelayMs > 0L) {
				placeDelayMs += randomOffset;
			}
			if (breakDelayMs > 0L) {
				breakDelayMs += randomOffset;
			}
		}

		boolean dontPlace = placeDelayMs > 0L && !placeTimer.hasReached(placeDelayMs);
		boolean dontBreak = breakDelayMs > 0L && !breakTimer.hasReached(breakDelayMs);

		WorldUtils.refreshCrosshairTarget();

		boolean blockedByGuard = (stopOnKill.getValue() && WorldUtils.isDeadBodyNearby())
				|| (friendSafe.getValue() && friendNear())
				|| mc.player.isUsingItem()
				|| (damageTick.getValue() && damageTickCheck());

		boolean isCrystalInHand = mc.player.getMainHandStack().isOf(Items.END_CRYSTAL);
		boolean isKeyDown = isCrystalInHand && activationHeld();
		boolean finishingLastCrystal = isFinishingLastCrystal();

		if ((isCrystalInHand || bopStage != BopStage.IDLE || finishingLastCrystal) && manualHitPending()) {
			yieldToManualHit();
			if (!isKeyDown && wasPressed) endCrystalHold();
			return;
		}

		if (bopStage != BopStage.IDLE) {
			if (!SilentRot.isAvailableTo(this)) {
				resetBop();
			} else {
				handleActiveBopTick(isCrystalInHand || finishingLastCrystal, isKeyDown, blockedByGuard, dontBreak);
				return;
			}
		}

		if (!isCrystalInHand && !finishingLastCrystal && antiWeaknessRestoreSlot == -1) {
			clearExternalState();
			return;
		}

		if (blockedByGuard) {
			crystalling = false;
			clearPendingRelease();
			if (!isKeyDown) {
				wasPressed = false;
				hasPlacedInHold = false;
				hasBrokenInHold = false;
				lastPlacedObsidianPos = null;
				lastPlacedTick = -1;
				lastAimedCrystal = null;
			}
			return;
		}

		if (!isKeyDown) {
			if (antiWeaknessRestoreSlot != -1 && WorldUtils.isSword(mc.player.getMainHandStack())) {
				return;
			}

			if (wasPressed) {
				if (!WorldUtils.isSword(mc.player.getMainHandStack())) {
					antiWeaknessRestoreSlot = -1;
				}
				boolean brokeDirect = false;
				if (SilentRot.isAvailableTo(this)) {
					if (!SilentRot.on()) {
						WorldUtils.refreshCrosshairTarget();
					}
					if (mc.crosshairTarget instanceof EntityHitResult hit) {
						Entity entity = hit.getEntity();
						if (!(entity instanceof EndCrystalEntity crystal && wasRecentlyBroken(crystal))) {
							brokeDirect = attemptBreakEntity(entity, true);
						}
					}
				}

				BlockPos placedPos = lastPlacedObsidianPos;
				int placedTick = lastPlacedTick;
				EndCrystalEntity aimedCrystal = lastAimedCrystal;

				endCrystalHold();

				if (!brokeDirect && isEnabled()) {
					if (!tryStartReleaseBreak(placedPos, aimedCrystal)
							&& placedPos != null
							&& mc.player.age - placedTick <= RELEASE_SPAWN_WAIT_TICKS
							&& isPlaceableCrystalSurface(placedPos)) {
						pendingReleasePlacePos = placedPos;
						pendingReleaseExpireAge = mc.player.age + RELEASE_SPAWN_WAIT_TICKS;
					}
				}
				return;
			}

			if (pendingReleasePlacePos != null) {
				handlePendingReleaseBreak();
			}
			return;
		}

		clearPendingRelease();

		boolean isFirstPlace = !hasPlacedInHold;
		boolean isFirstBreak = !hasBrokenInHold;
		wasPressed = true;
		crystalling = true;

		if (!SilentRot.isAvailableTo(this)) {
			return;
		}

		WorldUtils.refreshCrosshairTarget();

		if (mc.player.getMainHandStack().getItem() != Items.END_CRYSTAL)
			return;

		if (mc.crosshairTarget instanceof EntityHitResult entityHit && entityHit.getEntity() instanceof EndCrystalEntity crystal && isValidBopTarget(crystal)) {
			lastAimedCrystal = crystal;
		}

		int randomInt = MathUtils.randomInt(1, 100);

		if (mc.crosshairTarget instanceof BlockHitResult hit) {
			if (mc.crosshairTarget.getType() == HitResult.Type.BLOCK) {

				if ((!dontPlace || isFirstPlace) && randomInt <= placeChance.getValueInt()
						&& mc.interactionManager != null && !mc.interactionManager.isBreakingBlock()
						&& isPlaceableCrystalSurface(hit.getBlockPos())
						&& CrystalUtils.canPlaceCrystalClientAssumeObsidian(hit.getBlockPos())) {
					// A fresh click, including one delegated by DtapSetup, runs
					// after the cooldown decrement and records its own result.
					if (((KeyBindingAccessor) mc.options.useKey).getTimesPressed() > 0) {
						queuedPlacement = hit.getBlockPos().toImmutable();
						return;
					}
					if (isEnabled() && (InputContext.hasQueuedAttack() || AntibanbyDaduncs.hasPendingInventoryKey()
							|| AntibanbyDaduncs.hasBlockedPendingSlotSync())) return;
					if (AntibanbyDaduncs.canInteractBlockNow(Hand.MAIN_HAND, hit)
							&& !AntibanbyDaduncs.isSlotPending() && WorldUtils.placeBlock(hit, true)) {
						recordPlacement(hit);
						if (!wasPressed) return;
					}
				}

				if (isEnabled() && autoBop.getValue() && (!dontBreak || isFirstBreak) && tryStartAutoBop(hit)) {
					return;
				}

				if (fakePunch.getValue()) {
					if (!dontBreak && randomInt <= breakChance.getValueInt()) {

						if (BlockUtils.isBlock(hit.getBlockPos(), Blocks.OBSIDIAN) || BlockUtils.isBlock(hit.getBlockPos(), Blocks.BEDROCK))
							return;

						if (((MinecraftClientAccessor) mc).getAttackCooldown() > 0 || !canFakePunchBlock(hit.getBlockPos()))
							return;

						boolean manualAttackPending = mc.options != null && mc.options.attackKey != null
								&& (mc.options.attackKey.isPressed()
										|| ((dlindustries.uk.daduncs.mixin.KeyBindingAccessor) mc.options.attackKey).getTimesPressed() > 0);
						if (!manualAttackPending && mc.interactionManager != null && !AntibanbyDaduncs.isSlotPending()) {
							if (!mc.interactionManager.isBreakingBlock() && AntibanbyDaduncs.canStartStopDigNow()) {
								if (mc.interactionManager.attackBlock(hit.getBlockPos(), hit.getSide())) {
									mc.player.swingHand(Hand.MAIN_HAND);
									breakTimer.reset();
								}
							}
						}
					}
				}
			}

			if (mc.crosshairTarget.getType() == HitResult.Type.MISS) {
				if (fakePunch.getValue()) {
					if (!dontBreak && randomInt <= breakChance.getValueInt()) {
						boolean manualAttackPending = mc.options != null && mc.options.attackKey != null
								&& (mc.options.attackKey.isPressed()
										|| ((dlindustries.uk.daduncs.mixin.KeyBindingAccessor) mc.options.attackKey).getTimesPressed() > 0);
						if (!manualAttackPending
								&& mc.interactionManager != null
								&& !mc.interactionManager.isBreakingBlock()
								&& ((MinecraftClientAccessor) mc).getAttackCooldown() == 0
								&& AntibanbyDaduncs.canSwingAirNow()) {
							if (mc.interactionManager.hasLimitedAttackSpeed())
								mc.attackCooldown = 10;

							mc.player.resetTicksSince();
							mc.player.swingHand(Hand.MAIN_HAND);

							breakTimer.reset();
						}
					}
				}
			}
		}

		randomInt = MathUtils.randomInt(1, 100);

		if (mc.crosshairTarget instanceof EntityHitResult hit) {
			boolean breakReady = !dontBreak || (isFirstBreak && hit.getEntity() instanceof EndCrystalEntity);
			if (breakReady && randomInt <= breakChance.getValueInt()) {
				attemptBreakEntity(hit.getEntity(), false);
			}
		}
	}

	boolean hasQueuedPlacement() {
		return queuedPlacement != null && !InputContext.isModuleUse()
				&& mc.crosshairTarget instanceof BlockHitResult pending
				&& pending.getType() == HitResult.Type.BLOCK && queuedPlacement.equals(pending.getBlockPos());
	}

	public void onManualPlacement(BlockHitResult hit) {
		if (queuedPlacement == null || !queuedPlacement.equals(hit.getBlockPos())) return;
		queuedPlacement = null;
		recordPlacement(hit);
	}

	private void recordPlacement(BlockHitResult hit) {
		placeTimer.reset();
		hasPlacedInHold = true;
		lastPlacedObsidianPos = hit.getBlockPos().toImmutable();
		lastPlacedTick = mc.player.age;
		if (mc.player.getMainHandStack().isEmpty()) {
			depletedCrystalSlot = mc.player.getInventory().getSelectedSlot();
			pendingReleasePlacePos = lastPlacedObsidianPos;
			pendingReleaseExpireAge = lastPlacedTick + RELEASE_SPAWN_WAIT_TICKS;
			endCrystalHold();
		}
	}

	private void endCrystalHold() {
		placeTimer.reset();
		breakTimer.reset();
		crystalling = false;
		wasPressed = false;
		hasPlacedInHold = false;
		hasBrokenInHold = false;
		lastPlacedObsidianPos = null;
		lastPlacedTick = -1;
		lastAimedCrystal = null;
	}

	private void handleActiveBopTick(boolean canContinueBop, boolean isKeyDown, boolean blockedByGuard, boolean dontBreak) {
		if (!isKeyDown && wasPressed) {
			if (bopStage == BopStage.AIMING && isEnabled() && canContinueBop && !blockedByGuard) {

				bopReleaseBreak = true;
			}
			endCrystalHold();
		}

		if (mc.player.hasVehicle()) {
			SilentRot.stop(this);
			resetBop();
			return;
		}

		if (!canContinueBop && antiWeaknessRestoreSlot == -1) {
			clearPendingRelease();
			crystalling = false;
			wasPressed = false;
			hasPlacedInHold = false;
			hasBrokenInHold = false;
			lastPlacedObsidianPos = null;
			lastPlacedTick = -1;
			lastAimedCrystal = null;
			if (bopStage != BopStage.RETURNING) {
				beginBopReturning();
			} else {
				stepBopReturn();
			}
			return;
		}

		if (mc.player.isUsingItem()) {
			if (bopStage != BopStage.RETURNING) {
				beginBopReturning();
			} else {
				stepBopReturn();
			}
			return;
		}

		switch (bopStage) {
			case AIMING -> handleBopAimingTick(isKeyDown, blockedByGuard, dontBreak);
			case HOLD_ATTACK -> handleBopHoldAttackTick();
			case RETURNING -> stepBopReturn();
			case IDLE -> {
			}
		}
	}

	private boolean tryStartAutoBop(BlockHitResult hit) {
		if (!canStartSilentBop()) return false;

		BlockPos basePos = hit.getBlockPos();
		if (!isPlaceableCrystalSurface(basePos)) return false;

		float gcd = SilentHitbox.computeGcd(RotationUtils.getSensitivity());
		float startYaw = getSilentStartYaw();
		float startPitch = getSilentStartPitch();

		BopCandidate candidate = findAutoBopCandidate(basePos, startYaw, startPitch, gcd, false);
		if (candidate == null) return false;

		if (MathUtils.randomInt(1, 100) > breakChance.getValueInt()) {
			return false;
		}

		beginSilentBop(candidate, startYaw, startPitch, gcd, false);

		return true;
	}

	private boolean tryStartReleaseBreak(BlockPos placedPos, EndCrystalEntity aimedCrystal) {
		if (!canStartSilentBop()) return false;

		float gcd = SilentHitbox.computeGcd(RotationUtils.getSensitivity());
		float startYaw = getSilentStartYaw();
		float startPitch = getSilentStartPitch();

		BopCandidate candidate = findReleaseBopCandidate(placedPos, aimedCrystal, startYaw, startPitch, gcd);
		if (candidate == null) return false;

		beginSilentBop(candidate, startYaw, startPitch, gcd, true);

		return true;
	}

	private void handlePendingReleaseBreak() {
		if ((!isEnabled() && !isFinishingLastCrystal())
				|| pendingReleasePlacePos == null
				|| mc.player.age > pendingReleaseExpireAge
				|| !isPlaceableCrystalSurface(pendingReleasePlacePos)) {
			clearPendingRelease();
			return;
		}

		if (!canStartSilentBop()) return;

		float gcd = SilentHitbox.computeGcd(RotationUtils.getSensitivity());
		float startYaw = getSilentStartYaw();
		float startPitch = getSilentStartPitch();

		BopCandidate candidate = findAutoBopCandidate(pendingReleasePlacePos, startYaw, startPitch, gcd, true);
		if (candidate == null || (depletedCrystalSlot >= 0 && !candidate.directAbove())) return;

		beginSilentBop(candidate, startYaw, startPitch, gcd, true);
		clearPendingRelease();
	}

	private boolean canStartSilentBop() {
		if (mc.player == null || mc.player.hasVehicle()) return false;
		if (mc.player.getMainHandStack().contains(DataComponentTypes.PIERCING_WEAPON)) return false;
		if (mc.interactionManager == null || mc.interactionManager.isBreakingBlock()) return false;
		if (((MinecraftClientAccessor) mc).getAttackCooldown() > 0) return false;
		if (!SilentRot.isAvailableTo(this)) return false;
		return !AntibanbyDaduncs.isInventoryOpenReserved()
				&& !AntibanbyDaduncs.hasPendingInventoryKey()
				&& !AntibanbyDaduncs.isSlotPending()
				&& !AntibanbyDaduncs.isActionSent()
				&& AntibanbyDaduncs.canAttackNow();
	}

	private float getSilentStartYaw() {
		return AntibanbyDaduncs.hasSentRotation()
				? AntibanbyDaduncs.getLastSentYaw()
				: mc.player.getYaw();
	}

	private float getSilentStartPitch() {
		return AntibanbyDaduncs.hasSentRotation()
				? MathHelper.clamp(AntibanbyDaduncs.getLastSentPitch(), -90.0f, 90.0f)
				: MathHelper.clamp(mc.player.getPitch(), -90.0f, 90.0f);
	}

	private void beginSilentBop(BopCandidate candidate, float startYaw, float startPitch, float gcd, boolean releaseBreak) {
		bopYaw = startYaw;
		bopPitch = startPitch;
		bopTarget = candidate.crystal();
		bopReleaseBreak = releaseBreak;
		bopStartTick = mc.player.age;
		bopLastStepTick = -1;
		bopReturnStartAge = -1;
		bopStage = BopStage.AIMING;

		stepBopToward(candidate.currentAim().yaw(), candidate.currentAim().pitch(), gcd);
		double effectiveReach = getBopEffectiveReach();
		if (((MinecraftClientAccessor) mc).getAttackCooldown() == 0
				&& WorldUtils.doesRaycastHitEntity(mc.player, bopTarget, bopYaw, bopPitch, effectiveReach)
				&& tryBopAttack(bopTarget, releaseBreak)) {
			return;
		}

	}

	private void handleBopAimingTick(boolean isKeyDown, boolean blockedByGuard, boolean dontBreak) {
		if (!SilentRot.isOwnedBy(this)) {
			resetBop();
			return;
		}
		if (mc.player.hasVehicle()) {
			SilentRot.stop(this);
			resetBop();
			return;
		}

		boolean releaseMode = bopReleaseBreak;
		boolean invalidState = (!isEnabled() && !isFinishingLastCrystal())
				|| blockedByGuard
				|| mc.interactionManager == null
				|| mc.interactionManager.isBreakingBlock()
				|| mc.player.getMainHandStack().contains(DataComponentTypes.PIERCING_WEAPON)
				|| !isValidBopTarget(bopTarget)
				|| (friendSafe.getValue() && isFriendNearPos(bopTarget.getEntityPos()))
				|| (bopStartTick >= 0 && mc.player.age - bopStartTick > BOP_MAX_AIM_TICKS);

		if (!releaseMode) {
			invalidState = invalidState
					|| !autoBop.getValue()
					|| !isKeyDown
					|| !isStillTargetingBopCrystal(bopTarget);
		}

		if (invalidState) {
			beginBopReturning();
			return;
		}

		double effectiveReach = getBopEffectiveReach();
		float gcd = SilentHitbox.computeGcd(RotationUtils.getSensitivity());
		boolean breakAllowed = releaseMode || !dontBreak || !hasBrokenInHold;

		if (WorldUtils.doesRaycastHitEntity(mc.player, bopTarget, bopYaw, bopPitch, effectiveReach)) {
			SilentRot.set(bopYaw, bopPitch, this);
			if (breakAllowed && ((MinecraftClientAccessor) mc).getAttackCooldown() == 0) {
				tryBopAttack(bopTarget, releaseMode);
			}
			return;
		}

		EndCrystalEntity target = bopTarget;
		Vec3d eyePos = mc.player.getEyePos();
		Box box = target.getBoundingBox();

		SilentHitbox.AimResult updated = SilentHitbox.findMinimalAim(
				eyePos,
				bopYaw,
				bopPitch,
				box,
				effectiveReach,
				gcd,
				BOP_HITBOX_INSET,
				(yaw, pitch) -> WorldUtils.doesRaycastHitEntity(mc.player, target, yaw, pitch, effectiveReach)
		);

		if (updated != null) {
			stepBopToward(updated.yaw(), updated.pitch(), gcd);
			if (breakAllowed
					&& ((MinecraftClientAccessor) mc).getAttackCooldown() == 0
					&& WorldUtils.doesRaycastHitEntity(mc.player, target, bopYaw, bopPitch, effectiveReach)) {
				tryBopAttack(target, releaseMode);
			}
			return;
		}

		beginBopReturning();
	}

	private boolean tryBopAttack(EndCrystalEntity target, boolean forceBreak) {
		if (!attemptBreakEntity(target, forceBreak)) {
			return false;
		}

		SilentRot.set(bopYaw, bopPitch, this);
		bopReturnStartAge = mc.player.age + 1;
		bopTarget = null;
		bopReleaseBreak = false;
		bopStage = BopStage.HOLD_ATTACK;
		return true;
	}

	private void handleBopHoldAttackTick() {
		if (!SilentRot.isOwnedBy(this)) {
			resetBop();
			return;
		}
		if (mc.player.age < bopReturnStartAge) {
			SilentRot.set(bopYaw, bopPitch, this);
			return;
		}
		beginBopReturning();
	}

	private void beginBopReturning() {
		bopTarget = null;
		bopReleaseBreak = false;
		bopStage = BopStage.RETURNING;
		stepBopReturn();
	}

	private void stepBopReturn() {
		if (!SilentRot.isOwnedBy(this)) {
			resetBop();
			return;
		}
		float camYaw = mc.player.getYaw();
		float camPitch = MathHelper.clamp(mc.player.getPitch(), -90.0f, 90.0f);
		float diffY = MathHelper.wrapDegrees(camYaw - bopYaw);
		float diffP = camPitch - bopPitch;

		float gcd = SilentHitbox.computeGcd(RotationUtils.getSensitivity());
		if (Math.abs(diffY) <= gcd * 0.5f && Math.abs(diffP) <= gcd * 0.5f) {
			SilentRot.stop(this);
			resetBop();
			return;
		}

		stepBopToward(camYaw, camPitch, gcd);

		if (Math.abs(MathHelper.wrapDegrees(camYaw - bopYaw)) <= gcd * 0.5f
				&& Math.abs(camPitch - bopPitch) <= gcd * 0.5f) {
			SilentRot.stop(this);
			resetBop();
		}
	}

	private void stepBopToward(float targetYaw, float targetPitch, float gcd) {
		if (bopLastStepTick == mc.player.age) {
			SilentRot.set(bopYaw, bopPitch, this);
			return;
		}
		bopLastStepTick = mc.player.age;

		float[] next = SilentHitbox.stepGcdAngle(bopYaw, bopPitch, targetYaw, targetPitch, gcd, BOP_MAX_STEP_PER_TICK);
		bopYaw = next[0];
		bopPitch = next[1];

		SilentRot.set(bopYaw, bopPitch, this);
	}

	private BopCandidate findReleaseBopCandidate(BlockPos placedPos, EndCrystalEntity aimedCrystal, float fromYaw, float fromPitch, float gcd) {

		if (mc.crosshairTarget instanceof BlockHitResult hit
				&& hit.getType() == HitResult.Type.BLOCK
				&& isPlaceableCrystalSurface(hit.getBlockPos())) {
			BopCandidate onCrosshairObi = findAutoBopCandidate(hit.getBlockPos(), fromYaw, fromPitch, gcd, true);
			if (onCrosshairObi != null) return onCrosshairObi;
		}

		if (placedPos != null && isPlaceableCrystalSurface(placedPos)) {
			BopCandidate onPlacedObi = findAutoBopCandidate(placedPos, fromYaw, fromPitch, gcd, true);
			if (onPlacedObi != null) return onPlacedObi;
		}

		if (isValidBopTarget(aimedCrystal) && !wasRecentlyBroken(aimedCrystal)) {
			BopCandidate fromAimed = buildBopCandidate(aimedCrystal, fromYaw, fromPitch, gcd, true);
			if (fromAimed != null) return fromAimed;
		}

		double effectiveReach = getBopEffectiveReach();
		Box searchBox = mc.player.getBoundingBox().expand(effectiveReach + 2.0);
		List<EndCrystalEntity> nearby = mc.world.getEntitiesByClass(
				EndCrystalEntity.class,
				searchBox,
				c -> isValidBopTarget(c) && !wasRecentlyBroken(c)
		);
		BopCandidate best = null;
		for (EndCrystalEntity crystal : nearby) {
			BopCandidate cand = buildBopCandidate(crystal, fromYaw, fromPitch, gcd, false);
			if (cand == null || cand.currentAim().cursorDistance() > RELEASE_FALLBACK_MAX_ANGLE) continue;
			if (best == null || cand.currentAim().cursorDistance() < best.currentAim().cursorDistance()) {
				best = cand;
			}
		}
		return best;
	}

	private BopCandidate findAutoBopCandidate(BlockPos basePos, float fromYaw, float fromPitch, float gcd, boolean skipRecentlyBroken) {
		BlockPos above = basePos.up();
		Box checkBox = crystalPlacementBox(basePos);
		List<EndCrystalEntity> crystals = mc.world.getEntitiesByClass(
				EndCrystalEntity.class,
				checkBox,
				c -> isValidBopTarget(c) && (!skipRecentlyBroken || !wasRecentlyBroken(c))
		);
		if (crystals.isEmpty()) return null;

		BopCandidate best = null;
		for (EndCrystalEntity crystal : crystals) {
			boolean directAbove = crystal.getBlockPos().equals(above);
			BopCandidate cand = buildBopCandidate(crystal, fromYaw, fromPitch, gcd, directAbove);
			if (cand == null) continue;
			if (best == null
					|| (directAbove && !best.directAbove())
					|| (directAbove == best.directAbove() && cand.currentAim().cursorDistance() < best.currentAim().cursorDistance())) {
				best = cand;
			}
		}

		return best;
	}

	private BopCandidate buildBopCandidate(EndCrystalEntity crystal, float fromYaw, float fromPitch, float gcd, boolean directAbove) {
		if (crystal == null || (friendSafe.getValue() && isFriendNearPos(crystal.getEntityPos()))) return null;

		double effectiveReach = getBopEffectiveReach();
		if (WorldUtils.getEyeToBoxDistance(mc.player, crystal) > effectiveReach) return null;

		Vec3d eyePos = mc.player.getEyePos();
		Vec3d playerStep = getPlayerStep(mc.player);
		double dynamicInset = SilentHitbox.computeDynamicInset(Math.hypot(playerStep.x, playerStep.z));

		Box crystalBox = crystal.getBoundingBox();
		SilentHitbox.AimResult currentAim = SilentHitbox.findMinimalAim(
				eyePos,
				fromYaw,
				fromPitch,
				crystalBox,
				effectiveReach,
				gcd,
				dynamicInset,
				(yaw, pitch) -> WorldUtils.doesRaycastHitEntity(mc.player, crystal, yaw, pitch, effectiveReach)
		);
		if (currentAim == null) return null;

		return new BopCandidate(crystal, currentAim, directAbove);
	}

	private boolean isPlaceableCrystalSurface(BlockPos basePos) {
		if (mc.world == null || basePos == null) return false;
		return (BlockUtils.isBlock(basePos, Blocks.OBSIDIAN) || BlockUtils.isBlock(basePos, Blocks.BEDROCK))
				&& mc.world.isAir(basePos.up());
	}

	private boolean isStillTargetingBopCrystal(EndCrystalEntity target) {
		if (mc.crosshairTarget instanceof EntityHitResult entityHit && entityHit.getEntity() == target) {
			return true;
		}
		if (mc.crosshairTarget instanceof BlockHitResult blockHit && blockHit.getType() == HitResult.Type.BLOCK) {
			BlockPos pos = blockHit.getBlockPos();
			if (isPlaceableCrystalSurface(pos)) {
				return target.getBoundingBox().intersects(crystalPlacementBox(pos));
			}
		}
		return false;
	}

	private boolean isValidBopTarget(Entity entity) {
		return entity instanceof EndCrystalEntity crystal
				&& !crystal.isRemoved()
				&& crystal.isAlive()
				&& crystal.canHit()
				&& !crystal.isInvulnerable();
	}

	private double getBopEffectiveReach() {
		if (mc.player == null) return BOP_HARD_MAX_REACH;
		return Math.min(BOP_HARD_MAX_REACH, mc.player.getEntityInteractionRange());
	}

	private void resetBop() {
		depletedCrystalSlot = -1;
		bopStage = BopStage.IDLE;
		bopTarget = null;
		bopReleaseBreak = false;
		bopStartTick = -1;
		bopLastStepTick = -1;
		bopReturnStartAge = -1;
		bopYaw = 0.0f;
		bopPitch = 0.0f;
	}

	private void resetReleaseTracking() {
		lastPlacedObsidianPos = null;
		lastPlacedTick = -1;
		lastAimedCrystal = null;
		pendingReleasePlacePos = null;
		pendingReleaseExpireAge = -1;
		lastBrokenCrystalId = -1;
		lastBrokenCrystalAge = -1;
	}

	private void clearPendingRelease() {
		if (bopStage == BopStage.IDLE) depletedCrystalSlot = -1;
		pendingReleasePlacePos = null;
		pendingReleaseExpireAge = -1;
	}

	private boolean wasRecentlyBroken(EndCrystalEntity crystal) {
		if (crystal == null || mc.player == null) return false;
		return lastBrokenCrystalId == crystal.getId()
				&& lastBrokenCrystalAge >= 0
				&& mc.player.age - lastBrokenCrystalAge <= RECENT_BREAK_IGNORE_TICKS;
	}

	public static Box crystalPlacementBox(BlockPos basePos) {
		BlockPos above = basePos.up();
		double x = above.getX();
		double y = above.getY();
		double z = above.getZ();
		return new Box(x, y, z, x + 1.0, y + 2.0, z + 1.0);
	}

	private static Vec3d getPlayerStep(Entity entity) {
		if (entity == null) return Vec3d.ZERO;
		Vec3d step = entity.getEntityPos().subtract(entity.getLastRenderPos());
		if (entity.isOnGround() && step.y < 0.0) {
			step = new Vec3d(step.x, 0.0, step.z);
		}
		double lenSq = step.lengthSquared();
		if (lenSq > BOP_MAX_PREDICT_STEP * BOP_MAX_PREDICT_STEP) {
			step = step.multiply(BOP_MAX_PREDICT_STEP / Math.sqrt(lenSq));
		}
		return step;
	}

	private boolean attemptBreakEntity(Entity entity, boolean forceBreak) {
		if (entity == null || entity instanceof PlayerEntity)
			return false;

		if (mc.interactionManager == null || mc.interactionManager.isBreakingBlock())
			return false;

		if (((MinecraftClientAccessor) mc).getAttackCooldown() > 0)
			return false;

		if (mc.player.getMainHandStack().contains(DataComponentTypes.PIERCING_WEAPON))
			return false;

		if (!fakePunch.getValue() && !(entity instanceof EndCrystalEntity || entity instanceof SlimeEntity))
			return false;

		if (!AntibanbyDaduncs.canAttackNow() || AntibanbyDaduncs.isSlotPending())
			return false;

		int previousSlot = mc.player.getInventory().getSelectedSlot();
		boolean needAntiWeakness = (entity instanceof EndCrystalEntity || entity instanceof SlimeEntity) && antiWeakness.getValue() && cantBreakCrystal();

		if (needAntiWeakness) {
			if (!AntibanbyDaduncs.canSwapSlotNow()) {
				return false;
			}
			int swordSlot = InventoryUtils.getSwordSlot();
			if (swordSlot == -1) {
				return false;
			}
			if (mc.player.getInventory().getSelectedSlot() != swordSlot) {
				if (!SlotManager.swapTo(this, swordSlot, false, 1, true, () -> {
					antiWeaknessRestoreSlot = -1;
					antiWeaknessSwordSlot = -1;
				})) {
					return false;
				}
			}
			if (!WorldUtils.isSword(mc.player.getMainHandStack())) {
				SlotManager.cancel(this, false);
				return false;
			}
			antiWeaknessSwordSlot = mc.player.getInventory().getSelectedSlot();
			antiWeaknessRestoreSlot = previousSlot;
			if (AntibanbyDaduncs.isSlotPending() || !AntibanbyDaduncs.canAttackNow()) {
				return false;
			}
		}

		if (mc.player.getMainHandStack().contains(DataComponentTypes.PIERCING_WEAPON))
			return false;

		if (!WorldUtils.hitEntity(entity, true)) {
			return false;
		}

		if (entity instanceof EndCrystalEntity crystal) {
			hasBrokenInHold = true;
			lastBrokenCrystalId = crystal.getId();
			lastBrokenCrystalAge = mc.player.age;
			if (lastPlacedObsidianPos != null && crystal.getBoundingBox().intersects(crystalPlacementBox(lastPlacedObsidianPos))) {
				lastPlacedObsidianPos = null;
				lastPlacedTick = -1;
			}
			if (lastAimedCrystal == crystal) {
				lastAimedCrystal = null;
			}
		}

		if (!forceBreak) {
			breakTimer.reset();
		}

		return true;
	}

	@Override
	public void onItemUse(ItemUseEvent event) {
		if (mc.player == null) return;
		if (bopStage != BopStage.IDLE) {
			event.cancel();
			return;
		}
		if (mc.player.getMainHandStack().isOf(Items.END_CRYSTAL)) {
			boolean isKeyDown = activationHeld();
			if (hasQueuedPlacement()) return;
			// Leave failed placements on blocked bases to the normal Use timer.
			boolean targetingCrystalSurface = mc.crosshairTarget instanceof BlockHitResult h
					&& h.getType() == HitResult.Type.BLOCK && isPlaceableCrystalSurface(h.getBlockPos())
					&& CrystalUtils.canPlaceOrBreakAbove(h.getBlockPos());
			boolean targetingCrystal = mc.crosshairTarget instanceof EntityHitResult e
					&& e.getEntity() instanceof EndCrystalEntity;
			if ((crystalling || isKeyDown) && (targetingCrystalSurface || targetingCrystal)) {
				event.cancel();
			}
		}
	}

	private boolean canFakePunchBlock(net.minecraft.util.math.BlockPos pos) {
		if (mc.world == null || mc.player == null)
			return false;
		if (mc.player.getMainHandStack().contains(DataComponentTypes.PIERCING_WEAPON))
			return false;

		BlockState state = mc.world.getBlockState(pos);
		if (state.isAir()
				|| state.isOf(Blocks.WATER)
				|| state.isOf(Blocks.LAVA)
				|| state.isOf(Blocks.BUBBLE_COLUMN)
				|| state.isOf(Blocks.MOVING_PISTON)
				|| state.isOf(Blocks.FIRE)
				|| state.isOf(Blocks.SOUL_FIRE)) {
			return false;
		}
		if (state.isOf(Blocks.LIGHT)
				&& !mc.player.getMainHandStack().isOf(Items.LIGHT)
				&& !mc.player.getOffHandStack().isOf(Items.LIGHT)) {
			return false;
		}
		return state.getHardness(mc.world, pos) >= 0.0f;
	}

	private boolean friendNear() {
		if (mc.crosshairTarget == null || mc.world == null)
			return false;

		return isFriendNearPos(mc.crosshairTarget.getPos());
	}

	private boolean isFriendNearPos(Vec3d pos) {
		if (pos == null || mc.world == null)
			return false;

		for (net.minecraft.entity.player.PlayerEntity player : mc.world.getPlayers()) {
			if (player == mc.player || !dlindustries.uk.daduncs.System.INSTANCE.getFriendManager().isFriend(player))
				continue;

			if (player.getEntityPos().distanceTo(pos) < 6)
				return true;
		}

		return false;
	}

	private boolean cantBreakCrystal() {
		assert mc.player != null;
		StatusEffectInstance weakness = mc.player.getStatusEffect(StatusEffects.WEAKNESS);
		StatusEffectInstance strength = mc.player.getStatusEffect(StatusEffects.STRENGTH);
		return (!(weakness == null || strength != null && strength.getAmplifier() > weakness.getAmplifier() || WorldUtils.isTool(mc.player.getMainHandStack())));
	}

	private boolean damageTickCheck() {
		return mc.world.getPlayers().stream()
				.filter(e -> e != mc.player)
				.filter(e -> e.squaredDistanceTo(mc.player) < 36)
				.filter(e -> e.getLastAttacker() == null)
				.filter(e -> !e.isOnGround())
				.anyMatch(e -> e.hurtTime >= 2)
				&& !(mc.player.getAttacking() instanceof PlayerEntity);
	}
}
