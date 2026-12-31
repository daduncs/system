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

import dlindustries.uk.daduncs.imixin.IKeyBinding;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.option.StickyKeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import static dlindustries.uk.daduncs.System.mc;

@Mixin(KeyBinding.class)
public abstract class KeyBindingMixin implements IKeyBinding {

	@Inject(method = "unpressAll", at = @At("HEAD"))
	private static void system$beforeScreenRelease(CallbackInfo ci) {
		if (mc == null || mc.options == null || mc.world == null || mc.player == null || mc.currentScreen == null) return;
		var system = dlindustries.uk.daduncs.System.INSTANCE;
		if (system == null || system.getModuleManager() == null) return;
		var camera = system.getModuleManager().getModule(dlindustries.uk.daduncs.module.modules.render.Freecam.class);
		if (camera != null && camera.isEnabled()) camera.beforeScreenRelease();
	}

	@Inject(method = "onKeyPressed", at = @At("RETURN"))
	private static void system$inventoryQueued(InputUtil.Key input, CallbackInfo ci) {
		if (mc == null || mc.options == null) return;
		var inventory = (KeyBindingAccessor) mc.options.inventoryKey;
		if (inventory.getTimesPressed() != 1 || !input.equals(inventory.getBoundKey())) return;
		var system = dlindustries.uk.daduncs.System.INSTANCE;
		if (system == null || system.getModuleManager() == null) return;
		var totem = system.getModuleManager().getModule(dlindustries.uk.daduncs.module.modules.crystal.AutoInventoryTotem.class);
		if (totem != null) totem.onInventoryQueued();
		var hover = system.getModuleManager().getModule(dlindustries.uk.daduncs.module.modules.crystal.HoverTotem.class);
		if (hover != null) hover.onInventoryQueued();
	}

	@Shadow
	private InputUtil.Key boundKey;

	@Shadow
	private boolean pressed;

	@Override
	public boolean isActuallyPressed() {
		int code = boundKey.getCode();
		if (code == -1 || mc == null || mc.getWindow() == null || !mc.isWindowFocused()) {
			return false;
		}
		if (boundKey.getCategory() == InputUtil.Type.MOUSE) {
			return GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), code) == GLFW.GLFW_PRESS;
		}
		if (boundKey.getCategory() == InputUtil.Type.SCANCODE) {
			return dlindustries.uk.daduncs.utils.KeyUtils.isScanCodePressed(code);
		}
		return InputUtil.isKeyPressed(mc.getWindow(), code);
	}

	@Override
	public void resetPressed() {
		if ((Object) this instanceof StickyKeyBinding) {
			boolean toggled = mc != null && mc.options != null
					&& (((Object) this == mc.options.sprintKey && mc.options.getSprintToggled().getValue())
					|| ((Object) this == mc.options.sneakKey && mc.options.getSneakToggled().getValue()));
			if (toggled) {
				if (isActuallyPressed()) {
					this.pressed = true;
				}
			} else {
				this.pressed = isActuallyPressed();
			}
			return;
		}
		setPressed(isActuallyPressed());
	}

	@Override
	public void setRawPressed(boolean pressed) {
		this.pressed = pressed;
	}

	@Shadow
	public abstract void setPressed(boolean pressed);
}
