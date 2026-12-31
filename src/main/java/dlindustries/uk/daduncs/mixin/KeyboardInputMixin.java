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

package dlindustries.uk.daduncs.mixin;

import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.managers.LowPriorityCoordinator;
import dlindustries.uk.daduncs.module.modules.misc.AutoBridge;
import dlindustries.uk.daduncs.module.modules.sword.Sprint;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import net.minecraft.client.input.Input;
import net.minecraft.client.input.KeyboardInput;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin extends Input {
	@Inject(method = "tick", at = @At("TAIL"))
	private void onTickTail(CallbackInfo ci) {
		if (LowPriorityCoordinator.isSuppressingMovementForChat()) {
			this.playerInput = new PlayerInput(false, false, false, false, false, false, false);
			this.movementVector = Vec2f.ZERO;
			return;
		}

		boolean assistedSprint = false;
		var modules = System.INSTANCE == null ? null : System.INSTANCE.getModuleManager();
		if (modules != null && this.playerInput != null) {
			PlayerInput input = this.playerInput;
			AutoBridge autoBridge = modules.getModule(AutoBridge.class);
			Sprint sprintModule = modules.getModule(Sprint.class);
			boolean bridgeSneak = autoBridge != null && autoBridge.wantsSneak();
			boolean sneak = input.sneak() || bridgeSneak;
			assistedSprint = !sneak && sprintModule != null && sprintModule.wantsSprint();
			boolean sprint = bridgeSneak ? false : (input.sprint() || assistedSprint);
			if (sneak != input.sneak() || sprint != input.sprint()) {
				this.playerInput = new PlayerInput(input.forward(), input.backward(), input.left(), input.right(),
						input.jump(), sneak, sprint);
			}
		}

		if (!SilentRot.moving() || !SilentRot.shouldCorrectMovement() || this.movementVector == null) {
			return;
		}

		Vec2f in = this.movementVector;
		float fwd = in.y;
		float side = in.x;
		if (fwd == 0.0f && side == 0.0f) {
			return;
		}

		float pow = Math.max(Math.abs(fwd), Math.abs(side));
		if (pow <= 0.0f) {
			return;
		}

		float sx = side / pow;
		float sz = fwd / pow;
		float d = (SilentRot.real() - SilentRot.yaw()) * 0.017453292F;
		float cos = MathHelper.cos(d);
		float sin = MathHelper.sin(d);

		int nside = Math.round(sx * cos - sz * sin);
		int nfwd = Math.round(sz * cos + sx * sin);

		Vec2f mv = new Vec2f(nside, nfwd);
		if (mv.lengthSquared() <= 1.0E-8f) {
			return;
		}

		mv = mv.normalize();
		((InputAccessor) this).setMovementVector(mv);

		float eps = 0.001f;
		PlayerInput pi = this.playerInput != null ? this.playerInput : PlayerInput.DEFAULT;
		boolean finalSprint = assistedSprint ? (mv.y > eps && !pi.sneak()) : pi.sprint();
		this.playerInput = new PlayerInput(mv.y > eps, mv.y < -eps, mv.x > eps, mv.x < -eps, pi.jump(), pi.sneak(), finalSprint);
	}
}
