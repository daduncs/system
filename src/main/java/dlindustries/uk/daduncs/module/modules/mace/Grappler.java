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

package dlindustries.uk.daduncs.module.modules.mace;

import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.bind;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.InventoryUtils;
import dlindustries.uk.daduncs.utils.KeyUtils;
import dlindustries.uk.daduncs.utils.RotationUtils;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.projectile.AbstractWindChargeEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.item.EnderPearlItem;
import net.minecraft.item.Items;
import net.minecraft.item.WindChargeItem;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.lwjgl.glfw.GLFW;

public final class Grappler extends Module implements TickListener {

	private static final double WIND_BOX_Y_OFFSET = -0.15F;

	private final bind activateKey = new bind(EncryptedString.of("Activate Key"), GLFW.GLFW_MOUSE_BUTTON_MIDDLE, false)
			.setDescription(EncryptedString.of("Key to activate pearl catching (default: Middle Mouse Button)"));

	private final bool silent = new bool(EncryptedString.of("Silent"), true)
			.setDescription(EncryptedString.of("Silently aim wind charge without flicking your screen"));

	private final bool switchBack = new bool(EncryptedString.of("Switch Back"), true)
			.setDescription(EncryptedString.of("Switch back to original hotbar slot after throwing"));

	private final number timeoutTicks = new number(EncryptedString.of("Timeout Ticks"), 10, 60, 30, 1)
			.setDescription(EncryptedString.of("Max ticks to track before timing out"));

	private int stage = 0;
	private int prevSlot = -1;
	private int expectedSlot = -1;
	private int startTick = -1;
	private int pearlThrownAge = -1;
	private int rotateStartAge = -1;
	private int holdSilentTicks = -1;
	private int lastStepTick = -1;
	private int latestPearlIdBeforeThrow = -1;
	private int pearlAgeOffset;

	private boolean wasKeyPressed = false;
	private boolean returningSilent = false;

	private EnderPearlEntity trackedPearl;
	private GrapplerAim.Pearl predictedPearl;

	private float currentYaw = 0.0f;
	private float currentPitch = 0.0f;

	public Grappler() {
		super(EncryptedString.of("Grappler"),
				EncryptedString.of("Catches your ender pearl mid-air with a wind charge in any direction you look"),
				-1,
				Category.MACE);
		addSettings(activateKey, silent, switchBack, timeoutTicks);
	}

	@Override
	public void onEnable() {
		eventManager.add(TickListener.class, this);
		reset();
		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(TickListener.class, this);
		if (SilentRot.isOwnedBy(this) && mc.player != null && mc.world != null
				&& mc.player.isAlive() && !mc.player.isDead()
				&& !mc.player.isSpectator() && !mc.player.hasVehicle()) {
			holdSilentTicks = -1;
			returningSilent = false;
			SilentRot.releaseGracefully(this);
		} else {
			stopSilentImmediately();
		}
		wasKeyPressed = false;
		reset();
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		stopSilentImmediately();
		wasKeyPressed = false;
		reset();
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.world == null) {
			stopSilentImmediately();
			reset();
			return;
		}

		if (!mc.player.isAlive() || mc.player.isDead() || mc.player.isSpectator() || mc.player.hasVehicle()) {
			wasKeyPressed = false;
			stopSilentImmediately();
			if (stage != 0) {
				reset();
			}
			return;
		}

		if (mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused()) {
			wasKeyPressed = false;
			if (SilentRot.isOwnedBy(this)) {
				currentYaw = SilentRot.yaw();
				currentPitch = SilentRot.pitch();
				SilentRot.set(currentYaw, currentPitch, this);
				holdSilentTicks = -1;
				returningSilent = true;
				lastStepTick = -1;
			} else {
				holdSilentTicks = -1;
				returningSilent = false;
			}
			if (stage != 0) {
				reset();
			}
			return;
		}

		boolean isKeyDown = KeyUtils.isKeyPressed(activateKey.getKey());
		if (stage == 0 && isKeyDown && !wasKeyPressed) {
			startCatchSequence();
		}
		wasKeyPressed = isKeyDown;

		if (stage != 0 && startTick >= 0 && mc.player.age - startTick > timeoutTicks.getValueInt()) {
			finish();
			return;
		}

		if (holdSilentTicks >= 0) {
			if (!SilentRot.isOwnedBy(this)) {
				holdSilentTicks = -1;
				returningSilent = false;
			} else if (!silent.getValue() || mc.player.age >= holdSilentTicks) {
				holdSilentTicks = -1;
				beginSilentReturn();
			} else {
				SilentRot.set(currentYaw, currentPitch, this);
			}
		} else if (returningSilent) {
			stepSilentReturn();
		}

		if (expectedSlot >= 0 && mc.player.getInventory().getSelectedSlot() != expectedSlot) {
			prevSlot = -1;
			finish();
			return;
		}

		if (!SilentRot.isAvailableTo(this)) return;
		if (stage == 4 || stage == 5) {
			if (trackedPearl == null) {
				EnderPearlEntity latest = findLatestOwnedPearl();
				if (latest != null && latest.getId() > latestPearlIdBeforeThrow) {
					trackedPearl = latest;
					var observed = new GrapplerAim.Pearl(latest.getEntityPos(), latest.getVelocity(), latest.age);
					pearlAgeOffset = GrapplerAim.observedAge(observed, predictedPearl.pos(),
							mc.player.age - pearlThrownAge, this::inWater) - latest.age;
				}
			} else if (trackedPearl.isRemoved() || trackedPearl.getOwner() != mc.player) {

				finish();
				return;
			}
		}
		switch (stage) {
			case 1: {
				if (!hasHotbarItems()) {
					finish();
					break;
				}
				if (mc.player.isUsingItem() || !AntibanbyDaduncs.canSwapSlotNow() || AntibanbyDaduncs.isSlotPending()) {
					break;
				}
				if (InventoryUtils.selectItemFromHotbar(Items.ENDER_PEARL)) {
					expectedSlot = mc.player.getInventory().getSelectedSlot();
					stage = 2;
				}
				break;
			}
			case 2: {
				if (!mc.player.getMainHandStack().isOf(Items.ENDER_PEARL)) {
					if (!mc.player.isUsingItem() && AntibanbyDaduncs.canSwapSlotNow() && !AntibanbyDaduncs.isSlotPending()) {
						InventoryUtils.selectItemFromHotbar(Items.ENDER_PEARL);
					}
					return;
				}

				if (holdSilentTicks >= 0 || returningSilent) {
					return;
				}
				if (mc.player.isUsingItem() || !AntibanbyDaduncs.canUseItemNow(Hand.MAIN_HAND)
						|| mc.player.getItemCooldownManager().isCoolingDown(mc.player.getMainHandStack())) {
					return;
				}

				EnderPearlEntity previousPearl = findLatestOwnedPearl();
				if (!dlindustries.uk.daduncs.utils.WorldUtils.useItem(mc.player, Hand.MAIN_HAND)) return;

				latestPearlIdBeforeThrow = previousPearl == null ? -1 : previousPearl.getId();
				pearlThrownAge = mc.player.age;
				predictedPearl = new GrapplerAim.Pearl(mc.player.getEyePos().add(0, -0.1F, 0),
						GrapplerAim.launch(mc.player.getYaw(), mc.player.getPitch(), EnderPearlItem.POWER, getLaunchMovement()), 0);

				stage = 4;
				break;
			}
			case 4: {
				if (mc.player.isUsingItem() || !AntibanbyDaduncs.canSwapSlotNow() || AntibanbyDaduncs.isSlotPending()) {
					return;
				}
				if (!InventoryUtils.selectItemFromHotbar(Items.WIND_CHARGE)) {
					finish();
					break;
				}
				expectedSlot = mc.player.getInventory().getSelectedSlot();
				stage = 5;
				holdSilentTicks = -1;
				returningSilent = false;
				rotateStartAge = -1;
				lastStepTick = -1;
				aimAndFire();
				break;
			}
			case 5: {
				handleAimAndFire();
				break;
			}
			case 6: {
				if (AntibanbyDaduncs.isActionSent() || AntibanbyDaduncs.isSlotPending()) {
					return;
				}
				finish();
				break;
			}
		}
	}

	public boolean isThrowing() {
		return stage != 0 || holdSilentTicks >= 0 || returningSilent;
	}

	private void startCatchSequence() {
		if (!hasHotbarItems()) {
			return;
		}

		prevSlot = mc.player.getInventory().getSelectedSlot();
		pearlThrownAge = -1;
		startTick = mc.player.age;
		rotateStartAge = -1;
		stage = 1;
	}

	private void handleAimAndFire() {
		if ((silent.getValue() && rotateStartAge >= 0 && !SilentRot.isOwnedBy(this))
				|| (!silent.getValue() && SilentRot.isOwnedBy(this))) {
			finish();
			return;
		}
		if (!mc.player.getMainHandStack().isOf(Items.WIND_CHARGE)) {
			if (!mc.player.isUsingItem() && AntibanbyDaduncs.canSwapSlotNow() && !AntibanbyDaduncs.isSlotPending()) {
				InventoryUtils.selectItemFromHotbar(Items.WIND_CHARGE);
			}
			return;
		}

		aimAndFire();
	}

	private void aimAndFire() {
		if (lastStepTick == mc.player.age) return;
		int age = mc.player.age - pearlThrownAge;
		GrapplerAim.Pearl pearl = trackedPearl == null ? predictedPearl
				: new GrapplerAim.Pearl(trackedPearl.getEntityPos(), trackedPearl.getVelocity(), trackedPearl.age + pearlAgeOffset);
		Box bounds = EntityType.WIND_CHARGE.getDimensions().getBoxAt(new Vec3d(0, WIND_BOX_Y_OFFSET, 0));
		GrapplerAim.Charge charge = new GrapplerAim.Charge(mc.player.getEyePos(), getLaunchMovement(),
				WindChargeItem.POWER, bounds);
		GrapplerAim aim = GrapplerAim.solve(pearl, age, charge,
				rotateStartAge < 0 ? getInitialRotationYaw() : currentYaw,
				rotateStartAge < 0 ? getInitialRotationPitch() : currentPitch,
				RotationUtils.mouseScale(), this::inWater, this::firstObstacle);
		if (aim == null) return;

		lastStepTick = mc.player.age;
		if (rotateStartAge < 0) rotateStartAge = mc.player.age;
		currentYaw = aim.yaw();
		currentPitch = aim.pitch();
		if (silent.getValue()) {
			SilentRot.set(currentYaw, currentPitch, this);
		} else {
			mc.player.setYaw(currentYaw);
			mc.player.setPitch(currentPitch);
			mc.player.lastYaw = currentYaw;
			mc.player.lastPitch = currentPitch;
		}

		if (trackedPearl == null || mc.player.age <= rotateStartAge || !aim.canFire()) return;
		if (mc.player.isUsingItem() || !AntibanbyDaduncs.canUseItemNow(Hand.MAIN_HAND)
				|| mc.player.getItemCooldownManager().isCoolingDown(mc.player.getMainHandStack())) {
			return;
		}

		if (!dlindustries.uk.daduncs.utils.WorldUtils.useItem(mc.player, Hand.MAIN_HAND)) return;
		if (silent.getValue()) holdSilentTicks = mc.player.age + 2;
		stage = 6;
	}

	private EnderPearlEntity findLatestOwnedPearl() {
		EnderPearlEntity latest = null;
		for (Entity entity : mc.world.getEntities()) {
			if (entity instanceof EnderPearlEntity pearl && !pearl.isRemoved() && pearl.getOwner() == mc.player
					&& (latest == null || pearl.getId() > latest.getId())) {
				latest = pearl;
			}
		}
		return latest;
	}

	private Vec3d getLaunchMovement() {
		Vec3d movement = mc.player.getEntityPos().subtract(mc.player.getLastRenderPos());
		return mc.player.isOnGround() ? new Vec3d(movement.x, 0.0, movement.z) : movement;
	}

	private boolean inWater(Vec3d pos) {
		return mc.world.getFluidState(BlockPos.ofFloored(pos)).isIn(FluidTags.WATER);
	}

	private Vec3d firstObstacle(Vec3d from, Vec3d to, int age, boolean wind) {
		BlockPos start = BlockPos.ofFloored(from);
		if (!mc.world.isChunkLoaded(start) || (wind && start.getY() > mc.world.getTopYInclusive() + 30)) return from;
		BlockHitResult block = traceBlocks(from, to);
		Vec3d nearest = block.getType() == HitResult.Type.MISS ? null : block.getPos();
		double margin = GrapplerAim.margin(age);
		for (Entity other : mc.world.getOtherEntities(mc.player, new Box(from, to).expand(margin),
				entity -> entity != trackedPearl && entity.canBeHitByProjectile()
						&& (!wind || (!(entity instanceof AbstractWindChargeEntity) && entity.getType() != EntityType.END_CRYSTAL)))) {
			Vec3d hit = other.getBoundingBox().expand(margin).raycast(from, nearest == null ? to : nearest).orElse(null);
			if (hit != null) nearest = hit;
		}
		return nearest;
	}

	private BlockHitResult traceBlocks(Vec3d start, Vec3d end) {
		return mc.world.getCollisionsIncludingWorldBorder(new RaycastContext(start, end,
				RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, ShapeContext.absent()));
	}

	private float getInitialRotationYaw() {
		return AntibanbyDaduncs.hasSentRotation()
				? AntibanbyDaduncs.getLastSentYaw()
				: mc.player.getYaw();
	}

	private float getInitialRotationPitch() {
		return MathHelper.clamp(
				AntibanbyDaduncs.hasSentRotation() ? AntibanbyDaduncs.getLastSentPitch() : mc.player.getPitch(),
				-90.0f, 90.0f);
	}

	private boolean canSmoothReturn() {
		return mc.player != null && mc.world != null
				&& mc.currentScreen == null && mc.getOverlay() == null && mc.isWindowFocused()
				&& mc.player.isAlive() && !mc.player.isSpectator() && !mc.player.hasVehicle();
	}

	private void stopSilentImmediately() {
		holdSilentTicks = -1;
		returningSilent = false;
		SilentRot.stop(this);
		currentYaw = 0.0f;
		currentPitch = 0.0f;
	}

	private void beginSilentReturn() {
		if (!SilentRot.isOwnedBy(this) || !canSmoothReturn()) {
			stopSilentImmediately();
			return;
		}
		currentYaw = SilentRot.yaw();
		currentPitch = SilentRot.pitch();
		returningSilent = true;
		stepSilentReturn();
	}

	private void stepSilentReturn() {
		if (!SilentRot.isOwnedBy(this) || !canSmoothReturn()) {
			stopSilentImmediately();
			return;
		}
		if (lastStepTick == mc.player.age) {
			SilentRot.set(currentYaw, currentPitch, this);
			return;
		}

		double scale = RotationUtils.mouseScale();
		float f = (float) (scale * 0.15F);
		if (f <= 1.0E-5f) f = 0.15f;
		int maxSteps = Math.max(1, (int) (60.0f / f));

		float camYaw = mc.player.getYaw();
		float camPitch = MathHelper.clamp(mc.player.getPitch(), -90.0f, 90.0f);
		float diffY = MathHelper.wrapDegrees(camYaw - currentYaw);
		float diffP = camPitch - currentPitch;

		if (Math.abs(diffY) <= f * 0.5f && Math.abs(diffP) <= f * 0.5f) {
			stopSilentImmediately();
			return;
		}

		lastStepTick = mc.player.age;

		int nYaw = MathHelper.clamp(Math.round(diffY / f), -maxSteps, maxSteps);
		float nextYaw = currentYaw + (float) (nYaw * scale) * 0.15F;

		int nPitch = MathHelper.clamp(Math.round(diffP / f), -maxSteps, maxSteps);
		int maxUp = (int) Math.floor((90.0f - currentPitch) / f);
		int maxDown = (int) Math.ceil((-90.0f - currentPitch) / f);
		nPitch = MathHelper.clamp(nPitch, maxDown, maxUp);
		float nextPitch = MathHelper.clamp(currentPitch + (float) (nPitch * scale) * 0.15F, -90.0f, 90.0f);

		float remY = MathHelper.wrapDegrees(camYaw - nextYaw);
		float remP = camPitch - nextPitch;
		if ((Math.abs(remY) <= f * 0.5f && Math.abs(remP) <= f * 0.5f)
				|| (nYaw == 0 && nPitch == 0)) {
			stopSilentImmediately();
			return;
		}

		currentYaw = nextYaw;
		currentPitch = nextPitch;
		SilentRot.set(currentYaw, currentPitch, this);
	}

	private boolean hasHotbarItems() {
		if (mc.player == null) return false;
		return InventoryUtils.hasItemInHotbar(i -> i == Items.ENDER_PEARL)
				&& InventoryUtils.hasItemInHotbar(i -> i == Items.WIND_CHARGE);
	}

	private void finish() {
		if (switchBack.getValue() && prevSlot >= 0 && mc.player != null) {
			if (!mc.player.isUsingItem() && AntibanbyDaduncs.canSwapSlotNow() && !AntibanbyDaduncs.isSlotPending()) {
				InventoryUtils.setInvSlot(prevSlot);
			}
		}
		if (holdSilentTicks < 0) {
			if (isEnabled() && SilentRot.on() && SilentRot.isAvailableTo(this) && canSmoothReturn()) {
				beginSilentReturn();
			} else {
				returningSilent = false;
				SilentRot.stop(this);
			}
		}
		reset();
	}

	private void reset() {
		stage = 0;
		prevSlot = -1;
		expectedSlot = -1;
		startTick = -1;
		pearlThrownAge = -1;
		rotateStartAge = -1;
		latestPearlIdBeforeThrow = -1;
		trackedPearl = null;
		pearlAgeOffset = 0;
		predictedPearl = null;
		if (holdSilentTicks < 0 && !returningSilent) {
			lastStepTick = -1;
			currentYaw = 0.0f;
			currentPitch = 0.0f;
		}
	}
}
