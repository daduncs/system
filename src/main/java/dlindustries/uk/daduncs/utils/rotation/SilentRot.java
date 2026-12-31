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

package dlindustries.uk.daduncs.utils.rotation;

import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.utils.RotationUtils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.MathHelper;

public final class SilentRot {
	private static final Object ORPHAN_OWNER = new Object();

	private static volatile boolean active;
	private static volatile float y;
	private static volatile float p;
	private static volatile Object holder;
	private static volatile boolean moving;
	private static volatile float realY;
	private static volatile boolean correctMovement = true;

	private SilentRot() {
	}

	public static boolean isAvailableTo(Object requester) {
		return !active || holder == requester;
	}

	public static boolean isOwnedBy(Object who) {
		return active && holder == who;
	}

	public static boolean isOrphanReturning() {
		return active && holder == ORPHAN_OWNER;
	}

	public static void releaseGracefully(Object who) {
		if (active && holder == who) {
			holder = ORPHAN_OWNER;
			correctMovement = true;
		}
	}

	public static void tickOrphanReturn(MinecraftClient mc) {
		if (!active || holder != ORPHAN_OWNER) return;
		if (mc == null || mc.player == null || mc.world == null
				|| !mc.player.isAlive() || mc.player.isDead()
				|| mc.player.isSpectator() || mc.player.hasVehicle()) {
			stop();
			return;
		}
		if (mc.currentScreen != null || mc.getOverlay() != null || !AntibanbyDaduncs.isWindowReady(mc)) {
			return;
		}

		float curY = y;
		float curP = MathHelper.clamp(p, -90.0f, 90.0f);
		if (AntibanbyDaduncs.hasSentRotation()) {
			float sentY = AntibanbyDaduncs.getLastSentYaw();
			float sentP = MathHelper.clamp(AntibanbyDaduncs.getLastSentPitch(), -90.0f, 90.0f);
			if (Math.abs(MathHelper.wrapDegrees(curY - sentY)) > 1.0E-3f
					|| Math.abs(curP - sentP) > 1.0E-3f) {
				curY = sentY;
				curP = sentP;
			}
		}

		double sens = mc.options != null && mc.options.getMouseSensitivity() != null
				? mc.options.getMouseSensitivity().getValue() : 0.5;
		double fSens = sens * 0.6F + 0.2F;
		double scale = fSens * fSens * fSens * 8.0;
		float gcd = (float) (scale * 0.15F);
		if (gcd <= 1.0E-5f) gcd = 0.15f;
		int maxSteps = Math.max(1, (int) (60.0f / gcd));

		float camYaw = mc.player.getYaw();
		float camPitch = MathHelper.clamp(mc.player.getPitch(), -90.0f, 90.0f);
		float dy = MathHelper.wrapDegrees(camYaw - curY);
		float dp = camPitch - curP;
		if (Math.abs(dy) <= gcd * 0.5f && Math.abs(dp) <= gcd * 0.5f) {
			stop();
			return;
		}

		int stepYaw = MathHelper.clamp(Math.round(dy / gcd), -maxSteps, maxSteps);
		int stepPitch = MathHelper.clamp(Math.round(dp / gcd), -maxSteps, maxSteps);
		int maxUp = (int) Math.floor((90.0f - curP) / gcd);
		int maxDown = (int) Math.ceil((-90.0f - curP) / gcd);
		stepPitch = MathHelper.clamp(stepPitch, maxDown, maxUp);

		float nextY = curY + RotationUtils.mouseDelta(stepYaw, scale);
		float nextP = MathHelper.clamp(curP + RotationUtils.mouseDelta(stepPitch, scale), -90.0f, 90.0f);
		float remY = MathHelper.wrapDegrees(camYaw - nextY);
		float remP = camPitch - nextP;
		if ((Math.abs(remY) <= gcd * 0.5f && Math.abs(remP) <= gcd * 0.5f)
				|| (stepYaw == 0 && stepPitch == 0)) {
			stop();
			return;
		}

		y = nextY;
		p = nextP;
	}

	public static void set(float yaw, float pitch, Object who) {
		set(yaw, pitch, who, true);
	}

	public static void set(float yaw, float pitch, Object who, boolean correct) {
		if (!isAvailableTo(who) || !Float.isFinite(yaw) || !Float.isFinite(pitch)) return;
		y = yaw;
		p = Math.max(-90.0f, Math.min(90.0f, pitch));
		active = true;
		holder = who;
		correctMovement = correct;
	}

	public static boolean shouldCorrectMovement() {
		return correctMovement;
	}

	public static void beginMove(float realYaw) {
		realY = realYaw;
		moving = true;
	}

	public static void endMove() {
		moving = false;
	}

	public static boolean moving() {
		return moving;
	}

	public static float real() {
		return realY;
	}

	public static void stop(Object who) {
		if (holder == who) {
			active = false;
			holder = null;
			correctMovement = true;
		}
	}

	public static void stop() {
		active = false;
		holder = null;
		moving = false;
		correctMovement = true;
	}

	public static boolean on() {
		return active;
	}

	public static float yaw() {
		return y;
	}

	public static float pitch() {
		return p;
	}
}
