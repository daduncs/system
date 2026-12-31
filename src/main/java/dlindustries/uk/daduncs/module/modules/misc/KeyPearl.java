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

package dlindustries.uk.daduncs.module.modules.misc;

import dlindustries.uk.daduncs.event.events.HudListener;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.mixin.KeyBindingAccessor;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.bind;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.mode;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.InventoryUtils;
import dlindustries.uk.daduncs.utils.KeyUtils;
import dlindustries.uk.daduncs.utils.RotationUtils;
import dlindustries.uk.daduncs.utils.rotation.Rotation;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.Comparator;
import java.util.List;

public final class KeyPearl extends Module implements TickListener, HudListener {

	public enum Mode {
		Fov,
		Distance
	}

	private final bind activateKey = new bind(EncryptedString.of("Activate Key"), -1, false);
	private final bind aggroPearlKey = new bind(EncryptedString.of("Aggro Pearl Key"), -1, false);

	private final mode<Mode> mode = new mode<>(EncryptedString.of("Mode"), Mode.Fov, Mode.class);
	private final bool silent = new bool(EncryptedString.of("Silent"), true)
			.setDescription(EncryptedString.of("Silently aim aggro pearl without flicking your screen"));

	private final number distance = new number(EncryptedString.of("Distance"), -5.0, 5.0, 1.0, 0.1)
			.setTag(EncryptedString.of("read desc"))
			.setShowDescription(true)
			.setDescription(EncryptedString.of("preferred landing distance between you and the opponent after throwing an aggro pearl"));

	private final bool predict = new bool(EncryptedString.of("Predict"), true)
			.setTag(EncryptedString.of("read desc"))
			.setShowDescription(true)
			.setDescription(EncryptedString.of("predicts where target will go based on target velocity"));

	private final bool normalPearlFallback = new bool(EncryptedString.of("Normal Pearl Fallback"), false)
			.setDescription(EncryptedString.of("Throw at your crosshair if Aggro Pearl has no target or clear path, or aiming times out"));

	private final bool switchBack = new bool(EncryptedString.of("Switch Back"), true);
	private final number switchslot = new number(EncryptedString.of("Switch Slot"), 1, 9, 1, 1)
			.setDescription(EncryptedString.of("The slot it returns to after pearling (e.g., your sword slot)"));

	private int stage = 0;
	private int pearlSlot = -1;
	private int expectedSlot = -1;
	private int startTick = -1;
	private int rotateStartAge = -1;
	private int stepCounter = 0;
	private int holdSilentTicks = -1;
	private int lastStepTick = -1;

	private boolean wasNormalPressed = false;
	private boolean pendingSharedUse;
	private boolean wasAggroPressed = false;
	private boolean isAggro = false;
	private boolean returningSilent = false;

	private PlayerEntity aggroTarget;

	private float currentYaw = 0.0f;
	private float currentPitch = 0.0f;

	public KeyPearl() {
		super(EncryptedString.of("Key Pearl"),
				EncryptedString.of("Switches to an ender pearl and throws it when you press a bind"),
				-1,
				Category.CRYSTAL);
		addSettings(activateKey, aggroPearlKey, mode, silent, distance, predict, normalPearlFallback, switchBack, switchslot);
	}

	public boolean isBusy() {
		return stage != 0 || holdSilentTicks >= 0 || returningSilent;
	}

	@Override
	public void onEnable() {
		eventManager.add(TickListener.class, this);
		eventManager.add(HudListener.class, this);
		wasNormalPressed = false;
		wasAggroPressed = false;
		reset();
		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(TickListener.class, this);
		eventManager.remove(HudListener.class, this);
		if (SilentRot.isOwnedBy(this)
				&& mc.player != null && mc.world != null
				&& mc.player.isAlive() && !mc.player.isDead()
				&& !mc.player.isSpectator() && !mc.player.hasVehicle()) {
			SilentRot.releaseGracefully(this);
			holdSilentTicks = -1;
			returningSilent = false;
		} else {
			stopSilentImmediately();
		}
		wasNormalPressed = false;
		wasAggroPressed = false;
		reset();
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		stopSilentImmediately();
		wasNormalPressed = false;
		wasAggroPressed = false;
		reset();
	}

	@Override
	public void onRenderHud(HudEvent event) {
		if (mc.player == null || mc.currentScreen != null || mc.getOverlay() != null
				|| !mc.isWindowFocused() || !mc.player.isAlive()
				|| stage != 2 || !isAggro || silent.getValue() || !SilentRot.isAvailableTo(this))
			return;

	}

	@Override
	public void onTick() {
		pendingSharedUse = false;
		if (mc.player == null || mc.world == null) {
			stopSilentImmediately();
			reset();
			return;
		}

		if (!mc.player.isAlive() || mc.player.isDead() || mc.player.isSpectator() || mc.player.hasVehicle()) {
			wasNormalPressed = false;
			wasAggroPressed = false;
			stopSilentImmediately();
			if (stage != 0) {
				reset();
			}
			return;
		}

		if (mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused()) {
			// Holding the normal bind across a menu close isn't another press.
			// A shared bind must not fall through to the other action either.
			wasNormalPressed = mc.currentScreen != null && KeyUtils.isKeyPressed(activateKey.getKey());
			wasAggroPressed = wasNormalPressed && aggroPearlKey.getKey() == activateKey.getKey();
			if (stage != 0) {
				stage = 0;
				isAggro = false;
				aggroTarget = null;
				startTick = -1;
				rotateStartAge = -1;
				stepCounter = 0;
				lastStepTick = -1;
				pearlSlot = -1;
				expectedSlot = -1;
			}
			if (SilentRot.isOwnedBy(this)) {
				currentYaw = SilentRot.yaw();
				currentPitch = SilentRot.pitch();
				SilentRot.set(currentYaw, currentPitch, this);
				holdSilentTicks = -1;
				returningSilent = true;
			} else {
				holdSilentTicks = -1;
				returningSilent = false;
			}
			return;
		}

		boolean isNormalDown = KeyUtils.isKeyPressed(activateKey.getKey());
		boolean isAggroDown = KeyUtils.isKeyPressed(aggroPearlKey.getKey());

		if (stage == 0 && isNormalDown && !wasNormalPressed) {
			startNormalSequence();
		} else if (stage == 0 && isAggroDown && !wasAggroPressed) {
			startAggroSequence();
		}

		wasNormalPressed = isNormalDown;
		wasAggroPressed = isAggroDown;

		if (stage != 0 && startTick >= 0 && mc.player.age - startTick > 30) {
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

		// A wheel change during a deferred throw is already visible here.
		// Keep a newly held pearl usable, but don't undo a switch away.
		if (stage == 1 && !isAggro && startTick != mc.player.age
				&& mc.player.getInventory().getSelectedSlot() != expectedSlot
				&& dlindustries.uk.daduncs.managers.InputContext.queuedHotbarSlot() < 0
				&& !mc.player.getMainHandStack().isOf(Items.ENDER_PEARL)) {
			finish();
			return;
		}
		if (pearlSlot >= 0) {
			// Wheel changes are already visible. Number keys run after this tick callback.
			int next = isAggro ? -1 : dlindustries.uk.daduncs.managers.InputContext.queuedHotbarSlot();
			// A new number press can keep this slot instead of switching back.
			if (mc.player.getInventory().getSelectedSlot() != pearlSlot
					|| (next >= 0 && (next != pearlSlot || (stage == 3 && independentNumber(next))))) {
				finish();
				return;
			}
		}
		if (!SilentRot.isAvailableTo(this)) return;
		switch (stage) {
			case 1: {
				if (!hasPearlInHotbar()) {
					finish();
					break;
				}
				// Drop or Swap Hands can postpone selection while the shared
				// click still launches a pearl from either hand this tick.
				var use = (KeyBindingAccessor) mc.options.useKey;
				pendingSharedUse = !isAggro && isNormalDown && startTick == mc.player.age
						&& use.getTimesPressed() > 0 && use.getBoundKey().getCode() == activateKey.getKey();
				if (mc.player.isUsingItem() || !AntibanbyDaduncs.canSwapSlotNow() || AntibanbyDaduncs.isSlotPending()) {
					// Swap or Drop can outlast a number press on the same slot.
					// Recheck what is actually held after vanilla processes both.
					if (!isAggro && startTick != mc.player.age && AntibanbyDaduncs.hasPendingInventoryKey()) {
						int next = dlindustries.uk.daduncs.managers.InputContext.queuedHotbarSlot();
						if (next >= 0 && next == expectedSlot && independentNumber(next)) expectedSlot = -1;
					}
					break;
				}
				// Vanilla applies this number before the next tick. Avoid
				// selecting another stack that the same press would undo.
				int queued = isAggro ? -1 : dlindustries.uk.daduncs.managers.InputContext.queuedHotbarSlot();
				if (queued >= 0) {
					if (!mc.player.getInventory().getStack(queued).isOf(Items.ENDER_PEARL)
							|| (independentNumber(queued) && !wouldSelectPearl(queued))) {
						finish();
						return;
					}
					pearlSlot = queued;
					stage = 2;
				} else if ((!isAggro && mc.player.getMainHandStack().isOf(Items.ENDER_PEARL))
						|| InventoryUtils.selectItemFromHotbar(Items.ENDER_PEARL)) {
					pearlSlot = mc.player.getInventory().getSelectedSlot();
					stage = 2;
				}
				break;
			}
			case 2: {
				if (!mc.player.getMainHandStack().isOf(Items.ENDER_PEARL)) {
					finish();
					return;
				}

				if (!isAggro) {
					if (holdSilentTicks >= 0 || returningSilent) {
						return;
					}
					if (mc.player.isUsingItem() || !AntibanbyDaduncs.canUseItemNow(Hand.MAIN_HAND) || AntibanbyDaduncs.isSlotPending()) {
						return;
					}
					if (mc.player.getItemCooldownManager().isCoolingDown(mc.player.getMainHandStack())) {
						return;
					}

					if (dlindustries.uk.daduncs.utils.WorldUtils.useOnce(mc.player, Hand.MAIN_HAND)) stage = 3;
					return;
				}

				if ((silent.getValue() && rotateStartAge >= 0 && !SilentRot.isOwnedBy(this))
						|| (!silent.getValue() && SilentRot.isOwnedBy(this))) {
					finish();
					return;
				}

				PearlAim aim = validTarget(aggroTarget) ? calculatePearlAngles(aggroTarget) : null;
				if (aim == null || ++stepCounter > 20) {
					if (!normalPearlFallback.getValue()) {
						stage = 3;
						return;
					}

					isAggro = false;
					aggroTarget = null;
					if (SilentRot.isOwnedBy(this)) beginSilentReturn();
					return;
				}
				stepRotation(aim);
				if (mc.player.age > rotateStartAge
						&& Math.abs(currentPitch - aim.pitch()) < 0.005f
						&& Math.abs(MathHelper.wrapDegrees(currentYaw - aim.yaw())) < 0.005f) {
					firePearl();
				}
				break;
			}
			case 3: {
				if (mc.player.isUsingItem() || !AntibanbyDaduncs.canSwapSlotNow() || AntibanbyDaduncs.isSlotPending()) {
					return;
				}

				if (switchBack.getValue() && mc.player != null) {
					int slot = Math.max(1, Math.min(9, switchslot.getValueInt())) - 1;
					if (!InventoryUtils.setInvSlot(slot)) return;
				}
				finish();
				break;
			}
		}
	}

	public void onSharedUseAccepted(boolean pearlUsed) {
		if (!pendingSharedUse || isAggro || mc.player == null) return;
		if (stage == 1) {
			// No slot was selected, so there is nothing to switch back from.
			if (pearlUsed) finish();
			return;
		}
		// The last pearl may already be gone when vanilla reports success.
		if (stage != 2 || mc.player.getInventory().getSelectedSlot() != pearlSlot) return;
		pendingSharedUse = false;
		stage = 3;
	}

	// An independent number used to cancel on the next tick if it
	// displaced the held or first pearl. Decide before sending a slot.
	private boolean wouldSelectPearl(int slot) {
		if (mc.player.getMainHandStack().isOf(Items.ENDER_PEARL)) {
			return mc.player.getInventory().getSelectedSlot() == slot;
		}
		for (int i = 0; i < slot; i++) {
			if (mc.player.getInventory().getStack(i).isOf(Items.ENDER_PEARL)) return false;
		}
		return true;
	}

	private boolean independentNumber(int slot) {
		var number = (KeyBindingAccessor) mc.options.hotbarKeys[slot];
		return number.getBoundKey().getCode() != activateKey.getKey();
	}

	private void startNormalSequence() {
		if (mc.player == null || !hasPearlInHotbar()) {
			return;
		}
		// A separate number key can select the item for this shared Use
		// before the click. Don't sync a different pearl stack first.
		int next = dlindustries.uk.daduncs.managers.InputContext.queuedHotbarSlot();
		if (next >= 0 && independentNumber(next) && (next != mc.player.getInventory().getSelectedSlot()
				|| !mc.player.getMainHandStack().isOf(Items.ENDER_PEARL))) {
			var use = (KeyBindingAccessor) mc.options.useKey;
			if (use.getTimesPressed() > 0 && use.getBoundKey().getCode() == activateKey.getKey()) return;
		}
		isAggro = false;
		expectedSlot = next >= 0 ? next : mc.player.getInventory().getSelectedSlot();
		startTick = mc.player.age;
		stage = 1;
	}

	private void startAggroSequence() {
		if (mc.player == null || !hasPearlInHotbar() || isPearlCoolingDown()
				|| (!silent.getValue() && (holdSilentTicks >= 0 || returningSilent))) {
			return;
		}

		PlayerEntity target = findTarget();
		if (target == null) {
			if (normalPearlFallback.getValue()) startNormalSequence();
			return;
		}

		holdSilentTicks = -1;
		returningSilent = false;
		aggroTarget = target;
		isAggro = true;
		startTick = mc.player.age;
		currentYaw = getInitialRotationYaw();
		currentPitch = getInitialRotationPitch();
		rotateStartAge = -1;
		stepCounter = 0;
		lastStepTick = -1;
		stage = 1;
	}

	private void firePearl() {
		if (mc.player.isUsingItem() || !AntibanbyDaduncs.canUseItemNow(Hand.MAIN_HAND) || AntibanbyDaduncs.isSlotPending()
				|| mc.player.getItemCooldownManager().isCoolingDown(mc.player.getMainHandStack())) {
			return;
		}

		boolean used = dlindustries.uk.daduncs.utils.WorldUtils.useItem(mc.player, Hand.MAIN_HAND);
		if (used && silent.getValue()) holdSilentTicks = mc.player.age + 2;

		if (used) stage = 3;
	}

	private float rotationStep() {
		double sens = mc.options != null && mc.options.getMouseSensitivity() != null
				? mc.options.getMouseSensitivity().getValue() : 0.5;
		double fSens = sens * (double) 0.6F + (double) 0.2F;
		float f = (float) (fSens * fSens * fSens * 8.0 * 0.15);
		if (f <= 1.0E-5f) f = 0.15f;
		return f;
	}

	private void stepRotation(PearlAim aim) {
		if (lastStepTick == mc.player.age) {
			if (silent.getValue()) {
				SilentRot.set(currentYaw, currentPitch, this);
			}
			return;
		}
		lastStepTick = mc.player.age;

		float f = rotationStep();
		int maxSteps = Math.max(1, (int) (60.0f / f));

		float startY = rotateStartAge >= 0 ? currentYaw : getInitialRotationYaw();
		float startP = rotateStartAge >= 0 ? currentPitch : getInitialRotationPitch();

		float diffY = MathHelper.wrapDegrees(aim.yaw() - startY);
		int nYaw = Math.round(diffY / f);
		if (nYaw > maxSteps) nYaw = maxSteps;
		else if (nYaw < -maxSteps) nYaw = -maxSteps;
		double scale = RotationUtils.mouseScale();
		currentYaw = startY + RotationUtils.mouseDelta(nYaw, scale);

		float diffP = aim.pitch() - startP;
		int nPitch = Math.round(diffP / f);
		if (nPitch > maxSteps) nPitch = maxSteps;
		else if (nPitch < -maxSteps) nPitch = -maxSteps;

		int maxUp = (int) Math.floor((90.0f - startP) / f);
		int maxDown = (int) Math.ceil((-90.0f - startP) / f);
		if (nPitch > maxUp) nPitch = maxUp;
		if (nPitch < maxDown) nPitch = maxDown;
		currentPitch = MathHelper.clamp(startP + RotationUtils.mouseDelta(nPitch, scale), -90.0f, 90.0f);

		if (rotateStartAge < 0) {
			rotateStartAge = mc.player.age;
		}

		if (silent.getValue()) {
			SilentRot.set(currentYaw, currentPitch, this);
		} else {
			mc.player.setYaw(currentYaw);
			mc.player.setPitch(currentPitch);
			mc.player.lastYaw = currentYaw;
			mc.player.lastPitch = currentPitch;
		}
	}

	private PlayerEntity findTarget() {

		return mc.world.getPlayers().stream()
				.filter(this::validTarget)
				.sorted(Comparator.comparingDouble(this::targetMetric))
				.filter(player -> calculatePearlAngles(player) != null)
				.findFirst().orElse(null);
	}

	private boolean validTarget(PlayerEntity target) {
		return target != null && target != mc.player && target.isAlive() && !target.isRemoved()
				&& !target.isSpectator() && target.getHealth() > 0 && mc.player.distanceTo(target) <= 55.0
				&& !dlindustries.uk.daduncs.System.INSTANCE.getFriendManager().isFriend(target);
	}

	private double targetMetric(PlayerEntity player) {
		if (mode.isMode(Mode.Distance)) return mc.player.distanceTo(player);
		Rotation rot = RotationUtils.getDirection(mc.player.getEyePos(), player.getBoundingBox().getCenter());
		return RotationUtils.getAngleToRotation(rot);
	}

	private PearlAim calculatePearlAngles(PlayerEntity target) {
		Vec3d start = mc.player.getEyePos().add(0, -0.1F, 0);
		Vec3d movement = mc.player.getEntityPos().subtract(mc.player.getLastRenderPos());
		if (mc.player.isOnGround()) movement = new Vec3d(movement.x, 0, movement.z);
		PearlAim.Target[] path = predictTarget(target, start);
		float yaw = rotateStartAge < 0 ? getInitialRotationYaw() : currentYaw;
		float pitch = rotateStartAge < 0 ? getInitialRotationPitch() : currentPitch;
		return PearlAim.solve(start, movement, path, yaw, pitch, rotationStep(), this::inWater,
				(from, to) -> hitsObstacle(from, to, target));
	}

	private PearlAim.Target[] predictTarget(PlayerEntity target, Vec3d start) {
		PearlAim.Target[] path = new PearlAim.Target[PearlAim.MAX_TICKS + 1];
		boolean extrapolate = predict.getValue();
		Vec3d observed = target.getEntityPos().subtract(target.getLastRenderPos());

		Vec3d pos = extrapolate ? target.getInterpolator().getLerpedPos() : target.getEntityPos();
		Box box = target.getBoundingBox().offset(pos.subtract(target.getEntityPos()));
		Vec3d velocity = observed.lengthSquared() > 9.0 ? Vec3d.ZERO : observed;
		boolean grounded = target.isOnGround();
		boolean knockback = target.hurtTime > 0 || velocity.horizontalLength() > 0.4;
		if (target.hurtTime >= 8 && target.getVelocity().lengthSquared() > velocity.lengthSquared()) {
			velocity = target.getVelocity();
			if (velocity.y > 0) grounded = false;
		}
		Vec3d landing = landingPoint(start, pos);
		for (int tick = 1; tick <= PearlAim.MAX_TICKS; tick++) {
			if (extrapolate && (!grounded || velocity.lengthSquared() > 1.0E-6)) {
				boolean water = inWater(pos);
				if (mc.world.getBlockState(BlockPos.ofFloored(pos)).isOf(Blocks.COBWEB)) {
					velocity = new Vec3d(velocity.x * 0.25, velocity.y * 0.05, velocity.z * 0.25);
				}

				double friction = 1.0;
				if (water) friction = 0.8;
				else if (!grounded) friction = 0.91;
				else if (knockback) {
					friction = mc.world.getBlockState(BlockPos.ofFloored(pos.x, pos.y - 0.1, pos.z))
							.getBlock().getSlipperiness() * 0.91;
				}
				double vy = water ? velocity.y * 0.8 - 0.02
						: grounded ? -0.08 : (velocity.y - target.getFinalGravity()) * 0.98;
				Vec3d requested = new Vec3d(velocity.x * friction, vy, velocity.z * friction);
				Vec3d moved = Entity.adjustMovementForCollisions(target, requested, box, mc.world, List.of());
				grounded = requested.y < 0 && moved.y != requested.y;
				velocity = new Vec3d(moved.x == requested.x ? moved.x : 0,
						moved.y == requested.y ? moved.y : 0, moved.z == requested.z ? moved.z : 0);
				if (moved.lengthSquared() > 0) {
					pos = pos.add(moved);
					box = box.offset(moved);
					landing = landingPoint(start, pos);
				}
			}

			double margin = Math.clamp((tick - 2) / 20.0, 0, 0.3);
			path[tick] = new PearlAim.Target(landing, box.expand(margin));
		}
		return path;
	}

	private Vec3d landingPoint(Vec3d start, Vec3d feet) {
		double dx = feet.x - start.x, dz = feet.z - start.z;
		double range = Math.hypot(dx, dz);
		if (range < 0.5) return null;
		double scale = Math.max(0.5, range - distance.getValue()) / range;
		Vec3d above = new Vec3d(start.x + dx * scale, feet.y + 1.0, start.z + dz * scale);
		BlockHitResult ground = traceBlocks(above, above.add(0, -21, 0));
		return ground.getType() == HitResult.Type.BLOCK ? ground.getPos() : null;
	}

	private boolean inWater(Vec3d pos) {
		return mc.world.getFluidState(BlockPos.ofFloored(pos)).isIn(FluidTags.WATER);
	}

	private BlockHitResult traceBlocks(Vec3d from, Vec3d to) {
		return mc.world.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.COLLIDER,
				RaycastContext.FluidHandling.NONE, mc.player));
	}

	private boolean hitsObstacle(Vec3d from, Vec3d to, PlayerEntity target) {
		if (traceBlocks(from, to).getType() == HitResult.Type.BLOCK) return true;
		for (Entity other : mc.world.getOtherEntities(mc.player, new Box(from, to).expand(0.3),
				entity -> entity != target && entity.canBeHitByProjectile())) {
			if (other.getBoundingBox().expand(0.3).raycast(from, to).isPresent()) return true;
		}
		return false;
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

	private static boolean sameCameraAngle(float from, float computed, float camera) {
		float magnitude = Math.max(Math.abs(from), Math.abs(camera));
		return Math.abs(computed - camera) <= Math.min(0.0001f, 4 * Math.ulp(magnitude));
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

		float f = rotationStep();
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
		double scale = RotationUtils.mouseScale();
		float nextYaw = currentYaw + RotationUtils.mouseDelta(nYaw, scale);

		int nPitch = MathHelper.clamp(Math.round(diffP / f), -maxSteps, maxSteps);
		int maxUp = (int) Math.floor((90.0f - currentPitch) / f);
		int maxDown = (int) Math.ceil((-90.0f - currentPitch) / f);
		nPitch = MathHelper.clamp(nPitch, maxDown, maxUp);
		float nextPitch = MathHelper.clamp(currentPitch + RotationUtils.mouseDelta(nPitch, scale), -90.0f, 90.0f);

		float remY = MathHelper.wrapDegrees(camYaw - nextYaw);
		float remP = camPitch - nextPitch;
		if ((Math.abs(remY) <= f * 0.5f && Math.abs(remP) <= f * 0.5f)
				|| (nYaw == 0 && nPitch == 0)) {
			if (nextYaw != camYaw && sameCameraAngle(currentYaw, nextYaw, camYaw))
				mc.player.setYaw(nextYaw);
			if (nextPitch != camPitch && sameCameraAngle(currentPitch, nextPitch, camPitch))
				mc.player.setPitch(nextPitch);
			stopSilentImmediately();
			return;
		}

		currentYaw = nextYaw;
		currentPitch = nextPitch;
		SilentRot.set(currentYaw, currentPitch, this);
	}

	private boolean isPearlCoolingDown() {
		if (mc.player == null) return false;
		if (mc.player.getMainHandStack().isOf(Items.ENDER_PEARL)) {
			return mc.player.getItemCooldownManager().isCoolingDown(mc.player.getMainHandStack());
		}
		for (int i = 0; i < 9; i++) {
			ItemStack stack = mc.player.getInventory().getStack(i);
			if (stack.isOf(Items.ENDER_PEARL)) {
				return mc.player.getItemCooldownManager().isCoolingDown(stack);
			}
		}
		return false;
	}

	private boolean hasPearlInHotbar() {
		return mc.player != null && InventoryUtils.hasItemInHotbar(i -> i == Items.ENDER_PEARL);
	}

	private void finish() {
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
		pendingSharedUse = false;
		stage = 0;
		pearlSlot = -1;
		expectedSlot = -1;
		isAggro = false;
		aggroTarget = null;
		startTick = -1;
		rotateStartAge = -1;
		stepCounter = 0;
		if (holdSilentTicks < 0 && !returningSilent) {
			lastStepTick = -1;
			currentYaw = 0.0f;
			currentPitch = 0.0f;
		}
	}
}
