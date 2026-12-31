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

package dlindustries.uk.daduncs.module.modules.spear;

import dlindustries.uk.daduncs.event.events.HudListener;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.AimTarget;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.RotationUtils;
import dlindustries.uk.daduncs.utils.WorldUtils;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttackRangeComponent;
import net.minecraft.entity.LivingEntity;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.math.MathHelper;

public final class SpearAimAssist extends Module implements HudListener {
	private final number strength = new number(EncryptedString.of("Strength"), 1, 100, 65, 1)
			.setDescription(EncryptedString.of("How quickly the camera turns toward the target"));
	private final bool customRange = new bool(EncryptedString.of("Custom Range"), false)
			.setDescription(EncryptedString.of("Choose when tracking starts. Leave off to use the spear's reach."));
	private final number activationRange = new number(EncryptedString.of("Activation Range"), 2, 15, 4.5, 0.1)
			.setDescription(EncryptedString.of("Maximum distance to the target's hitbox in blocks. Hit reach stays the same."))
			.setVisibility(customRange::getValue);
	private final number fov = new number(EncryptedString.of("FOV"), 5, 360, 120, 1)
			.setDescription(EncryptedString.of("Total angle in degrees around your crosshair"));
	private final bool playersOnly = new bool(EncryptedString.of("Players Only"), true)
			.setDescription(EncryptedString.of("Turn off to include other living targets"));
	private LivingEntity trackedTarget;
	private long lastFrameNs;
	private double yawRemainder, pitchRemainder;

	public SpearAimAssist() {
		super(EncryptedString.of("Spear Aim Assist"),
				EncryptedString.of("Guides a charged spear toward visible targets while airborne"),
				-1, Category.SPEAR);
		addSettings(strength, customRange, activationRange, fov, playersOnly);
	}

	@Override
	public void onEnable() {
		trackedTarget = null;
		eventManager.add(HudListener.class, this);
	}

	@Override
	public void onDisable() {
		eventManager.remove(HudListener.class, this);
		trackedTarget = null;
	}

	@Override
	public void onPlayerChanged() {
		trackedTarget = null;
	}

	public boolean handlesSpear() {
		if (!isEnabled()) return false;
		var main = mc.player.getMainHandStack();
		return main.isIn(ItemTags.SPEARS)
				|| mc.player.getActiveItem().isIn(ItemTags.SPEARS)
				|| (main.isEmpty() && mc.player.getOffHandStack().isIn(ItemTags.SPEARS));
	}

	private AttackRangeComponent chargedRange() {
		if (!mc.player.isUsingItem() || mc.player.isOnGround() || mc.player.hasVehicle()
				|| mc.player.isTouchingWater() || mc.player.isInLava() || mc.player.isClimbing()) return null;

		var stack = mc.player.getActiveItem();
		if (!stack.isIn(ItemTags.SPEARS)) return null;
		var weapon = stack.get(DataComponentTypes.KINETIC_WEAPON);
		int ticks = mc.player.getItemUseTime();
		if (weapon == null || ticks < weapon.delayTicks() || ticks > weapon.getUseTicks()) return null;
		return stack.get(DataComponentTypes.ATTACK_RANGE);
	}

	private boolean inActivationRange(AttackRangeComponent range, LivingEntity target) {
		if (!customRange.getValue()) {
			return range.isWithinRange(mc.player, target.getBoundingBox(), 0.0);
		}

		double distance = WorldUtils.getEyeToBoxDistance(mc.player, target);
		return distance >= range.getEffectiveMinRange(mc.player) - range.hitboxMargin()
				&& distance <= activationRange.getValue();
	}

	@Override
	public void onRenderHud(HudEvent event) {
		var range = AimTarget.canAssist() ? chargedRange() : null;
		AimTarget target = range == null ? null : AimTarget.closestToCrosshair(playersOnly.getValue(), entity -> {
			if (!inActivationRange(range, entity)) return null;
			var chest = entity.getEntityPos().add(0, entity.getHeight() * 0.65, 0);
			return AimTarget.at(entity, chest, fov.getValueInt(), true);
		});
		if (target == null) {
			trackedTarget = null;
			return;
		}

		long now = java.lang.System.nanoTime();
		double dt = Math.min(0.05, (now - lastFrameNs) / 1.0e9);
		if (target.entity() != trackedTarget) {
			trackedTarget = target.entity();
			yawRemainder = pitchRemainder = 0;
			dt = 1.0 / 60;
		}
		lastFrameNs = now;
		double fraction = 1.0 - Math.exp(-0.30 * strength.getValue() * dt);
		double yaw = MathHelper.wrapDegrees(target.rotation().yaw() - mc.player.getYaw());
		double pitch = target.rotation().pitch() - mc.player.getPitch();
		double scale = RotationUtils.mouseScale();
		double gcd = scale * 0.15F;

		double yawStep = Math.abs(yaw) < gcd / 2 ? 0 : yaw * fraction + yawRemainder;
		double pitchStep = Math.abs(pitch) < gcd / 2 ? 0 : pitch * fraction + pitchRemainder;
		double turnYaw = RotationUtils.mouseInput(yawStep, scale);
		double turnPitch = RotationUtils.mouseInput(pitchStep, scale);

		yawRemainder = yawStep - (float) (turnYaw * 0.15F);
		pitchRemainder = pitchStep - (float) (turnPitch * 0.15F);
		if (turnYaw != 0 || turnPitch != 0) {
			mc.player.changeLookDirection(turnYaw, turnPitch);
		}
	}
}
