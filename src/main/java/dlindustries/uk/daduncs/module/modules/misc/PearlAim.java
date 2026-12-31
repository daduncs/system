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

import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.function.BiPredicate;
import java.util.function.Predicate;

record PearlAim(float yaw, float pitch, int ticks, double score) {
	static final int MAX_TICKS = 80;
	private static final double SPEED = 1.5;
	private static final double GRAVITY = 0.03;
	private static final double AIR_DRAG = 0.99F;
	private static final double WATER_DRAG = 0.8F;
	private static final double[] IMPACT_PHASES = {0.5, 0.2, 0.8};

	record Target(Vec3d landing, Box bounds) {}

	static PearlAim solve(Vec3d origin, Vec3d movement, Target[] path, float yaw, float pitch, float step,
			Predicate<Vec3d> water, BiPredicate<Vec3d, Vec3d> collision) {
		PearlAim best = null;

		double travel = 0, drag = 1, drop = 0, fallingSpeed = 0;
		for (int tick = 1; tick <= MAX_TICKS; tick++) {
			double previousTravel = travel;
			double previousDrop = drop;
			drag *= AIR_DRAG;
			travel += drag;
			fallingSpeed = (fallingSpeed + GRAVITY) * AIR_DRAG;
			drop += fallingSpeed;

			Vec3d goal = path[tick].landing;
			if (goal == null) continue;

			double dx = goal.x - origin.x - movement.x * previousTravel;
			double dz = goal.z - origin.z - movement.z * previousTravel;
			double range = Math.hypot(dx, dz);
			float angle = (float) Math.toDegrees(Math.atan2(-dx, dz));
			Vec3d center = path[tick].bounds.getCenter();
			boolean behind = Math.hypot(goal.x - origin.x, goal.z - origin.z)
					>= Math.hypot(center.x - origin.x, center.z - origin.z);

			for (double phase : IMPACT_PHASES) {
				double impactTravel = previousTravel + phase * drag;
				double impactDrop = previousDrop + phase * fallingSpeed;
				double vy = (goal.y - origin.y + impactDrop) / impactTravel - movement.y;
				if (Math.abs(vy) > SPEED) continue;
				double reach = Math.sqrt(SPEED * SPEED - vy * vy) * previousTravel;
				if (Math.abs(reach - range) > 3.0) continue;

				double anglePitch = -Math.toDegrees(Math.asin(vy / SPEED));
				float shotPitch = pitch + (float) Math.round((anglePitch - pitch) / step) * step;
				if (shotPitch < -55 || shotPitch > 90) continue;

				int sides = behind ? 1 : 0;
				for (int side = -sides; side <= sides; side++) {
					float candidate = angle + (float) Math.toDegrees(Math.atan2(0.9 * side, range));
					float shotYaw = yaw + Math.round(MathHelper.wrapDegrees(candidate - yaw) / step) * step;
					PearlAim shot = trace(origin, movement, path, shotYaw, shotPitch, water, collision);
					if (shot != null && (best == null || shot.score < best.score)) best = shot;
				}
			}
		}
		return best;
	}

	private static PearlAim trace(Vec3d pos, Vec3d movement, Target[] path, float yaw, float pitch,
			Predicate<Vec3d> water, BiPredicate<Vec3d, Vec3d> collision) {
		Vec3d velocity = Vec3d.fromPolar(pitch, yaw).normalize().multiply(SPEED).add(movement);
		for (int tick = 1; tick <= MAX_TICKS; tick++) {

			velocity = velocity.add(0, -GRAVITY, 0).multiply(water.test(pos) ? WATER_DRAG : AIR_DRAG);
			Vec3d next = pos.add(velocity);
			Target target = path[tick];
			if (target.bounds.raycast(pos, next).isPresent() || collision.test(pos, next)) {
				Vec3d goal = target.landing;
				if (goal == null) return null;
				double miss = Math.hypot(pos.x - goal.x, pos.z - goal.z);
				double height = Math.abs(pos.y - goal.y);
				if (miss > 1.5 || height > 1.5) return null;

				double midpointError = Math.abs(pos.y + 0.5 * velocity.y - goal.y);
				return new PearlAim(yaw, pitch, tick, miss + 0.35 * midpointError + 0.01 * tick);
			}
			pos = next;
		}
		return null;
	}
}
