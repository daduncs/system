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

import dlindustries.uk.daduncs.utils.RotationUtils;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Arrays;
import java.util.function.Predicate;

record GrapplerAim(float yaw, float pitch, boolean canFire) {
	private static final int MAX_TICKS = 100;
	private static final float TURN_LIMIT = 60.0F;
	private static final double GRAVITY = 0.03;
	private static final double SPREAD = 0.0172275;

	record Pearl(Vec3d pos, Vec3d velocity, int age) {}
	record Charge(Vec3d origin, Vec3d movement, double speed, Box bounds) {}

	@FunctionalInterface
	interface Trace {

		Vec3d hit(Vec3d from, Vec3d to, int age, boolean wind);
	}

	static float margin(int age) {
		return Math.clamp((age - 2) / 20.0F, 0.0F, 0.3F);
	}

	static Vec3d launch(float yaw, float pitch, double speed, Vec3d movement) {
		float y = yaw * 0.017453292F;
		float p = pitch * 0.017453292F;
		float horizontal = MathHelper.cos(p);
		return new Vec3d(-MathHelper.sin(y) * horizontal, -MathHelper.sin(p), MathHelper.cos(y) * horizontal)
				.normalize().multiply(speed).add(movement);
	}

	static int observedAge(Pearl pearl, Vec3d origin, int elapsed, Predicate<Vec3d> water) {
		Vec3d pos = pearl.pos;
		Vec3d velocity = pearl.velocity;
		int age = pearl.age;
		for (int i = 0; i < elapsed; i++) {
			Vec3d previous = pos.subtract(velocity);
			if (i >= pearl.age) {
				if (previous.squaredDistanceTo(origin) >= pos.squaredDistanceTo(origin)) break;
				age = i + 1;
			}
			pos = previous;
			velocity = velocity.multiply(1.0 / drag(water.test(pos))).add(0, GRAVITY, 0);
		}
		return age;
	}

	private static double drag(boolean water) {
		return water ? 0.8F : 0.99F;
	}

	static GrapplerAim solve(Pearl pearl, int launchAge, Charge charge, float yaw, float pitch,
			double scale, Predicate<Vec3d> water, Trace trace) {
		Vec3d pos = pearl.pos;
		Vec3d velocity = pearl.velocity;
		Search search = new Search(charge, yaw, pitch, scale, trace);
		int gap = Math.max(0, launchAge - pearl.age);
		for (int tick = -gap; tick <= MAX_TICKS; tick++) {
			int age = pearl.age + gap + tick + 1;
			velocity = velocity.add(0, -GRAVITY, 0).multiply(drag(water.test(pos)));
			Vec3d next = pos.add(velocity);
			Vec3d hit = trace.hit(pos, next, age, false);
			if (hit != null) next = hit;

			if (tick > 0) search.intercept(pos, next, tick, margin(age));
			if (hit != null || search.bestChance >= 1.0) break;
			pos = next;
		}
		return search.best != null ? search.best : search.turn;
	}

	private static final class Search {
		private final Charge charge;
		private final float yaw, pitch;
		private final double scale;
		private final Trace trace;
		private GrapplerAim turn, best;
		private double bestChance = -1;

		private Search(Charge charge, float yaw, float pitch, double scale, Trace trace) {
			this.charge = charge;
			this.yaw = yaw;
			this.pitch = pitch;
			this.scale = scale;
			this.trace = trace;
		}

		private void intercept(Vec3d pos, Vec3d next, int tick, float margin) {
			Vec3d delta = next.subtract(pos);
			Vec3d center = charge.bounds.getCenter();
			Vec3d start = pos.subtract(charge.origin).subtract(charge.movement.multiply(tick)).subtract(center);
			double reach = charge.speed * tick;
			double half = charge.bounds.maxX - center.x + margin;
			double a = delta.lengthSquared();
			if (a < 1.0E-12 || Math.abs(start.length() - reach) > Math.sqrt(a) + Math.sqrt(3) * half) return;

			Box box = charge.bounds.expand(margin);
			for (Vec3d base : new Vec3d[]{start, start.add(Math.signum(delta.x) * half, 0, 0),
					start.add(0, Math.signum(delta.y) * half, 0), start.add(0, 0, Math.signum(delta.z) * half)}) {
				double b = base.dotProduct(delta);
				double c = base.lengthSquared() - reach * reach;
				double root = Math.sqrt(Math.max(0, b * b - a * c));
				double first = Math.clamp((-b - root) / a, 0, 1);
				double second = Math.clamp((-b + root) / a, 0, 1);
				consider(base.add(delta.multiply(second)), pos, next, tick, box);
				if (first != second) consider(base.add(delta.multiply(first)), pos, next, tick, box);
			}
		}

		private void consider(Vec3d target, Vec3d pos, Vec3d next, int tick, Box box) {
			double horizontal = target.horizontalLength();
			float wantYaw = horizontal < 1.0E-6 ? yaw : (float) Math.toDegrees(Math.atan2(-target.x, target.z));
			float wantPitch = (float) -Math.toDegrees(Math.atan2(target.y, horizontal));
			GrapplerAim shot = step(yaw, pitch, wantYaw, wantPitch, scale);
			if (!shot.canFire && turn == null) turn = shot;

			Vec3d wind = launch(shot.yaw, shot.pitch, charge.speed, charge.movement);
			Vec3d offset = charge.origin.add(wind.multiply(tick));
			Vec3d from = pos.subtract(offset), to = next.subtract(offset);
			if (box.raycast(from, to).isEmpty()) return;
			double chance = entryChance(from, to, box, tick * charge.speed * SPREAD);
			if (chance <= bestChance || !clear(charge.origin, wind, tick, trace)) return;
			bestChance = chance;
			best = new GrapplerAim(shot.yaw, shot.pitch, true);
		}
	}

	static double entryChance(Vec3d from, Vec3d to, Box box, double spread) {
		double[] lo = {from.x - box.maxX, from.y - box.maxY, from.z - box.maxZ};
		double[] hi = {from.x - box.minX, from.y - box.minY, from.z - box.minZ};
		double[] v = {to.x - from.x, to.y - from.y, to.z - from.z};
		double[] cuts = new double[20];
		int count = 0;
		cuts[count++] = 0;
		cuts[count++] = 1;
		for (int i = 0; i < 3; i++) {
			lo[i] /= spread;
			hi[i] /= spread;
			v[i] /= spread;
			if (v[i] == 0) continue;
			for (int knot = -1; knot <= 1; knot++) {
				double left = (knot - lo[i]) / v[i], right = (knot - hi[i]) / v[i];
				if (left > 0 && left < 1) cuts[count++] = left;
				if (right > 0 && right < 1) cuts[count++] = right;
			}
		}
		Arrays.sort(cuts, 0, count);

		double chance = 0;
		for (int i = 1; i < count; i++) {
			double mid = (cuts[i] + cuts[i - 1]) * 0.5;
			double half = (cuts[i] - cuts[i - 1]) * 0.5;
			double d = half * Math.sqrt(0.6);
			chance += half / 9 * (5 * flux(lo, hi, v, mid - d) + 8 * flux(lo, hi, v, mid)
					+ 5 * flux(lo, hi, v, mid + d));
		}
		return Math.min(1, chance);
	}

	private static double flux(double[] lo, double[] hi, double[] v, double u) {
		double overlap = 1, entry = 0;
		for (int i = 0; i < 3; i++) {
			double left = lo[i] + v[i] * u, right = hi[i] + v[i] * u;
			double probability = cdf(right) - cdf(left);
			double density = Math.max(0, 1 - Math.abs(v[i] > 0 ? right : left));
			entry = entry * probability + overlap * Math.abs(v[i]) * density;
			overlap *= probability;
		}
		return entry;
	}

	private static double cdf(double x) {
		double tail = Math.max(0, 1 - Math.abs(x));
		return x < 0 ? 0.5 * tail * tail : 1 - 0.5 * tail * tail;
	}

	private static GrapplerAim step(float yaw, float pitch, float targetYaw, float targetPitch, double scale) {
		double step = scale * 0.15F;
		int max = (int) (TURN_LIMIT / step);
		int wantedX = (int) Math.round(MathHelper.wrapDegrees(targetYaw - yaw) / step);
		int wantedY = (int) Math.round((targetPitch - pitch) / step);
		int x = Math.clamp(wantedX, -max, max);
		int y = Math.clamp(wantedY, Math.max(-max, (int) Math.ceil((-90 - pitch) / step)),
				Math.min(max, (int) Math.floor((90 - pitch) / step)));
		return new GrapplerAim(yaw + RotationUtils.mouseDelta(x, scale),
				Math.clamp(pitch + RotationUtils.mouseDelta(y, scale), -90.0F, 90.0F),
				x == wantedX && y == wantedY);
	}

	private static boolean clear(Vec3d origin, Vec3d velocity, int ticks, Trace trace) {
		Vec3d from = origin;
		for (int i = 1; i <= ticks; i++) {
			Vec3d to = from.add(velocity);
			if (trace.hit(from, to, i, true) != null) return false;
			from = to;
		}
		return true;
	}
}
