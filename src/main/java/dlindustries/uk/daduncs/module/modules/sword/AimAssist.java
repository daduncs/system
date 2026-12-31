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
import dlindustries.uk.daduncs.event.events.HudListener;
import dlindustries.uk.daduncs.event.events.MouseMoveListener;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.modules.crystal.HitManager;
import dlindustries.uk.daduncs.module.modules.spear.SpearAimAssist;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.range;
import dlindustries.uk.daduncs.module.setting.mode;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.*;
import dlindustries.uk.daduncs.utils.rotation.Rotation;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

public final class AimAssist extends Module implements HudListener, MouseMoveListener {

	public enum WeaponMode {
		MACE_ONLY("Mace Only"),
		WEAPONS_ONLY("Weapons Only"),
		MACE_AND_WEAPONS("Mace and Weapons"),
		ONLY_AXE("Only Axe"),
		MACE_AND_AXE("Mace and Axe"),
		ALL("All Items");

		private final String name;

		WeaponMode(String name) {
			this.name = name;
		}

		@Override
		public String toString() {
			return name;
		}
	}

	public enum PosMode {
		Normal, Lerped
	}

	public enum AimMode {
		Head, Chest, Legs
	}

	public enum LerpMode {
		Normal, Smoothstep, EaseOut
	}

	public enum EntityMode {
		PLAYERS_ONLY("Players Only"),
		ALL_ENTITIES("All Entities");

		private final String name;

		EntityMode(String name) {
			this.name = name;
		}

		@Override
		public String toString() {
			return name;
		}
	}

	private final number strength = new number(EncryptedString.of("Strength"), 5, 150, 100, 5)
			.setDescription(EncryptedString.of("Scales both aim speeds. 100 keeps your configured speeds."));
	private final bool advanced = new bool(EncryptedString.of("Advanced"), false)
			.setDescription(EncryptedString.of("Show target and movement options. Hidden settings still apply."));

	private final bool stickyAim = new bool(EncryptedString.of("Sticky Aim"), true)
			.setDescription(EncryptedString.of("Prefer the last target you hit while it stays in view and in range"));

	private final mode<WeaponMode> weaponMode = new mode<>(
			EncryptedString.of("Filter"),
			WeaponMode.WEAPONS_ONLY,
			WeaponMode.class
	).setDescription(EncryptedString.of("Weapons Only includes swords, axes and maces. For spears, enable Spear Aim Assist."));

	private final bool onLeftClick = new bool(EncryptedString.of("On Left Click"), false)
			.setDescription(EncryptedString.of("Require the Attack key, including custom bindings"));

	private final bool onRightClick = new bool(EncryptedString.of("On Right Click"), false)
			.setDescription(EncryptedString.of("Require the Use key, including custom bindings"));

	private final mode<EntityMode> entities = new mode<>(
			EncryptedString.of("Entities"),
			EntityMode.PLAYERS_ONLY,
			EntityMode.class
	).setDescription(EncryptedString.of("Which entities to target with aim assist"));

	private final mode<AimMode> aimAt = new mode<>(EncryptedString.of("Aim At"), AimMode.Chest, AimMode.class);

	private final bool stopAtTargetVertical = new bool(EncryptedString.of("Stop at Target Vert"), false)
			.setDescription(EncryptedString.of("Stop adjusting pitch while the crosshair is on the target"));

	private final bool stopAtTargetHorizontal = new bool(EncryptedString.of("Stop at Target Horiz"), false)
			.setDescription(EncryptedString.of("Stop adjusting yaw while the crosshair is on the target"));

	private final number radius = new number(EncryptedString.of("Radius"), 0.1, 15, 4.0, 0.1)
			.setDescription(EncryptedString.of("Maximum distance to a target in blocks"));

	private final bool seeOnly = new bool(EncryptedString.of("Visible Only"), true);
	private final bool ignoreNoHP = new bool(EncryptedString.of("Ignore 0 HP"), true)
			.setDescription(EncryptedString.of("Stops assisting if target entity has 0 HP (is dead)"));
	private final bool maxReachMode = new bool(EncryptedString.of("Max Reach Mode"), true)
			.setDescription(EncryptedString.of("Aims at the nearest point of the hitbox to maximize reach"));
	private final bool lockMode = new bool(EncryptedString.of("Lock Mode"), false)
			.setDescription(EncryptedString.of("Only aim at a target you select with the Attack key"));

	private final number fov = new number(EncryptedString.of("FOV"), 5, 360, 90, 1)
			.setDescription(EncryptedString.of("Total angle in degrees around your crosshair"));

	private final range pitchSpeed = new range(EncryptedString.of("Vertical Speed"), 0, 10, 0.1, 6.0, 10.0);
	private final range yawSpeed = new range(EncryptedString.of("Horizontal Speed"), 0, 10, 0.1, 7.5, 10.0);

	private final bool aimResistance = new bool(EncryptedString.of("Aim Resistance"), true)
			.setDescription(EncryptedString.of("Resists moving off target when manually aiming to keep crosshair centered"));

	private final number resistanceStrength = new number(EncryptedString.of("Resistance"), 0.1, 0.9, 0.45, 0.05)
			.setDescription(EncryptedString.of("How strongly aim resists moving off target"));

	private final bool softFriction = new bool(EncryptedString.of("Soft Slowdown"), true)
			.setDescription(EncryptedString.of("Ease off as the crosshair reaches the target"));

	private final number speedChange = new number(EncryptedString.of("Speed Delay"), 0, 1000, 0, 1)
			.setDescription(EncryptedString.of("Time in milliseconds to wait after resetting random speed"));

	private final number randomization = new number(EncryptedString.of("Chance"), 0, 100, 100, 1);

	private final bool yawAssist = new bool(EncryptedString.of("Horizontal"), true);
	private final bool pitchAssist = new bool(EncryptedString.of("Vertical"), true);

	private final number waitFor = new number(EncryptedString.of("Wait on Move"), 0, 1000, 0, 1)
			.setDescription(EncryptedString.of("Pause assistance for this many milliseconds after mouse movement"));

	private final mode<LerpMode> lerp = new mode<>(EncryptedString.of("Lerp"), LerpMode.Smoothstep, LerpMode.class)
			.setDescription(EncryptedString.of("How the camera eases toward a target"));

	private final mode<PosMode> posMode = new mode<>(EncryptedString.of("Pos mode"), PosMode.Lerped, PosMode.class)
			.setDescription(EncryptedString.of("Precision of the target position"));

	private final TimerUtils timer = new TimerUtils();
	private final TimerUtils resetSpeed = new TimerUtils();
	private final double[] gcdRemainder = new double[2];
	private boolean move = true;
	private float pitch, yaw;
	private boolean lastAttackState;
	private LivingEntity currentTarget = null;
	private float lastTrackedYaw, lastTrackedPitch;
	private float currentAimVelocityYaw = 0.0f;
	private float currentAimVelocityPitch = 0.0f;
	private LivingEntity trackedTarget;
	private long lastFrameNs = 0L;

	public AimAssist() {
		super(EncryptedString.of("Aim Assist"),
				EncryptedString.of("Guide your aim toward a target near your crosshair"),
				-1,
				Category.SWORD);

		addSettings(weaponMode, strength, radius, fov, onLeftClick, onRightClick, advanced);
		addSettings(entities.setVisibility(advanced::getValue),
				lockMode.setVisibility(() -> advanced.getValue() || lockMode.getValue()),
				stickyAim.setVisibility(() -> advanced.getValue() && !lockMode.getValue()),
				seeOnly.setVisibility(advanced::getValue), ignoreNoHP.setVisibility(advanced::getValue),
				maxReachMode.setVisibility(advanced::getValue),
				aimAt.setVisibility(() -> advanced.getValue() && !maxReachMode.getValue()),
				yawAssist.setVisibility(advanced::getValue),
				yawSpeed.setVisibility(() -> advanced.getValue() && yawAssist.getValue()),
				stopAtTargetHorizontal.setVisibility(() -> advanced.getValue() && yawAssist.getValue()),
				pitchAssist.setVisibility(advanced::getValue),
				pitchSpeed.setVisibility(() -> advanced.getValue() && pitchAssist.getValue()),
				stopAtTargetVertical.setVisibility(() -> advanced.getValue() && pitchAssist.getValue()),
				aimResistance.setVisibility(advanced::getValue),
				resistanceStrength.setVisibility(() -> advanced.getValue() && aimResistance.getValue()),
				softFriction.setVisibility(advanced::getValue), speedChange.setVisibility(advanced::getValue),
				randomization.setVisibility(advanced::getValue), waitFor.setVisibility(advanced::getValue),
				lerp.setVisibility(advanced::getValue), posMode.setVisibility(advanced::getValue));
	}

	@Override
	public void onEnable() {
		onPlayerChanged();
		pitch = pitchSpeed.getRandomValueFloat();
		yaw = yawSpeed.getRandomValueFloat();
		eventManager.add(HudListener.class, this);
		eventManager.add(MouseMoveListener.class, this);
		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(HudListener.class, this);
		eventManager.remove(MouseMoveListener.class, this);
		currentTarget = null;
		resetTracking();
		super.onDisable();
	}

	private void resetTracking() {
		trackedTarget = null;
		lastFrameNs = 0L;
		currentAimVelocityYaw = currentAimVelocityPitch = 0;
		gcdRemainder[0] = gcdRemainder[1] = 0;
	}

	@Override
	public void onPlayerChanged() {
		resetTracking();
		currentTarget = null;
		move = true;
		lastAttackState = false;
		timer.reset();
		resetSpeed.reset();
	}

	@Override
	public void onRenderHud(HudEvent event) {
		if (!AimTarget.canAssist()) {
			resetTracking();
			return;
		}
		SpearAimAssist spear = System.INSTANCE.getModuleManager().getModule(SpearAimAssist.class);
		if (spear != null && spear.handlesSpear()) {
			resetTracking();
			return;
		}

		boolean attackPressed = mc.options.attackKey.isPressed();
		if (lockMode.getValue() && attackPressed && !this.lastAttackState) {
			if (mc.crosshairTarget instanceof EntityHitResult hitResult && hitResult.getEntity() instanceof LivingEntity clickedTarget) {
				if (clickedTarget != mc.player && !clickedTarget.isSpectator()) {
					if (entities.isMode(EntityMode.ALL_ENTITIES) || clickedTarget instanceof PlayerEntity) {
						currentTarget = clickedTarget;
					}
				}
			}
		}
		this.lastAttackState = attackPressed;

		if (waitFor.getValueFloat() <= 0) {
			move = true;
		} else if (!move && timer.delay(waitFor.getValueFloat())) {
			move = true;
			timer.reset();
		}

		HitManager hitManager = HitManager.getInstance();
		boolean isSlamActive = hitManager != null && hitManager.isEnabled() && hitManager.isSlamActive();
		if (!move || (!isSlamActive && !activationMatches(attackPressed))) {
			resetTracking();
			return;
		}

		AimTarget aim = isSlamActive && hitManager.getSlamTarget() instanceof LivingEntity slam
				? directionFor(slam) : findTarget();
		if (aim == null) {
			resetTracking();
			return;
		}
		LivingEntity target = aim.entity();
		if (trackedTarget != target) {
			resetTracking();
			trackedTarget = target;
			lastTrackedYaw = mc.player.getYaw();
			lastTrackedPitch = mc.player.getPitch();
		}

		if (resetSpeed.delay(speedChange.getValueFloat())) {
			pitch = pitchSpeed.getRandomValueFloat();
			yaw = yawSpeed.getRandomValueFloat();
			resetSpeed.reset();
		}

		Rotation rotation = aim.rotation();
		double angleToRotation = aim.angle();
		long now = java.lang.System.nanoTime();
		double dt = lastFrameNs == 0L ? (1.0 / 60.0) : Math.min(0.05, Math.max(1e-4, (now - lastFrameNs) / 1.0e9));
		lastFrameNs = now;
		double frameScale = dt * 60.0;

		float userDeltaYaw = MathHelper.wrapDegrees(mc.player.getYaw() - lastTrackedYaw);
		float userDeltaPitch = mc.player.getPitch() - lastTrackedPitch;

		if (Math.hypot(userDeltaYaw, userDeltaPitch) > 90.0) {
			userDeltaYaw = 0.0f;
			userDeltaPitch = 0.0f;
		}

		float userSpeed = (float) Math.hypot(userDeltaYaw, userDeltaPitch);
		boolean isUserMovingMouse = userSpeed > 0.0005f;

		float toTargetYaw = MathHelper.wrapDegrees((float) (rotation.yaw() - mc.player.getYaw()));
		float toTargetPitch = (float) (rotation.pitch() - mc.player.getPitch());
		float angularDistance = (float) Math.hypot(toTargetYaw, toTargetPitch);

		float dot = 0.0f;
		if (isUserMovingMouse && angularDistance > 0.001f) {
			dot = (userDeltaYaw * toTargetYaw + userDeltaPitch * toTargetPitch) / (userSpeed * angularDistance);
		}

		float currentRadius = radius.getValueFloat();
		boolean lookingAtTarget = WorldUtils.getHitResult(currentRadius) instanceof EntityHitResult hitResult && hitResult.getEntity() == target;
		boolean nearTarget = lookingAtTarget || angularDistance < 7.0f;

		float multiplier = strength.getValueFloat() / 100.0f;
		float yawStrength = Math.min(1.0f, yaw * multiplier / 15.0f);
		float pitchStrength = Math.min(1.0f, pitch * multiplier / 15.0f);

		if (softFriction.getValue() && !mc.player.isGliding() && !isSlamActive) {
			float friction = (float) MathHelper.clamp(angleToRotation / 3.0, 0.4, 1.0);
			yawStrength *= friction;
			pitchStrength *= friction;
		}

		if (randomization.getValueInt() < 100) {
			float variance = (100 - randomization.getValueInt()) / 100.0f * 0.3f;
			float randScale = 1.0f - (float) (Math.random() * variance);
			yawStrength *= randScale;
			pitchStrength *= randScale;
		}

		float targetYaw = mc.player.getYaw();
		float targetPitch = mc.player.getPitch();
		boolean resisting = aimResistance.getValue() && nearTarget && isUserMovingMouse && dot < -0.05f;

		if (resisting) {
			float resist = Math.min(0.9f, resistanceStrength.getValueFloat() * multiplier);
			float closeness = lookingAtTarget ? 1.0f : (1.0f - (angularDistance / 7.0f));
			float effectiveResistance = resist * MathHelper.clamp(closeness, 0.35f, 1.0f);
			float frictionMultiplier = 1.0f - effectiveResistance;

			float resistedDeltaYaw = userDeltaYaw * frictionMultiplier;
			float resistedDeltaPitch = userDeltaPitch * frictionMultiplier;

			targetYaw = lastTrackedYaw + resistedDeltaYaw;
			targetPitch = lastTrackedPitch + resistedDeltaPitch;
		} else {
			float motorNoise = (float) (0.96 + Math.random() * 0.08);
			float effectiveYawStrength = yawStrength * motorNoise;
			float effectivePitchStrength = pitchStrength * motorNoise;

			if (isUserMovingMouse && dot > 0.1f) {
				float assistBonus = Math.min(1.4f, 1.0f + (dot * 0.35f));
				effectiveYawStrength = Math.min(1.0f, effectiveYawStrength * assistBonus);
				effectivePitchStrength = Math.min(1.0f, effectivePitchStrength * assistBonus);
			} else if (!isUserMovingMouse) {
				effectiveYawStrength *= 0.35f;
				effectivePitchStrength *= 0.35f;
			}

			if (lerp.isMode(LerpMode.Smoothstep)) {
				targetYaw = (float) smoothStepLerp(effectiveYawStrength, mc.player.getYaw(), (float) rotation.yaw());
				targetPitch = (float) smoothStepLerp(effectivePitchStrength, mc.player.getPitch(), (float) rotation.pitch());
			} else if (lerp.isMode(LerpMode.Normal)) {
				targetYaw = lerp(effectiveYawStrength, mc.player.getYaw(), (float) rotation.yaw());
				targetPitch = lerp(effectivePitchStrength, mc.player.getPitch(), (float) rotation.pitch());
			} else if (lerp.isMode(LerpMode.EaseOut)) {
				targetYaw = (float) easeOutBackDegrees(mc.player.getYaw(), rotation.yaw(), effectiveYawStrength);
				targetPitch = (float) easeOutBackDegrees(mc.player.getPitch(), rotation.pitch(), effectivePitchStrength);
			}
		}

		float desiredStepY = MathHelper.clamp(MathHelper.wrapDegrees(targetYaw - mc.player.getYaw()), -18.0f, 18.0f);
		float desiredStepP = MathHelper.clamp(targetPitch - mc.player.getPitch(), -14.0f, 14.0f);

		float maxAccelY = (float) (4.5 * frameScale);
		float maxAccelP = (float) (3.5 * frameScale);
		float accelY = MathHelper.clamp(desiredStepY - currentAimVelocityYaw, -maxAccelY, maxAccelY);
		float accelP = MathHelper.clamp(desiredStepP - currentAimVelocityPitch, -maxAccelP, maxAccelP);
		currentAimVelocityYaw += accelY;
		currentAimVelocityPitch += accelP;

		double rawDeltaYaw = MathHelper.clamp(currentAimVelocityYaw * frameScale, -30.0, 30.0);
		double rawDeltaPitch = MathHelper.clamp(currentAimVelocityPitch * frameScale, -24.0, 24.0);
		if (!resisting && frameScale > 1.0) {
			if (Math.signum(rawDeltaYaw) == Math.signum(toTargetYaw) && Math.abs(rawDeltaYaw) > Math.abs(toTargetYaw) * 1.15) {
				rawDeltaYaw = toTargetYaw;
			}
			if (Math.signum(rawDeltaPitch) == Math.signum(toTargetPitch) && Math.abs(rawDeltaPitch) > Math.abs(toTargetPitch) * 1.15) {
				rawDeltaPitch = toTargetPitch;
			}
		}

		double sens = RotationUtils.getSensitivity();
		double f = sens * 0.6F + 0.2F;
		double scale = f * f * f * 8.0;
		double gcd = scale * 0.15F;

		if (gcd > 1.0e-5) {
			double diffYaw = rawDeltaYaw + gcdRemainder[0];
			double diffPitch = rawDeltaPitch + gcdRemainder[1];

			long stepsYaw = Math.round(diffYaw / gcd);
			long stepsPitch = Math.round(diffPitch / gcd);

			boolean applyingYaw = yawAssist.getValue() && (!stopAtTargetHorizontal.getValue() || !lookingAtTarget);
			boolean applyingPitch = pitchAssist.getValue() && (!stopAtTargetVertical.getValue() || !lookingAtTarget);

			if (!applyingYaw) {
				stepsYaw = 0L;
				gcdRemainder[0] = 0.0;
			} else {
				gcdRemainder[0] = diffYaw - (double) stepsYaw * gcd;
			}

			if (!applyingPitch) {
				stepsPitch = 0L;
				gcdRemainder[1] = 0.0;
			} else {
				float curPitch = mc.player.getPitch();
				float appliedPitchDelta = (float) ((double) stepsPitch * scale) * 0.15F;
				float clampedPitch = MathHelper.clamp(curPitch + appliedPitchDelta, -90.0F, 90.0F);
				gcdRemainder[1] = diffPitch - (double) (clampedPitch - curPitch);
			}

			if (stepsYaw != 0L || stepsPitch != 0L) {
				mc.player.changeLookDirection((double) stepsYaw * scale, (double) stepsPitch * scale);
			}
		}

		lastTrackedYaw = mc.player.getYaw();
		lastTrackedPitch = mc.player.getPitch();
	}

	public float lerp(float delta, float start, float end) {
		return start + (MathHelper.wrapDegrees(end - start) * delta);
	}

	public static double easeOutBackDegrees(double start, double end, float speed) {
		double c1 = 1.70158;
		double c3 = 2.70158;
		double x = 1 - Math.pow(1 - (double) speed, 3);

		return start + MathHelper.wrapDegrees(end - start) * (1 + c3 * Math.pow(x - 1, 3) + c1 * Math.pow(x - 1, 2));
	}

	public double smoothStepLerp(double delta, double start, double end) {
		delta = Math.max(0, Math.min(1, delta));
		double t = delta * delta * (3 - 2 * delta);
		return start + MathHelper.wrapDegrees(end - start) * t;
	}

	@Override
	public void onMouseMove(MouseMoveEvent event) {
		if (mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused()) {
			return;
		}
		if (waitFor.getValueFloat() > 0) {
			move = false;
			timer.reset();
		}
	}

	private boolean activationMatches(boolean attackPressed) {
		if (onLeftClick.getValue() && !attackPressed) return false;
		if (onRightClick.getValue() && !mc.options.useKey.isPressed()) return false;

		ItemStack stack = mc.player.getMainHandStack();
		return switch (weaponMode.getMode()) {
			case MACE_ONLY -> stack.isOf(Items.MACE);
			case WEAPONS_ONLY, MACE_AND_WEAPONS -> WorldUtils.isWeapon(stack);
			case ONLY_AXE -> WorldUtils.isAxe(stack);
			case MACE_AND_AXE -> stack.isOf(Items.MACE) || WorldUtils.isAxe(stack);
			case ALL -> true;
		};
	}

	private AimTarget findTarget() {
		if (lockMode.getValue()) {
			if (currentTarget != null && (currentTarget.isRemoved() || !currentTarget.isAlive()
					|| currentTarget.isSpectator())) currentTarget = null;
			return currentTarget == null ? null : candidate(currentTarget);
		}
		currentTarget = null;
		if (stickyAim.getValue() && mc.player.getAttacking() instanceof LivingEntity last) {
			AimTarget preferred = candidate(last);
			if (preferred != null) return preferred;
		}
		return AimTarget.closestToCrosshair(entities.isMode(EntityMode.PLAYERS_ONLY), this::candidate);
	}

	private AimTarget candidate(LivingEntity target) {
		if (entities.isMode(EntityMode.PLAYERS_ONLY) && !(target instanceof PlayerEntity)) return null;
		if (mc.player.distanceTo(target) > radius.getValueFloat()) return null;
		return directionFor(target);
	}

	private AimTarget directionFor(LivingEntity target) {
		if (ignoreNoHP.getValue() && target.getHealth() <= 0) return null;
		Vec3d eyePos = mc.player.getEyePos();
		Vec3d targetBase = posMode.isMode(PosMode.Normal) ? target.getEntityPos() : target.getLerpedPos(RenderUtils.tickProgress());

		Vec3d targetPos;
		if (maxReachMode.getValue()) {
			double halfWidth = target.getWidth() / 2.0;
			double maxOffset = Math.max(0.0, halfWidth - 0.05);
			double clampedX = MathHelper.clamp(eyePos.x, targetBase.x - maxOffset, targetBase.x + maxOffset);
			double minY = targetBase.y + 0.05;
			double maxY = targetBase.y + Math.max(0.05, target.getHeight() - 0.05);
			double clampedY = MathHelper.clamp(eyePos.y, minY, maxY);
			double clampedZ = MathHelper.clamp(eyePos.z, targetBase.z - maxOffset, targetBase.z + maxOffset);
			targetPos = new Vec3d(clampedX, clampedY, clampedZ);
		} else {
			if (aimAt.isMode(AimMode.Head)) {
				targetPos = targetBase.add(0, target.getEyeHeight(target.getPose()), 0);
			} else if (aimAt.isMode(AimMode.Chest)) {
				targetPos = targetBase.add(0, target.getHeight() * 0.65, 0);
			} else {
				targetPos = targetBase.add(0, target.getHeight() * 0.25, 0);
			}
		}
		return AimTarget.at(target, targetPos, fov.getValueInt(), seeOnly.getValue());
	}
}
