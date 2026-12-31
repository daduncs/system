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

package dlindustries.uk.daduncs.module.modules.sword;

import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.event.events.AttackListener;
import dlindustries.uk.daduncs.event.events.BlockBreakingListener;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.mixin.MinecraftClientAccessor;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.modules.client.Friends;
import dlindustries.uk.daduncs.module.modules.crystal.HitManager;
import dlindustries.uk.daduncs.module.modules.mace.MaceSwap;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.mode;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.RotationUtils;
import dlindustries.uk.daduncs.utils.WorldUtils;
import dlindustries.uk.daduncs.utils.rotation.Rotation;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.function.BiPredicate;

public final class SilentHitbox extends Module implements AttackListener, BlockBreakingListener, TickListener {

	public enum Timing {
		PRE_AIM("Pre-Aim"),
		SAME_TICK("Same Tick");

		private final String label;

		Timing(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	private static final double HARD_MAX_REACH = 3.0;
	private static final double HITBOX_INSET = 0.03;
	private static final double MAX_DYNAMIC_INSET = 0.16;
	private static final double MAX_SAME_TICK_INSET = 0.18;
	private static final double CLOSING_GRACE_REACH = 0.45;
	private static final double MAX_PREDICT_STEP = 0.8;
	private static final int MAX_AIM_TICKS = 6;
	private static final int RAY_SAMPLES = 12;
	private static final int REFINEMENT_ITERS = 6;
	private static final int MAX_PULLBACK_STEPS = 12;

	private enum Stage {
		IDLE,
		AIMING,
		HOLD_ATTACK,
		RETURNING
	}

	public record AimResult(float yaw, float pitch, double cursorDistance) {
	}

	private final mode<Timing> timing = new mode<>(EncryptedString.of("Timing"), Timing.SAME_TICK, Timing.class)
			.setDescription(EncryptedString.of("Pre-Aim sends a predicted silent look tick before attacking (like Grappler); Same Tick attacks on the click tick like a vanilla mouse flick"))
			.setModeTag(Timing.PRE_AIM, EncryptedString.of("READ DESC"))
			.setModeDescription(Timing.PRE_AIM, EncryptedString.of("This will artificially add 50ms delay to your hits"));

	private final number activationFov = new number(EncryptedString.of("Activation FOV"), 1.0, 180.0, 30.0, 1.0)
			.setDescription(EncryptedString.of("Maximum FOV cone around your crosshair to activate on a missed attack"));

	private final number reach = new number(EncryptedString.of("Reach"), 1.0, HARD_MAX_REACH, HARD_MAX_REACH, 0.05)
			.setDescription(EncryptedString.of("Maximum reach distance in blocks (capped at vanilla 3.0 block reach)"));

	private final number maxStepPerTick = new number(EncryptedString.of("Max Step"), 5.0, 60.0, 60.0, 1.0)
			.setDescription(EncryptedString.of("Maximum degrees per axis each tick for silent rotations"));

	private final bool allEntities = new bool(EncryptedString.of("All Entities"), false)
			.setDescription(EncryptedString.of("Target all living entities instead of players only"));

	private final bool ignoreFriends = new bool(EncryptedString.of("Ignore Friends"), true)
			.setDescription(EncryptedString.of("Do not silently redirect attacks onto friended players"));

	private Stage stage = Stage.IDLE;
	private LivingEntity targetEntity;
	private int startTick = -1;
	private int rotateStartAge = -1;
	private int lastStepTick = -1;
	private int returnStartAge = -1;
	private float currentYaw;
	private float currentPitch;

	public SilentHitbox() {
		super(EncryptedString.of("Silent Hitbox"),
				EncryptedString.of("Silently adjusts your aim onto an enemy hitbox when an attack misses within FOV and reach"),
				-1,
				Category.SWORD);
		addSettings(timing, activationFov, reach, maxStepPerTick, allEntities, ignoreFriends);
	}

	@Override
	public void onEnable() {

		eventManager.add(AttackListener.class, this, 1);
		eventManager.add(BlockBreakingListener.class, this, 1);
		eventManager.add(TickListener.class, this);
		reset();
		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(AttackListener.class, this);
		eventManager.remove(BlockBreakingListener.class, this);
		eventManager.remove(TickListener.class, this);
		if (SilentRot.isOwnedBy(this) && mc.player != null && mc.world != null
				&& mc.player.isAlive() && !mc.player.isDead()
				&& !mc.player.isSpectator() && !mc.player.hasVehicle()) {
			SilentRot.releaseGracefully(this);
		} else {
			SilentRot.stop(this);
		}
		reset();
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		SilentRot.stop(this);
		reset();
	}

	public boolean isActive() {
		return stage != Stage.IDLE;
	}

	public boolean hasAttackTarget() {
		if (!isEnabled() || mc.player == null || mc.world == null || mc.interactionManager == null
				|| mc.player.isUsingItem() || mc.player.hasVehicle() || mc.interactionManager.isBreakingBlock()
				|| ((MinecraftClientAccessor) mc).getAttackCooldown() > 0) return false;
		var held = mc.player.getMainHandStack();
		if (isPickaxe(held) || held.contains(DataComponentTypes.PIERCING_WEAPON)) return false;
		return resolveAim().candidate() != null;
	}

	@Override
	public void onBlockBreaking(BlockBreakingEvent event) {
		if (stage == Stage.AIMING || stage == Stage.HOLD_ATTACK || stage == Stage.RETURNING) {
			event.cancel();
		}
	}

	@Override
	public void onAttack(AttackEvent event) {
		if (event.isCancelled()) return;
		if (mc.player == null || mc.world == null || mc.interactionManager == null) return;
		if (mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused() || mc.player.isSpectator() || !mc.player.isAlive() || mc.player.isUsingItem() || mc.player.hasVehicle()) return;
		if (mc.interactionManager.isBreakingBlock() || ((MinecraftClientAccessor) mc).getAttackCooldown() > 0) return;

		ItemStack held = mc.player.getMainHandStack();
		if (isPickaxe(held) || held.contains(DataComponentTypes.PIERCING_WEAPON)) return;

		if (!SilentRot.isAvailableTo(this)) return;

		if (stage == Stage.AIMING || stage == Stage.HOLD_ATTACK) {

			event.cancel();
			return;
		}

		if (mc.crosshairTarget != null && mc.crosshairTarget.getType() == HitResult.Type.ENTITY) return;

		if (AntibanbyDaduncs.isInventoryOpenReserved()
				|| AntibanbyDaduncs.hasPendingInventoryKey()
				|| AntibanbyDaduncs.isSlotPending()
				|| AntibanbyDaduncs.isActionSent()) {
			return;
		}

		var aim = resolveAim();
		TargetCandidate best = aim.candidate();
		if (best == null) return;
		double effectiveReach = aim.reach();
		float gcd = aim.gcd();

		event.cancel();

		currentYaw = aim.yaw();
		currentPitch = aim.pitch();

		targetEntity = best.entity;
		startTick = mc.player.age;
		rotateStartAge = -1;
		lastStepTick = -1;
		returnStartAge = -1;
		stage = Stage.AIMING;

		if (timing.isMode(Timing.SAME_TICK)) {
			stepToward(best.currentAim.yaw(), best.currentAim.pitch(), gcd);
			if (WorldUtils.doesRaycastHitEntity(mc.player, targetEntity, currentYaw, currentPitch, effectiveReach)
					&& tryAttack(targetEntity)) {
				return;
			}

			return;
		}

		AimResult initialAim = best.predictedAim != null ? best.predictedAim : best.currentAim;
		stepToward(initialAim.yaw(), initialAim.pitch(), gcd);
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.world == null || mc.interactionManager == null) {
			SilentRot.stop(this);
			reset();
			return;
		}

		if (stage == Stage.IDLE) return;
		if (stage == Stage.RETURNING && dlindustries.uk.daduncs.managers.InputContext.hasQueuedAttack()) {
			SilentRot.stop(this);
			reset();
			return;
		}

		if (mc.player.isSpectator() || !mc.player.isAlive() || mc.player.isDead() || mc.player.hasVehicle()) {
			SilentRot.stop(this);
			reset();
			return;
		}

		if (stage != Stage.AIMING && !SilentRot.isOwnedBy(this)) {
			reset();
			return;
		}

		if (mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused()) {
			if (SilentRot.isOwnedBy(this)) {
				SilentRot.set(currentYaw, currentPitch, this);
				stage = Stage.RETURNING;
				targetEntity = null;
				returnStartAge = -1;
			} else {
				reset();
			}
			return;
		}

		if (!SilentRot.isAvailableTo(this)) {
			reset();
			return;
		}

		switch (stage) {
			case AIMING -> handleAimingTick();
			case HOLD_ATTACK -> handleHoldAttackTick();
			case RETURNING -> stepReturn();
			case IDLE -> {
			}
		}
	}

	private void handleAimingTick() {
		if (mc.player.hasVehicle()) {
			SilentRot.stop(this);
			reset();
			return;
		}

		if (rotateStartAge >= 0 && !SilentRot.isOwnedBy(this)) {
			reset();
			return;
		}

		ItemStack held = mc.player.getMainHandStack();
		if (mc.getOverlay() != null
				|| !mc.isWindowFocused()
				|| isPickaxe(held)
				|| held.contains(DataComponentTypes.PIERCING_WEAPON)
				|| mc.player.isUsingItem()
				|| mc.interactionManager.isBreakingBlock()
				|| !isValidTarget(targetEntity)
				|| (startTick >= 0 && mc.player.age - startTick > MAX_AIM_TICKS)) {
			beginReturning();
			return;
		}

		double effectiveReach = getEffectiveReach();
		float gcd = computeGcd(RotationUtils.getSensitivity());
		boolean sameTickMode = timing.isMode(Timing.SAME_TICK);
		boolean serverHasSilentAngle = rotateStartAge >= 0 && mc.player.age > rotateStartAge;
		LivingEntity target = targetEntity;
		Vec3d eyePos = mc.player.getEyePos();
		Box targetBox = target.getBoundingBox();

		boolean fastPathReady = sameTickMode || (serverHasSilentAngle && isServerAlignedToCurrentAngle());
		boolean fastPathMarginOk = !sameTickMode || rayHitsBox(eyePos, currentYaw, currentPitch, insetBox(targetBox, HITBOX_INSET), effectiveReach);
		if (fastPathReady && fastPathMarginOk && WorldUtils.doesRaycastHitEntity(mc.player, target, currentYaw, currentPitch, effectiveReach)) {
			SilentRot.set(currentYaw, currentPitch, this);
			if (((MinecraftClientAccessor) mc).getAttackCooldown() == 0) {
				tryAttack(target);
			}
			return;
		}

		Vec3d playerStep = predictPlayerStep(mc.player);
		Vec3d targetStep = getEntityStep(target);
		double motionInset = computeMotionInset(playerStep, targetStep, sameTickMode);
		AimResult updated;
		if (sameTickMode) {
			Vec3d nextEye = eyePos.add(playerStep);
			Box nextBox = targetBox.offset(targetStep);
			updated = findSameTickSafeAim(
					eyePos,
					nextEye,
					currentYaw,
					currentPitch,
					targetBox,
					nextBox,
					effectiveReach,
					gcd,
					motionInset,
					(yaw, pitch) -> WorldUtils.doesRaycastHitEntity(mc.player, target, yaw, pitch, effectiveReach)
			);
		} else {
			updated = findMinimalAim(
					eyePos,
					currentYaw,
					currentPitch,
					targetBox,
					effectiveReach,
					gcd,
					motionInset,
					(yaw, pitch) -> WorldUtils.doesRaycastHitEntity(mc.player, target, yaw, pitch, effectiveReach)
			);
		}

		if (updated != null) {
			float prevYaw = currentYaw;
			float prevPitch = currentPitch;
			stepToward(updated.yaw(), updated.pitch(), gcd);
			boolean angleUnchanged = Math.abs(MathHelper.wrapDegrees(currentYaw - prevYaw)) < 1.0E-4f
					&& Math.abs(currentPitch - prevPitch) < 1.0E-4f;
			boolean canAttackNow = sameTickMode
					|| (angleUnchanged && serverHasSilentAngle && isServerAlignedToCurrentAngle());
			if (canAttackNow
					&& ((MinecraftClientAccessor) mc).getAttackCooldown() == 0
					&& WorldUtils.doesRaycastHitEntity(mc.player, target, currentYaw, currentPitch, effectiveReach)) {
				tryAttack(target);
			}
			return;
		}

		double currentDist = WorldUtils.getEyeToBoxDistance(mc.player, target);
		if (currentDist <= effectiveReach + CLOSING_GRACE_REACH && mc.player.age - startTick < MAX_AIM_TICKS) {
			Vec3d predEye = eyePos.add(playerStep);
			Box predBox = targetBox.offset(targetStep);
			double predDist = predEye.distanceTo(clampToBox(predEye, predBox));
			if (predDist <= effectiveReach) {
				AimResult predAim = findMinimalAim(
						predEye,
						currentYaw,
						currentPitch,
						predBox,
						effectiveReach,
						gcd,
						motionInset,
						(yaw, pitch) -> canPredictedRayHit(predEye, predBox, yaw, pitch, effectiveReach)
				);
				if (predAim != null) {
					stepToward(predAim.yaw(), predAim.pitch(), gcd);
					return;
				}
			}
		}

		beginReturning();
	}

	private boolean isServerAlignedToCurrentAngle() {
		return AntibanbyDaduncs.hasSentRotation()
				&& Math.abs(MathHelper.wrapDegrees(currentYaw - AntibanbyDaduncs.getLastSentYaw())) < 1.0E-3f
				&& Math.abs(currentPitch - AntibanbyDaduncs.getLastSentPitch()) < 1.0E-3f;
	}

	private boolean tryAttack(LivingEntity target) {
		if (mc.player == null || mc.interactionManager == null || mc.interactionManager.isBreakingBlock()) {
			return false;
		}
		if (mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused()) {
			return false;
		}
		if (((MinecraftClientAccessor) mc).getAttackCooldown() > 0) {
			return false;
		}
		if (mc.player.getMainHandStack().contains(DataComponentTypes.PIERCING_WEAPON)) {
			return false;
		}
		if (!AntibanbyDaduncs.canAttackNow() || AntibanbyDaduncs.isSlotPending()) {
			return false;
		}

		HitManager hitManager = HitManager.getInstance();
		if (hitManager != null && hitManager.isEnabled()) {
			hitManager.swapWeapon(target);
		}

		MaceSwap maceSwap = MaceSwap.getInstance();
		if (maceSwap != null && maceSwap.isEnabled()) {
			maceSwap.handleAttack(target);
		}

		if (mc.player.getMainHandStack().contains(DataComponentTypes.PIERCING_WEAPON)) {
			return false;
		}

		if (mc.interactionManager.isBreakingBlock()
				|| ((MinecraftClientAccessor) mc).getAttackCooldown() > 0
				|| !AntibanbyDaduncs.canAttackNow()
				|| AntibanbyDaduncs.isSlotPending()) {
			return false;
		}

		if (WorldUtils.hitEntity(target, true)) {

			SilentRot.set(currentYaw, currentPitch, this);
			returnStartAge = mc.player.age + 1;
			targetEntity = null;
			stage = Stage.HOLD_ATTACK;
			return true;
		}
		return false;
	}

	private void handleHoldAttackTick() {
		if (mc.player.age < returnStartAge) {
			SilentRot.set(currentYaw, currentPitch, this);
			return;
		}
		beginReturning();
	}

	private void beginReturning() {
		targetEntity = null;
		stage = Stage.RETURNING;
		stepReturn();
	}

	private void stepReturn() {
		if (lastStepTick == mc.player.age) {
			SilentRot.set(currentYaw, currentPitch, this);
			return;
		}
		float gcd = computeGcd(RotationUtils.getSensitivity());
		float safeGcd = gcd > 1.0E-5f ? gcd : 0.15f;
		float camYaw = mc.player.getYaw();
		float camPitch = MathHelper.clamp(mc.player.getPitch(), -90.0f, 90.0f);
		float diffY = MathHelper.wrapDegrees(camYaw - currentYaw);
		float diffP = camPitch - currentPitch;

		if (Math.abs(diffY) <= safeGcd * 0.5f && Math.abs(diffP) <= safeGcd * 0.5f) {
			SilentRot.stop(this);
			reset();
			return;
		}

		float prevYaw = currentYaw;
		float prevPitch = currentPitch;
		stepToward(camYaw, camPitch, safeGcd);

		float remY = MathHelper.wrapDegrees(camYaw - currentYaw);
		float remP = camPitch - currentPitch;
		boolean noMovement = Math.abs(MathHelper.wrapDegrees(currentYaw - prevYaw)) < 1.0E-6f
				&& Math.abs(currentPitch - prevPitch) < 1.0E-6f;
		if ((Math.abs(remY) <= safeGcd * 0.5f && Math.abs(remP) <= safeGcd * 0.5f) || noMovement) {
			SilentRot.stop(this);
			reset();
		}
	}

	private void stepToward(float targetYaw, float targetPitch, float gcd) {
		if (lastStepTick == mc.player.age) {
			SilentRot.set(currentYaw, currentPitch, this);
			return;
		}
		lastStepTick = mc.player.age;

		float[] next = stepGcdAngle(currentYaw, currentPitch, targetYaw, targetPitch, gcd, maxStepPerTick.getValueFloat());
		currentYaw = next[0];
		currentPitch = next[1];

		if (rotateStartAge < 0) {
			rotateStartAge = mc.player.age;
		}

		SilentRot.set(currentYaw, currentPitch, this);
	}

	private record AttackAim(float yaw, float pitch, float gcd, double reach, TargetCandidate candidate) {}

	private AttackAim resolveAim() {
		double distance = getEffectiveReach();
		float gcd = computeGcd(RotationUtils.getSensitivity());
		float camYaw = mc.player.getYaw();
		float camPitch = MathHelper.clamp(mc.player.getPitch(), -90.0f, 90.0f);
		float yaw = stage == Stage.RETURNING ? currentYaw : camYaw;
		float pitch = stage == Stage.RETURNING ? currentPitch : camPitch;
		if (AntibanbyDaduncs.hasSentRotation()) {
			yaw = AntibanbyDaduncs.getLastSentYaw();
			pitch = MathHelper.clamp(AntibanbyDaduncs.getLastSentPitch(), -90.0f, 90.0f);
		}
		return new AttackAim(yaw, pitch, gcd, distance, findBestTarget(camYaw, camPitch, yaw, pitch, distance, gcd));
	}

	private double getEffectiveReach() {
		double configured = Math.min(HARD_MAX_REACH, reach.getValue());
		if (mc.player == null) return configured;
		return Math.min(configured, mc.player.getEntityInteractionRange());
	}

	private TargetCandidate findBestTarget(float camYaw, float camPitch, float startYaw, float startPitch, double effectiveReach, float gcd) {
		double maxHalfFov = activationFov.getValue() * 0.5;
		boolean sameTickMode = timing.isMode(Timing.SAME_TICK);
		Vec3d eyePos = mc.player.getEyePos();
		Vec3d playerStep = predictPlayerStep(mc.player);
		Vec3d predEye = eyePos.add(playerStep);
		TargetCandidate best = null;

		Iterable<? extends Entity> candidates = allEntities.getValue()
				? mc.world.getEntities()
				: mc.world.getPlayers();

		for (Entity entity : candidates) {
			if (!(entity instanceof LivingEntity living) || !isValidTarget(living)) continue;

			Vec3d targetStep = getEntityStep(living);
			Box currentBox = living.getBoundingBox();
			Box predBox = currentBox.offset(targetStep);
			double currentDist = WorldUtils.getEyeToBoxDistance(mc.player, living);
			double predDist = predEye.distanceTo(clampToBox(predEye, predBox));

			boolean inReachNow = currentDist <= effectiveReach;
			boolean closingIntoReach = !sameTickMode
					&& currentDist <= effectiveReach + CLOSING_GRACE_REACH
					&& predDist <= effectiveReach;
			if (!inReachNow && !closingIntoReach) continue;

			double motionInset = computeMotionInset(playerStep, targetStep, sameTickMode);

			AimResult currentAim = null;
			if (inReachNow) {
				if (sameTickMode) {
					currentAim = findSameTickSafeAim(
							eyePos,
							predEye,
							startYaw,
							startPitch,
							currentBox,
							predBox,
							effectiveReach,
							gcd,
							motionInset,
							(yaw, pitch) -> WorldUtils.doesRaycastHitEntity(mc.player, living, yaw, pitch, effectiveReach)
					);
				} else {
					currentAim = findMinimalAim(
							eyePos,
							startYaw,
							startPitch,
							currentBox,
							effectiveReach,
							gcd,
							motionInset,
							(yaw, pitch) -> WorldUtils.doesRaycastHitEntity(mc.player, living, yaw, pitch, effectiveReach)
					);
				}
			}

			AimResult predictedAim = null;
			if (!sameTickMode && predDist <= effectiveReach) {
				predictedAim = findMinimalAim(
						predEye,
						startYaw,
						startPitch,
						predBox,
						effectiveReach,
						gcd,
						motionInset,
						(yaw, pitch) -> canPredictedRayHit(predEye, predBox, yaw, pitch, effectiveReach)
				);
			}

			AimResult fovBasis = currentAim != null ? currentAim : predictedAim;
			if (fovBasis == null) continue;
			double fovDist = angularDistance(camYaw, camPitch, fovBasis.yaw(), fovBasis.pitch());
			if (fovDist > maxHalfFov) continue;

			if (best == null || fovDist < best.fovDistance) {
				best = new TargetCandidate(living, fovBasis, predictedAim, fovDist);
			}
		}

		return best;
	}

	private boolean canPredictedRayHit(Vec3d predEye, Box predBox, float yaw, float pitch, double maxReach) {
		if (mc.world == null || mc.player == null) return false;
		Vec3d look = RotationUtils.getPlayerLookVec(yaw, pitch);
		Vec3d reachVec = predEye.add(look.multiply(maxReach));
		var hit = predBox.raycast(predEye, reachVec);
		if (hit.isEmpty()) return false;
		HitResult blockHit = mc.world.raycast(new RaycastContext(
				predEye, hit.get(), RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, mc.player));
		return blockHit.getType() != HitResult.Type.BLOCK
				|| blockHit.getPos().squaredDistanceTo(predEye) >= hit.get().squaredDistanceTo(predEye);
	}

	private boolean isValidTarget(Entity entity) {
		if (entity == null || entity == mc.player || entity.isRemoved() || !entity.isAlive() || !entity.canHit()) {
			return false;
		}
		if (entity.isSpectator() || entity.isInvulnerable()) {
			return false;
		}
		if (entity instanceof LivingEntity living && (living.isDead() || living.getHealth() <= 0.0F)) {
			return false;
		}
		if (entity instanceof PlayerEntity player) {
			if (isFriendBlocked(player)) return false;
			return true;
		}
		return allEntities.getValue();
	}

	private boolean isFriendBlocked(PlayerEntity player) {
		if (System.INSTANCE == null || System.INSTANCE.getFriendManager() == null) return false;
		if (!System.INSTANCE.getFriendManager().isFriend(player)) return false;
		if (ignoreFriends.getValue()) return true;
		if (System.INSTANCE.getModuleManager() == null) return false;
		Friends friends = System.INSTANCE.getModuleManager().getModule(Friends.class);
		return friends != null && friends.isEnabled() && (friends.antiAttack.getValue() || friends.disableAimAssist.getValue());
	}

	private void reset() {
		stage = Stage.IDLE;
		targetEntity = null;
		startTick = -1;
		rotateStartAge = -1;
		lastStepTick = -1;
		returnStartAge = -1;
		currentYaw = 0.0f;
		currentPitch = 0.0f;
	}

	private static Vec3d getEntityStep(Entity entity) {
		if (entity == null) return Vec3d.ZERO;
		Vec3d step = entity.getEntityPos().subtract(entity.getLastRenderPos());
		if (entity.isOnGround() && step.y < 0.0) {
			step = new Vec3d(step.x, 0.0, step.z);
		}
		double lenSq = step.lengthSquared();
		if (lenSq > MAX_PREDICT_STEP * MAX_PREDICT_STEP) {
			step = step.multiply(MAX_PREDICT_STEP / Math.sqrt(lenSq));
		}
		return step;
	}

	private Vec3d predictPlayerStep(PlayerEntity player) {
		if (player == null) return Vec3d.ZERO;
		Vec3d prevStep = getEntityStep(player);
		Vec3d vel = player.getVelocity();
		double dx = Math.abs(vel.x) >= Math.abs(prevStep.x) ? vel.x : prevStep.x;
		double dz = Math.abs(vel.z) >= Math.abs(prevStep.z) ? vel.z : prevStep.z;
		double dy;
		if (player.isOnGround()) {
			dy = (mc.options != null && mc.options.jumpKey.isPressed()) ? 0.42 : Math.max(0.0, vel.y);
		} else {
			dy = (vel.y - 0.08) * 0.98;
		}
		Vec3d step = new Vec3d(dx, dy, dz);
		double lenSq = step.lengthSquared();
		if (lenSq > MAX_PREDICT_STEP * MAX_PREDICT_STEP) {
			step = step.multiply(MAX_PREDICT_STEP / Math.sqrt(lenSq));
		}
		return step;
	}

	private static double relativeHorizSpeed(Vec3d playerStep, Vec3d targetStep) {
		return Math.hypot(targetStep.x - playerStep.x, targetStep.z - playerStep.z);
	}

	public static double computeDynamicInset(double relativeHorizSpeed) {
		return MathHelper.clamp(HITBOX_INSET + Math.max(0.0, relativeHorizSpeed) * 0.30, HITBOX_INSET, MAX_DYNAMIC_INSET);
	}

	public static double computeMotionInset(Vec3d playerStep, Vec3d targetStep, boolean sameTickMode) {
		double horiz = relativeHorizSpeed(playerStep, targetStep);
		double vert = Math.abs((targetStep != null ? targetStep.y : 0.0) - (playerStep != null ? playerStep.y : 0.0));
		double combinedSpeed = Math.hypot(horiz, vert * 0.65);
		double maxInset = sameTickMode ? MAX_SAME_TICK_INSET : MAX_DYNAMIC_INSET;
		return MathHelper.clamp(HITBOX_INSET + combinedSpeed * 0.32, HITBOX_INSET, maxInset);
	}

	public static AimResult findSameTickSafeAim(
			Vec3d currentEye,
			Vec3d nextEye,
			float fromYaw,
			float fromPitch,
			Box currentBox,
			Box nextBox,
			double maxReach,
			float gcd,
			double insetMargin,
			BiPredicate<Float, Float> rayHitsCurrent
	) {
		if (currentEye == null || currentBox == null || maxReach <= 0.0 || rayHitsCurrent == null) return null;

		boolean moving = nextEye != null && nextBox != null && currentEye.squaredDistanceTo(nextEye) > 1.0E-6;
		if (moving) {
			Box safeNextBox = insetBox(nextBox, HITBOX_INSET);
			AimResult dualSafe = findMinimalAim(
					currentEye,
					fromYaw,
					fromPitch,
					currentBox,
					maxReach,
					gcd,
					insetMargin,
					(yaw, pitch) -> rayHitsCurrent.test(yaw, pitch) && rayHitsBox(nextEye, yaw, pitch, safeNextBox, maxReach)
			);
			if (dualSafe != null) return dualSafe;

			AimResult dualExact = findMinimalAim(
					currentEye,
					fromYaw,
					fromPitch,
					currentBox,
					maxReach,
					gcd,
					insetMargin,
					(yaw, pitch) -> rayHitsCurrent.test(yaw, pitch) && rayHitsBox(nextEye, yaw, pitch, nextBox, maxReach)
			);
			if (dualExact != null) return dualExact;
		}

		return findMinimalAim(currentEye, fromYaw, fromPitch, currentBox, maxReach, gcd, insetMargin, rayHitsCurrent);
	}

	public static boolean isPickaxe(ItemStack stack) {
		return stack != null && !stack.isEmpty() && stack.isIn(ItemTags.PICKAXES);
	}

	public static float computeGcd(double sensitivity) {
		double fSens = sensitivity * 0.6 + 0.2;
		return (float) (fSens * fSens * fSens * 8.0 * 0.15);
	}

	public static float[] stepGcdAngle(float startYaw, float startPitch, float targetYaw, float targetPitch, float gcd, float maxStepDeg) {
		float safeGcd = gcd > 1.0E-5f ? gcd : 0.15f;
		int maxSteps = Math.max(1, (int) (maxStepDeg / safeGcd));
		float clampedStartP = MathHelper.clamp(startPitch, -90.0f, 90.0f);
		float clampedTargetP = MathHelper.clamp(targetPitch, -90.0f, 90.0f);

		float diffY = MathHelper.wrapDegrees(targetYaw - startYaw);
		int nYaw = MathHelper.clamp(Math.round(diffY / safeGcd), -maxSteps, maxSteps);

		boolean nativeStep = gcd == computeGcd(RotationUtils.getSensitivity());
		double scale = RotationUtils.mouseScale();
		float nextYaw = startYaw + (nativeStep ? RotationUtils.mouseDelta(nYaw, scale) : nYaw * safeGcd);

		float diffP = clampedTargetP - clampedStartP;
		int nPitch = MathHelper.clamp(Math.round(diffP / safeGcd), -maxSteps, maxSteps);
		int maxUp = (int) Math.floor((90.0f - clampedStartP) / safeGcd);
		int maxDown = (int) Math.ceil((-90.0f - clampedStartP) / safeGcd);
		nPitch = MathHelper.clamp(nPitch, maxDown, maxUp);
		float pitchDelta = nativeStep ? RotationUtils.mouseDelta(nPitch, scale) : nPitch * safeGcd;
		float nextPitch = MathHelper.clamp(clampedStartP + pitchDelta, -90.0f, 90.0f);

		return new float[]{nextYaw, nextPitch};
	}

	public static AimResult findMinimalAim(
			Vec3d eyePos,
			float fromYaw,
			float fromPitch,
			Box box,
			double maxReach,
			float gcd,
			BiPredicate<Float, Float> rayHitsTarget
	) {
		return findMinimalAim(eyePos, fromYaw, fromPitch, box, maxReach, gcd, HITBOX_INSET, rayHitsTarget);
	}

	public static AimResult findMinimalAim(
			Vec3d eyePos,
			float fromYaw,
			float fromPitch,
			Box box,
			double maxReach,
			float gcd,
			double insetMargin,
			BiPredicate<Float, Float> rayHitsTarget
	) {
		if (eyePos == null || box == null || maxReach <= 0.0 || rayHitsTarget == null) return null;

		Vec3d closestToEye = clampToBox(eyePos, box);
		double minEyeDist = eyePos.distanceTo(closestToEye);
		if (minEyeDist > maxReach) return null;

		float safeGcd = gcd > 1.0E-5f ? gcd : 0.15f;
		float clampedFromPitch = MathHelper.clamp(fromPitch, -90.0f, 90.0f);

		Box safeBox = insetBox(box, Math.max(HITBOX_INSET, insetMargin));
		if (rayHitsBox(eyePos, fromYaw, clampedFromPitch, safeBox, maxReach) && rayHitsTarget.test(fromYaw, clampedFromPitch)) {
			return new AimResult(fromYaw, clampedFromPitch, 0.0);
		}

		Vec3d look = RotationUtils.getPlayerLookVec(fromYaw, clampedFromPitch);

		Vec3d projectedSafe = findClosestRayPointOnBox(eyePos, look, fromYaw, clampedFromPitch, safeBox, maxReach);
		AimResult best = evaluatePointNeighborhood(eyePos, fromYaw, clampedFromPitch, safeBox, maxReach, safeGcd, projectedSafe, rayHitsTarget);

		Vec3d closestSafe = clampToBox(eyePos, safeBox);
		if (eyePos.distanceTo(closestSafe) <= maxReach) {
			AimResult cand = evaluatePointNeighborhood(eyePos, fromYaw, clampedFromPitch, safeBox, maxReach, safeGcd, closestSafe, rayHitsTarget);
			if (isBetter(cand, best)) best = cand;
		}
		if (best == null) {
			Vec3d projectedFull = findClosestRayPointOnBox(eyePos, look, fromYaw, clampedFromPitch, box, maxReach);
			AimResult cand = evaluatePointNeighborhood(eyePos, fromYaw, clampedFromPitch, box, maxReach, safeGcd, projectedFull, rayHitsTarget);
			if (isBetter(cand, best)) best = cand;

			AimResult edgeCand = evaluatePointNeighborhood(eyePos, fromYaw, clampedFromPitch, box, maxReach, safeGcd, closestToEye, rayHitsTarget);
			if (isBetter(edgeCand, best)) best = edgeCand;
		}

		if (best == null) {
			best = scanBoxGrid(eyePos, fromYaw, clampedFromPitch, safeBox, maxReach, safeGcd, rayHitsTarget, best);
		}
		if (best == null) {
			best = scanBoxGrid(eyePos, fromYaw, clampedFromPitch, box, maxReach, safeGcd, rayHitsTarget, best);
		}

		if (best != null) {

			Box pullBox = rayHitsBox(eyePos, best.yaw(), best.pitch(), safeBox, maxReach) ? safeBox : box;
			best = pullBackTowardCursor(eyePos, fromYaw, clampedFromPitch, best, pullBox, maxReach, safeGcd, rayHitsTarget);
		}

		return best;
	}

	private static Vec3d findClosestRayPointOnBox(Vec3d eyePos, Vec3d look, float fromYaw, float fromPitch, Box box, double maxReach) {
		Vec3d closestToEye = clampToBox(eyePos, box);
		double tMin = Math.max(0.05, eyePos.distanceTo(closestToEye) - 0.15);
		double halfDiag = Math.hypot(box.getLengthX(), Math.hypot(box.getLengthY(), box.getLengthZ())) * 0.5;
		double tMax = Math.min(maxReach, eyePos.distanceTo(box.getCenter()) + halfDiag);
		if (tMax < tMin) tMax = tMin;

		double bestT = MathHelper.clamp(box.getCenter().subtract(eyePos).dotProduct(look), tMin, tMax);
		Vec3d bestPoint = null;
		double bestAngle = Double.MAX_VALUE;

		for (int i = 0; i <= RAY_SAMPLES; i++) {
			double t = i == RAY_SAMPLES ? bestT : tMin + (tMax - tMin) * ((double) i / RAY_SAMPLES);
			Vec3d p = clampToBox(eyePos.add(look.multiply(t)), box);
			if (eyePos.distanceTo(p) > maxReach) continue;
			double angle = angularDistanceToPoint(eyePos, fromYaw, fromPitch, p);
			if (angle < bestAngle) {
				bestAngle = angle;
				bestPoint = p;
				bestT = t;
			}
		}

		if (bestPoint == null) return null;

		double span = (tMax - tMin) / RAY_SAMPLES;
		double lo = Math.max(tMin, bestT - span);
		double hi = Math.min(tMax, bestT + span);
		for (int iter = 0; iter < REFINEMENT_ITERS && hi - lo > 1.0E-4; iter++) {
			double m1 = lo + (hi - lo) / 3.0;
			double m2 = hi - (hi - lo) / 3.0;
			Vec3d p1 = clampToBox(eyePos.add(look.multiply(m1)), box);
			Vec3d p2 = clampToBox(eyePos.add(look.multiply(m2)), box);
			double a1 = eyePos.distanceTo(p1) <= maxReach ? angularDistanceToPoint(eyePos, fromYaw, fromPitch, p1) : Double.MAX_VALUE;
			double a2 = eyePos.distanceTo(p2) <= maxReach ? angularDistanceToPoint(eyePos, fromYaw, fromPitch, p2) : Double.MAX_VALUE;
			if (a1 < bestAngle) {
				bestAngle = a1;
				bestPoint = p1;
			}
			if (a2 < bestAngle) {
				bestAngle = a2;
				bestPoint = p2;
			}
			if (a1 <= a2) {
				hi = m2;
			} else {
				lo = m1;
			}
		}

		return bestPoint;
	}

	private static AimResult evaluatePointNeighborhood(
			Vec3d eyePos,
			float fromYaw,
			float fromPitch,
			Box checkBox,
			double maxReach,
			float gcd,
			Vec3d point,
			BiPredicate<Float, Float> rayHitsTarget
	) {
		if (point == null || eyePos.distanceTo(point) > maxReach) return null;

		Rotation rot = RotationUtils.getDirection(eyePos, point);
		float diffY = MathHelper.wrapDegrees((float) rot.yaw() - fromYaw);
		float diffP = (float) rot.pitch() - fromPitch;

		int baseNY = Math.round(diffY / gcd);
		int baseNP = Math.round(diffP / gcd);

		AimResult best = null;
		for (int dy = -1; dy <= 1; dy++) {
			for (int dp = -1; dp <= 1; dp++) {
				int ny = baseNY + dy;
				int np = baseNP + dp;
				float candYaw = fromYaw + (float) ny * gcd;
				float candPitch = fromPitch + (float) np * gcd;
				if (candPitch < -90.0f || candPitch > 90.0f) continue;

				double dist = angularDistance(fromYaw, fromPitch, candYaw, candPitch);
				if (best != null && dist >= best.cursorDistance()) continue;
				if (!rayHitsBox(eyePos, candYaw, candPitch, checkBox, maxReach)) continue;
				if (!rayHitsTarget.test(candYaw, candPitch)) continue;

				best = new AimResult(candYaw, candPitch, dist);
			}
		}
		return best;
	}

	private static AimResult scanBoxGrid(
			Vec3d eyePos,
			float fromYaw,
			float fromPitch,
			Box box,
			double maxReach,
			float gcd,
			BiPredicate<Float, Float> rayHitsTarget,
			AimResult currentBest
	) {
		AimResult best = currentBest;
		double[] fracXZ = {0.05, 0.5, 0.95};
		double[] fracY = {0.05, 0.275, 0.5, 0.725, 0.95};

		for (double fx : fracXZ) {
			double x = MathHelper.lerp(fx, box.minX, box.maxX);
			for (double fy : fracY) {
				double y = MathHelper.lerp(fy, box.minY, box.maxY);
				for (double fz : fracXZ) {
					double z = MathHelper.lerp(fz, box.minZ, box.maxZ);
					Vec3d p = new Vec3d(x, y, z);
					if (eyePos.distanceTo(p) > maxReach) continue;

					Rotation rot = RotationUtils.getDirection(eyePos, p);
					double approxDist = angularDistance(fromYaw, fromPitch, (float) rot.yaw(), (float) rot.pitch());
					if (best != null && approxDist > best.cursorDistance() + gcd * 2.0) continue;

					AimResult cand = evaluatePointNeighborhood(eyePos, fromYaw, fromPitch, box, maxReach, gcd, p, rayHitsTarget);
					if (isBetter(cand, best)) best = cand;
				}
			}
		}
		return best;
	}

	private static AimResult pullBackTowardCursor(
			Vec3d eyePos,
			float fromYaw,
			float fromPitch,
			AimResult current,
			Box pullBox,
			double maxReach,
			float gcd,
			BiPredicate<Float, Float> rayHitsTarget
	) {
		int ny = Math.round(MathHelper.wrapDegrees(current.yaw() - fromYaw) / gcd);
		int np = Math.round((current.pitch() - fromPitch) / gcd);
		AimResult best = current;

		for (int i = 0; i < MAX_PULLBACK_STEPS && (ny != 0 || np != 0); i++) {
			int stepY = Integer.compare(0, ny);
			int stepP = Integer.compare(0, np);

			int[][] tries = {
					{ny + stepY, np + stepP},
					{ny + stepY, np},
					{ny, np + stepP}
			};

			AimResult improved = null;
			int nextNY = ny;
			int nextNP = np;

			for (int[] t : tries) {
				if (t[0] == ny && t[1] == np) continue;
				float candYaw = fromYaw + (float) t[0] * gcd;
				float candPitch = fromPitch + (float) t[1] * gcd;
				if (candPitch < -90.0f || candPitch > 90.0f) continue;

				double dist = angularDistance(fromYaw, fromPitch, candYaw, candPitch);
				if (dist >= best.cursorDistance() - 1.0E-5) continue;
				if (improved != null && dist >= improved.cursorDistance()) continue;
				if (!rayHitsBox(eyePos, candYaw, candPitch, pullBox, maxReach)) continue;
				if (!rayHitsTarget.test(candYaw, candPitch)) continue;

				improved = new AimResult(candYaw, candPitch, dist);
				nextNY = t[0];
				nextNP = t[1];
			}

			if (improved == null) break;
			best = improved;
			ny = nextNY;
			np = nextNP;
		}

		return best;
	}

	private static boolean rayHitsBox(Vec3d eyePos, float yaw, float pitch, Box box, double maxReach) {
		Vec3d look = RotationUtils.getPlayerLookVec(yaw, pitch);
		Vec3d end = eyePos.add(look.multiply(maxReach));
		return box.raycast(eyePos, end).isPresent();
	}

	private static boolean isBetter(AimResult candidate, AimResult current) {
		return candidate != null && (current == null || candidate.cursorDistance() < current.cursorDistance());
	}

	private static Box insetBox(Box box, double margin) {
		double dx = Math.min(margin, box.getLengthX() * 0.35);
		double dy = Math.min(margin, box.getLengthY() * 0.35);
		double dz = Math.min(margin, box.getLengthZ() * 0.35);
		return new Box(box.minX + dx, box.minY + dy, box.minZ + dz, box.maxX - dx, box.maxY - dy, box.maxZ - dz);
	}

	private static Vec3d clampToBox(Vec3d pos, Box box) {
		return new Vec3d(
				MathHelper.clamp(pos.x, box.minX, box.maxX),
				MathHelper.clamp(pos.y, box.minY, box.maxY),
				MathHelper.clamp(pos.z, box.minZ, box.maxZ)
		);
	}

	private static double angularDistanceToPoint(Vec3d eyePos, float fromYaw, float fromPitch, Vec3d point) {
		Rotation rot = RotationUtils.getDirection(eyePos, point);
		return angularDistance(fromYaw, fromPitch, (float) rot.yaw(), (float) rot.pitch());
	}

	public static double angularDistance(float fromYaw, float fromPitch, float toYaw, float toPitch) {
		double dy = MathHelper.wrapDegrees(toYaw - fromYaw);
		double dp = toPitch - fromPitch;
		return Math.hypot(dy, dp);
	}

	private record TargetCandidate(LivingEntity entity, AimResult currentAim, AimResult predictedAim, double fovDistance) {
	}
}
