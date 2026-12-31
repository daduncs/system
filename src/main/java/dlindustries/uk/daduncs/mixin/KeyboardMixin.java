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

import dlindustries.uk.daduncs.event.EventManager;
import dlindustries.uk.daduncs.event.events.ButtonListener;
import dlindustries.uk.daduncs.managers.LowPriorityCoordinator;
import dlindustries.uk.daduncs.module.modules.client.ClickGUI;
import net.minecraft.client.Keyboard;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.input.KeyInput;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Keyboard.class)
public class KeyboardMixin {
	@Unique private final java.util.Set<Integer> system$menuKeys = new java.util.HashSet<>();

	@Shadow
	@Final
	private MinecraftClient client;

	@Inject(method = "onKey", at = @At("HEAD"), cancellable = true)
	private void onPress(long window, int action, KeyInput input, CallbackInfo ci) {
		if (client == null || client.getWindow() == null || window != client.getWindow().getHandle()) return;
		dlindustries.uk.daduncs.utils.KeyUtils.onScanCode(input.scancode(), action);
		var screen = client.currentScreen;
		// A held menu key still belongs to that press after an animated close.
		if (action == org.lwjgl.glfw.GLFW.GLFW_REPEAT) {
			if (system$menuKeys.contains(input.key()) && !ClickGUI.ours(screen)) {
				ci.cancel();
				return;
			}
		} else {
			system$menuKeys.remove(input.key());
		}
		boolean blocked = LowPriorityCoordinator.isManagedScreen(screen);
		EventManager.fire(new ButtonListener.ButtonEvent(input.key(), window, action));
		var after = client.currentScreen;
		// Opening the menu also owns the initial press. Escape can close it
		// while the shortcut is still down and generating key repeats.
		if (action == org.lwjgl.glfw.GLFW.GLFW_PRESS && (ClickGUI.ours(screen) || ClickGUI.ours(after))) {
			system$menuKeys.add(input.key());
		}
		// A shortcut that closed this GUI must not click through to the screen below.
		if (action != org.lwjgl.glfw.GLFW.GLFW_RELEASE
				&& (blocked || (screen != after && ClickGUI.ours(screen)))) {
			ci.cancel();
		}
	}
}
