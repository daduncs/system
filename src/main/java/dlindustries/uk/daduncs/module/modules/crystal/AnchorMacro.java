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

import dlindustries.uk.daduncs.event.events.ItemUseListener;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.managers.InputContext;
import dlindustries.uk.daduncs.mixin.KeyBindingAccessor;
import dlindustries.uk.daduncs.mixin.MinecraftClientAccessor;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.modules.client.ClickGUI;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.bind;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.*;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.ShieldItem;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class AnchorMacro extends Module implements TickListener, ItemUseListener {
	private final bool whileUse = new bool(EncryptedString.of("While Use"), true).setDescription(EncryptedString.of("If it should trigger while eating/using shield"));
	private final bool friendSafe = new bool(EncryptedString.of("Friend Safe"), true)
			.setDescription(EncryptedString.of("Doesn't anchor next to a friend"));
	private final bool stopOnKill = new bool(EncryptedString.of("Stop on Kill"), false).setDescription(EncryptedString.of("Doesn't anchor if body nearby"));

	private final number switchDelay = new number(EncryptedString.of("Switch Delay"), 0, 1000, 70, 10);
	private final number switchChance = new number(EncryptedString.of("Switch Chance"), 0, 100, 100, 1);
	private final number placeChance = new number(EncryptedString.of("Place Chance"), 0, 100, 100, 1).setDescription(EncryptedString.of("Randomization"));

	private final number glowstoneDelay = new number(EncryptedString.of("Glowstone Delay"), 0, 1000, 30, 10);
	private final number glowstoneChance = new number(EncryptedString.of("Glowstone Chance"), 0, 100, 100, 1);

	private final number explodeDelay = new number(EncryptedString.of("Explode Delay"), 0, 1000, 70, 10);
	private final number explodeChance = new number(EncryptedString.of("Explode Chance"), 0, 100, 100, 1);
	private final number explodeSlot = new number(EncryptedString.of("Explode Slot"), 1, 9, 9, 1);

	private final bool antiDamageTick = new bool(EncryptedString.of("Anti Damage Tick"), true)
			.setDescription(EncryptedString.of("Waits for enemy damage immunity window before exploding airplaced anchors"));
	private static final int HURT_TIME_THRESHOLD = 0;

	private final bool onlyOwn = new bool(EncryptedString.of("Only Own"), false);
	private final bool onlyCharge = new bool(EncryptedString.of("Only Charge"), false);
	private final bool adaptiveSafeAnchor = new bool(EncryptedString.of("Adaptive Safe Anchor"), false)
			.setDescription(EncryptedString.of("Silently places one extra glowstone before exploding if it can reduce your damage. Favours reliable placements."));
	private final AnchorCover cover = new AnchorCover();

	private final bind activateKey = new bind(EncryptedString.of("Airplace key hold"), GLFW.GLFW_KEY_UNKNOWN, false)
			.setDescription(EncryptedString.of("Recommended to set as anchor bind. While key held during normal anchoring will airplace instead."))
			.setTag(EncryptedString.of("(READ DESC)"))
			.setShowDescription(true);

	private final TimerUtils switchTimer = new TimerUtils();
	private double switchTargetDelay = 0;

	private final TimerUtils glowstoneTimer = new TimerUtils();
	private double glowstoneTargetDelay = 0;

	private final TimerUtils explodeTimer = new TimerUtils();
	private double explodeTargetDelay = 0;

	private final Set<BlockPos> ownedAnchors = new HashSet<>();
	private final Set<BlockPos> airplacedAnchors = new HashSet<>();
	private final Map<BlockPos, Long> airplacedTimestamps = new HashMap<>();
	private final Set<BlockPos> airplaceDamageWindowCleared = new HashSet<>();
	private BlockPos lastExplodedPos = null;
	private boolean suppressedUseKey = false;
	private boolean manualUseHeld;
	private int pendingGlowstoneSlot = -1;

	public AnchorMacro() {
		super(EncryptedString.of("Anchor Macro"),
				EncryptedString.of("Automatically blows up respawn anchors for you"),
				-1,
				Category.CRYSTAL);
		addSettings(whileUse, friendSafe, stopOnKill, placeChance, switchDelay, switchChance, glowstoneDelay, glowstoneChance, explodeDelay, explodeChance, explodeSlot, antiDamageTick, onlyOwn, onlyCharge, activateKey, adaptiveSafeAnchor);
	}

	private double calculateDelay(number delaySetting) {
		double delay = delaySetting.getValue();
		if (ClickGUI.randomisedTiming.getValue()) {
			int var = ClickGUI.variance.getValueInt();
			if (var > 0) {
				int offset = (int) (Math.random() * var);
				delay += offset;
			}
		}
		return delay;
	}

	@Override
	public void onEnable() {
		eventManager.add(TickListener.class, this);
		eventManager.add(ItemUseListener.class, this);

		switchTimer.reset();
		switchTargetDelay = calculateDelay(switchDelay);

		glowstoneTimer.reset();
		glowstoneTargetDelay = calculateDelay(glowstoneDelay);

		explodeTimer.reset();
		explodeTargetDelay = calculateDelay(explodeDelay);

		clearAnchorPositions();
		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(TickListener.class, this);
		eventManager.remove(ItemUseListener.class, this);
		clearAnchorPositions();
		resetSuppressedUseKey();
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		clearAnchorPositions();
		resetSuppressedUseKey();
	}

	private void suppressUseKey() {
		// Vanilla ignores key-up in Toggle Use mode. In that case we have
		// nothing to restore from the physical button when it is released.
		if (mc.options.getUseToggled().getValue()) return;
		mc.options.useKey.setPressed(false);
		suppressedUseKey = true;
	}

	private void resetSuppressedUseKey() {
		if (suppressedUseKey && mc.options != null && mc.options.useKey != null) {
			((dlindustries.uk.daduncs.imixin.IKeyBinding) mc.options.useKey).resetPressed();
			suppressedUseKey = false;
		}
	}

	private boolean spearHasPriority() {
		if (mc.player == null) return false;
		var main = mc.player.getMainHandStack();
		return mc.player.getActiveItem().contains(DataComponentTypes.KINETIC_WEAPON)
				|| main.contains(DataComponentTypes.KINETIC_WEAPON)
				|| (mc.player.getOffHandStack().contains(DataComponentTypes.KINETIC_WEAPON)
				&& (main.isEmpty() || (mc.crosshairTarget != null && mc.crosshairTarget.getType() == HitResult.Type.ENTITY)));
	}

	public boolean isBusy() {
		if (!isEnabled()) return false;
		if (SilentRot.isOwnedBy(cover)) return true;
		return mc != null && mc.player != null
				&& !spearHasPriority()
				&& mc.world != null
				&& mc.currentScreen == null
				&& mc.getOverlay() == null
				&& mc.isWindowFocused()
				&& !mc.player.isSpectator()
				&& mc.player.isAlive()
				&& !mc.player.isRiding()
				&& KeyUtils.isKeyPressed(GLFW.GLFW_MOUSE_BUTTON_RIGHT)
				&& mc.crosshairTarget instanceof BlockHitResult hit
				&& (BlockUtils.isBlock(hit.getBlockPos(), Blocks.RESPAWN_ANCHOR)
						|| (adaptiveSafeAnchor.getValue() && !onlyCharge.getValue() && cover.targetingCover(hit)));
	}

	private void clearAnchorPositions() {
		pendingGlowstoneSlot = -1;
		manualUseHeld = false;
		cover.reset();
		ownedAnchors.clear();
		airplacedAnchors.clear();
		airplacedTimestamps.clear();
		airplaceDamageWindowCleared.clear();
		lastExplodedPos = null;
	}

	@Override
	public void onTick() {
		pendingGlowstoneSlot = -1;
		cover.beginTick();
		if (mc.player == null || mc.world == null || mc.currentScreen != null
				|| mc.getOverlay() != null || !mc.isWindowFocused() || mc.player.isRiding()) {
			manualUseHeld = false;
			cover.reset();
			resetSuppressedUseKey();
			return;
		}

		boolean protect = adaptiveSafeAnchor.getValue() && !onlyCharge.getValue();
		boolean rightHeld = KeyUtils.isKeyPressed(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
		if (!rightHeld) manualUseHeld = false;
		if (!protect || !rightHeld) cover.reset();

		if (mc.player.isSpectator() || !mc.player.isAlive() || mc.player.isDead()) {
			clearAnchorPositions();
			resetSuppressedUseKey();
			return;
		}

		if (spearHasPriority()) {
			cover.reset();
			resetSuppressedUseKey();
			return;
		}

		if (SilentRot.on()) {
			resetSuppressedUseKey();
			return;
		}

		boolean holdingFoodOrShield = mc.player.getMainHandStack().contains(DataComponentTypes.FOOD)
				|| mc.player.getMainHandStack().getItem() instanceof ShieldItem
				|| mc.player.getOffHandStack().getItem() instanceof ShieldItem
				|| mc.player.getOffHandStack().contains(DataComponentTypes.FOOD);
		// With While Use off, protect the item a number key will select
		// before Use, even if the current slot could charge this anchor.
		if (!whileUse.getValue() && rightHeld && !holdingFoodOrShield) {
			int slot = InputContext.queuedHotbarSlot();
			if (slot >= 0) {
				var chosen = mc.player.getInventory().getStack(slot);
				holdingFoodOrShield = chosen.contains(DataComponentTypes.FOOD) || chosen.getItem() instanceof ShieldItem;
			}
		}
		// A target crossing the crosshair must not interrupt a use already in
		// progress (bow, spyglass, drink, etc.). Keep the hold through consumption.
		if (rightHeld && (holdingFoodOrShield || mc.player.isUsingItem())) manualUseHeld = true;
		if (!whileUse.getValue() && (mc.player.isUsingItem()
				|| (holdingFoodOrShield && mc.isWindowFocused() && KeyUtils.isKeyPressed(GLFW.GLFW_MOUSE_BUTTON_RIGHT)))) {
			resetSuppressedUseKey();
			return;
		}

		if (stopOnKill.getValue() && WorldUtils.isDeadBodyNearby()) {
			resetSuppressedUseKey();
			return;
		}

		WorldUtils.refreshCrosshairTarget();

		if (protect && cover.followIfObscured(this::tickTarget)) return;
		// Wait for a player's explicit glowstone selection before searching
		// the hotbar or spending a different stack on the same tick.
		if (rightHeld && mc.crosshairTarget instanceof BlockHitResult hit
				&& BlockUtils.isAnchorNotCharged(hit.getBlockPos())) {
			int slot = InputContext.queuedHotbarSlot();
			var inventory = mc.player.getInventory();
			if (slot >= 0 && slot != inventory.getSelectedSlot()
					&& inventory.getStack(slot).isOf(Items.GLOWSTONE)) {
				pendingGlowstoneSlot = slot;
				return;
			}
		}
		tickTarget();
	}

	public void onHotbarSelected(int slot) {
		if (slot != pendingGlowstoneSlot) return;
		pendingGlowstoneSlot = -1;
		if (!SilentRot.on() && mc.player.getMainHandStack().isOf(Items.GLOWSTONE)
				&& mc.crosshairTarget instanceof BlockHitResult hit
				&& BlockUtils.isAnchorNotCharged(hit.getBlockPos())) tickTarget();
	}

	private boolean shouldKeepHeldUse() {
		if (mc.player.isUsingItem()) return true;
		// This macro may have cleared the binding before a wheel or number
		// change. Only restore it while the actual Use binding is held.
		var use = mc.options.useKey;
		if (!use.isPressed() && !(suppressedUseKey
				&& ((dlindustries.uk.daduncs.imixin.IKeyBinding) use).isActuallyPressed())) return false;

		// Vanilla clears the active item between two bites. Leave the key
		// down for its retry, but keep a block placement under macro control.
		int slot = InputContext.queuedHotbarSlot();
		var main = slot >= 0 ? mc.player.getInventory().getStack(slot) : mc.player.getMainHandStack();
		if (main.getItem() instanceof BlockItem) return false;
		return needsHeldUse(main) || needsHeldUse(mc.player.getOffHandStack());
	}

	private boolean needsHeldUse(ItemStack stack) {
		// A throw finishes immediately. Minecraft still checks the held
		// binding for the next throw when its normal cooldown expires.
		return stack.getMaxUseTime(mc.player) > 0
				|| stack.isOf(Items.SNOWBALL) || stack.isOf(Items.EXPERIENCE_BOTTLE);
	}

	private boolean useAnchor(BlockHitResult hit) {
		if (!WorldUtils.useTargetedBlock(hit)) return false;

		// The macro already ran one use. Clearing the held flag alone
		// leaves the original click queued for vanilla to run again.
		var use = mc.options.useKey;
		var bound = ((KeyBindingAccessor) use).getBoundKey();
		if (bound.getCategory() == net.minecraft.client.util.InputUtil.Type.MOUSE
				&& bound.getCode() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
			use.wasPressed();
		}
		return true;
	}

	private void tickTarget() {
		if (friendSafe.getValue() && friendNear()) {
			resetSuppressedUseKey();
			return;
		}

		int randomInt = MathUtils.randomInt(1, 100);

		if (KeyUtils.isKeyPressed(GLFW.GLFW_MOUSE_BUTTON_RIGHT)) {
			if (mc.crosshairTarget instanceof net.minecraft.util.hit.EntityHitResult) {
				// An entity can interrupt an anchor sequence, but cannot start one.
				// Leave ordinary held Use (including its vanilla retries) untouched.
				if (manualUseHeld) {
					resetSuppressedUseKey();
				} else if (suppressedUseKey) {
					mc.options.useKey.setPressed(false);
				}
				return;
			}

			if (mc.crosshairTarget instanceof BlockHitResult hit) {
				BlockPos targetPos = hit.getBlockPos();
				cover.track(targetPos);

				// Don't interrupt a manual hold if there's no way to charge.
				if (BlockUtils.isAnchorNotCharged(targetPos) && shouldKeepHeldUse()
						&& !InventoryUtils.hasItemInHotbar(item -> item == Items.GLOWSTONE)) {
					cover.reset();
					resetSuppressedUseKey();
					return;
				}

				if (lastExplodedPos != null) {
					if ((targetPos.equals(lastExplodedPos.down()) && hit.getSide() == Direction.UP) || targetPos.equals(lastExplodedPos)) {
						if (BlockUtils.isBlock(lastExplodedPos, Blocks.RESPAWN_ANCHOR) || airplacedAnchors.contains(lastExplodedPos)) {
							suppressUseKey();
							if (!BlockUtils.isBlock(targetPos, Blocks.RESPAWN_ANCHOR)) {
								return;
							}
						}
					}
				}

				if (BlockUtils.isBlock(targetPos, Blocks.RESPAWN_ANCHOR)) {
					if (onlyOwn.getValue()) {
						boolean isOwned = ownedAnchors.contains(targetPos);
						boolean isLastExploded = (lastExplodedPos != null && targetPos.equals(lastExplodedPos));
						if (!isOwned && !isLastExploded) {
							resetSuppressedUseKey();
							return;
						}
					}

					suppressUseKey();

					if (AntibanbyDaduncs.isActionSent() || AntibanbyDaduncs.isSlotPending()) {
						return;
					}

					if (BlockUtils.isAnchorNotCharged(targetPos)) {
						cover.reset();
						// Vanilla starts mining before Use. Defer the slot change
						// as well as the charge while the player is mining.
						if (mc.interactionManager == null || mc.interactionManager.isBreakingBlock()
								|| (InputContext.hasQueuedAttack() && !mc.player.isUsingItem()
								&& ((MinecraftClientAccessor) mc).getAttackCooldown() <= 0)) return;
						randomInt = MathUtils.randomInt(1, 100);

						if (randomInt <= placeChance.getValueInt()) {
							if (!mc.player.getMainHandStack().isOf(Items.GLOWSTONE)) {
								if (!switchTimer.hasReached(switchTargetDelay) || !AntibanbyDaduncs.canSwapSlotNow()) {
									return;
								}

								randomInt = MathUtils.randomInt(1, 100);

								if(randomInt <= switchChance.getValueInt()) {
									if (InventoryUtils.selectItemFromHotbar(Items.GLOWSTONE)) {
										switchTimer.reset();
										switchTargetDelay = calculateDelay(switchDelay);
									}
								}
							}

							if (mc.player.getMainHandStack().isOf(Items.GLOWSTONE)) {
								if (!glowstoneTimer.hasReached(glowstoneTargetDelay)) {
									return;
								}
								if (mc.interactionManager == null || mc.interactionManager.isBreakingBlock()
										|| !AntibanbyDaduncs.canInteractBlockNow(net.minecraft.util.Hand.MAIN_HAND, hit)) {
									return;
								}

								randomInt = MathUtils.randomInt(1, 100);

								if(randomInt <= glowstoneChance.getValueInt()) {
									if (useAnchor(hit)) {
										glowstoneTimer.reset();
										glowstoneTargetDelay = calculateDelay(glowstoneDelay);

									}
									return;
								}
							}
						}
					}

					if (BlockUtils.isAnchorCharged(targetPos)) {
						int configuredSlot = explodeSlot.getValueInt() - 1;

						boolean isAirplaced = airplacedAnchors.contains(targetPos) || cover.wasFloating(targetPos) || isFloatingInAir(targetPos);
						boolean activateHeld = (activateKey.getKey() != -1 && KeyUtils.isKeyPressed(activateKey.getKey()));
						int targetSlot = configuredSlot;

						DoubleAnchor doubleAnchor = dlindustries.uk.daduncs.System.INSTANCE != null
								&& dlindustries.uk.daduncs.System.INSTANCE.getModuleManager() != null
								? dlindustries.uk.daduncs.System.INSTANCE.getModuleManager().getModule(DoubleAnchor.class)
								: null;
						boolean doubleAnchorEnabled = doubleAnchor != null && doubleAnchor.isEnabled();

						if (activateHeld && doubleAnchorEnabled && !isAirplaced) {
							int respawnHotbarSlot = -1;
							for (int i = 0; i < 9; i++) {
								if (mc.player.getInventory().getStack(i).isOf(Items.RESPAWN_ANCHOR)) {
									respawnHotbarSlot = i;
									break;
								}
							}
							if (respawnHotbarSlot != -1) {
								targetSlot = respawnHotbarSlot;
							}
						}

						if (adaptiveSafeAnchor.getValue() && !onlyCharge.getValue()
								&& tryProtect(hit, targetSlot, isAirplaced, randomInt)) return;

						if (mc.player.getInventory().getSelectedSlot() != targetSlot) {
							if (!switchTimer.hasReached(switchTargetDelay) || !AntibanbyDaduncs.canSwapSlotNow()) {
								return;
							}

							if(randomInt <= switchChance.getValueInt()) {
								if (InventoryUtils.setInvSlot(targetSlot)) {
									switchTimer.reset();
									switchTargetDelay = calculateDelay(switchDelay);
								}
							}
						}

						if (mc.player.getInventory().getSelectedSlot() == targetSlot) {
							if (shouldWaitForHurtTime(targetPos, isAirplaced)) {
								return;
							}

							if (!explodeTimer.hasReached(explodeTargetDelay)) {
								return;
							}
							if (mc.interactionManager == null || mc.interactionManager.isBreakingBlock()
									|| !AntibanbyDaduncs.canInteractBlockNow(net.minecraft.util.Hand.MAIN_HAND, hit)) {
								return;
							}

							randomInt = MathUtils.randomInt(1, 100);

							if(randomInt <= explodeChance.getValueInt()) {
								if (!onlyCharge.getValue()) {
									boolean shouldAirplace = activateHeld && doubleAnchorEnabled && !isAirplaced && mc.player.getMainHandStack().isOf(Items.RESPAWN_ANCHOR);

									if (shouldAirplace) {
										if (DoubleAnchor.doAirplace(hit)) {
											explodeTimer.reset();
											explodeTargetDelay = calculateDelay(explodeDelay);
											lastExplodedPos = targetPos;
											ownedAnchors.add(targetPos);
											airplacedAnchors.add(targetPos);
											airplacedTimestamps.put(targetPos, java.lang.System.currentTimeMillis());
											airplaceDamageWindowCleared.remove(targetPos);
										}
									} else {
										if (useAnchor(hit)) {
											explodeTimer.reset();
											explodeTargetDelay = calculateDelay(explodeDelay);
											lastExplodedPos = targetPos;
											ownedAnchors.remove(targetPos);
											airplacedAnchors.remove(targetPos);
											airplacedTimestamps.remove(targetPos);
											airplaceDamageWindowCleared.remove(targetPos);
										}
									}
								}
							}
						}
					}
				} else {
					resetSuppressedUseKey();
				}
			} else {
				resetSuppressedUseKey();
			}
		} else {
			resetSuppressedUseKey();
		}
	}

	private boolean tryProtect(BlockHitResult hit, int targetSlot, boolean floating, int roll) {
		if (cover.attempted(hit.getBlockPos()) || mc.interactionManager == null || mc.interactionManager.isBreakingBlock()
				|| mc.player.getInventory().getStack(targetSlot).isOf(Items.GLOWSTONE)
				|| mc.player.getOffHandStack().isOf(Items.GLOWSTONE)
				|| !InventoryUtils.hasItemInHotbar(item -> item == Items.GLOWSTONE)
				|| !AntibanbyDaduncs.canStartItemUseNow() || explodeChance.getValueInt() == 0
				|| glowstoneChance.getValueInt() == 0 || placeChance.getValueInt() == 0) return false;

		AnchorCover.Plan plan = cover.find(hit);
		if (plan == null) return false;
		if (!mc.player.getMainHandStack().isOf(Items.GLOWSTONE)) {
			if (roll > switchChance.getValueInt()) return false;
			if (!switchTimer.hasReached(switchTargetDelay) || !AntibanbyDaduncs.canSwapSlotNow()) return true;
			if (!InventoryUtils.selectItemFromHotbar(Items.GLOWSTONE)) return false;
			switchTimer.reset();
			switchTargetDelay = calculateDelay(switchDelay);
		}
		if (!glowstoneTimer.hasReached(glowstoneTargetDelay)) return true;
		if (MathUtils.randomInt(1, 100) > placeChance.getValueInt()
				|| MathUtils.randomInt(1, 100) > glowstoneChance.getValueInt()) return false;
		if (cover.place(hit.getBlockPos(), plan, floating)) {
			glowstoneTimer.reset();
			glowstoneTargetDelay = calculateDelay(glowstoneDelay);
		}
		return true;
	}

	@Override
	public void onItemUse(ItemUseEvent event) {
		if (dlindustries.uk.daduncs.managers.InputContext.isModuleUse()) return;
		if (mc.crosshairTarget instanceof BlockHitResult hitResult && hitResult.getType() == HitResult.Type.BLOCK) {
			BlockPos pos = hitResult.getBlockPos();

			if (mc.player.getMainHandStack().getItem() == Items.RESPAWN_ANCHOR) {
				Direction dir = hitResult.getSide();
				BlockPos placedPos;

				if (!mc.world.getBlockState(pos).isReplaceable()) {
					placedPos = pos.offset(dir);
				} else {
					placedPos = pos;
				}

				ownedAnchors.add(placedPos);
				airplacedAnchors.remove(placedPos);
				airplacedTimestamps.remove(placedPos);
				airplaceDamageWindowCleared.remove(placedPos);
			}

			if(BlockUtils.isAnchorCharged(pos)) {
				ownedAnchors.remove(pos);
				airplacedAnchors.remove(pos);
				airplacedTimestamps.remove(pos);
				airplaceDamageWindowCleared.remove(pos);
			}
		}
	}

	private boolean friendNear() {
		if (mc.crosshairTarget == null || mc.world == null
				|| dlindustries.uk.daduncs.System.INSTANCE == null
				|| dlindustries.uk.daduncs.System.INSTANCE.getFriendManager() == null)
			return false;

		for (net.minecraft.entity.player.PlayerEntity player : mc.world.getPlayers()) {
			if (player == mc.player || !dlindustries.uk.daduncs.System.INSTANCE.getFriendManager().isFriend(player))
				continue;

			if (player.getEntityPos().distanceTo(mc.crosshairTarget.getPos()) < 6)
				return true;
		}

		return false;
	}

	private boolean isFloatingInAir(BlockPos pos) {
		return mc.world != null
				&& mc.world.getBlockState(pos.down()).isAir()
				&& mc.world.getBlockState(pos.north()).isAir()
				&& mc.world.getBlockState(pos.south()).isAir()
				&& mc.world.getBlockState(pos.east()).isAir()
				&& mc.world.getBlockState(pos.west()).isAir();
	}

	private PlayerEntity getTargetEnemy(BlockPos anchorPos) {
		if (mc.world == null) return null;
		var friendManager = dlindustries.uk.daduncs.System.INSTANCE != null
				? dlindustries.uk.daduncs.System.INSTANCE.getFriendManager()
				: null;
		Vec3d anchorCenter = anchorPos.toCenterPos();
		PlayerEntity bestTarget = null;
		double bestDistSq = Double.MAX_VALUE;

		for (PlayerEntity player : mc.world.getPlayers()) {
			if (player == mc.player || !player.isAlive()) continue;
			if (player.isCreative() || player.isSpectator()) continue;
			if (friendManager != null && friendManager.isFriend(player)) continue;

			double distSq = player.squaredDistanceTo(anchorCenter);
			if (distSq <= 36.0) {
				if (distSq < bestDistSq) {
					bestDistSq = distSq;
					bestTarget = player;
				}
			}
		}
		return bestTarget;
	}

	private boolean shouldWaitForHurtTime(BlockPos targetPos, boolean isAirplaced) {
		if (!antiDamageTick.getValue()) {
			return false;
		}

		if (isAirplaced) {
			if (airplaceDamageWindowCleared.contains(targetPos)) {
				return false;
			}

			long now = java.lang.System.currentTimeMillis();
			Long airplaceTime = airplacedTimestamps.get(targetPos);
			if (airplaceTime == null) {
				airplacedTimestamps.put(targetPos, now);
				airplaceTime = now;
			}

			if ((now - airplaceTime) >= 500L) {
				airplaceDamageWindowCleared.add(targetPos);
				return false;
			}

			PlayerEntity target = getTargetEnemy(targetPos);
			if (target == null) {
				airplaceDamageWindowCleared.add(targetPos);
				return false;
			}

			if (target.hurtTime <= HURT_TIME_THRESHOLD) {
				airplaceDamageWindowCleared.add(targetPos);
				return false;
			}

			return true;
		}

		return false;
	}
}
