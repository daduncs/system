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

package dlindustries.uk.daduncs.utils;

import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.managers.LowPriorityCoordinator;
import dlindustries.uk.daduncs.module.modules.client.Friends;
import dlindustries.uk.daduncs.module.modules.render.Freecam;
import dlindustries.uk.daduncs.utils.rotation.Rotation;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.util.function.Function;

import static dlindustries.uk.daduncs.System.mc;

public record AimTarget(LivingEntity entity, Rotation rotation, double angle) {
	public static boolean canAssist() {
		if (mc.player == null || mc.world == null || mc.options == null
				|| mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused()
				|| !mc.player.isAlive() || mc.player.isDead() || mc.player.isSpectator()
				|| SilentRot.on() || LowPriorityCoordinator.isBlockingManualInput()) {
			return false;
		}
		Freecam freecam = System.INSTANCE != null && System.INSTANCE.getModuleManager() != null
				? System.INSTANCE.getModuleManager().getModule(Freecam.class) : null;
		return freecam == null || !freecam.isEnabled();
	}

	public static AimTarget at(LivingEntity entity, Vec3d point, int fov, boolean visibleOnly) {
		if (entity == mc.player || entity.isRemoved() || !entity.isAlive() || entity.isSpectator()
				|| entity.getEntityWorld() != mc.world) return null;
		Rotation rotation = RotationUtils.getDirection(mc.player.getEyePos(), point);
		double angle = RotationUtils.getAngleToRotation(rotation);
		if (fov < 360 && angle > fov / 2.0) return null;
		if (entity instanceof PlayerEntity player) {
			Friends friends = System.INSTANCE.getModuleManager().getModule(Friends.class);
			if (friends != null && friends.disableAimAssist.getValue()
					&& System.INSTANCE.getFriendManager().isFriend(player)) return null;
		}
		if (visibleOnly && !mc.player.canSee(entity)) return null;
		return new AimTarget(entity, rotation, angle);
	}

	public static AimTarget closestToCrosshair(boolean playersOnly, Function<LivingEntity, AimTarget> evaluate) {
		Iterable<? extends Entity> candidates = playersOnly ? mc.world.getPlayers() : mc.world.getEntities();
		AimTarget best = null;
		for (Entity entity : candidates) {
			if (entity == mc.player || !(entity instanceof LivingEntity living)) continue;
			AimTarget candidate = evaluate.apply(living);
			if (candidate != null && (best == null || candidate.angle < best.angle)) best = candidate;
		}
		return best;
	}
}
