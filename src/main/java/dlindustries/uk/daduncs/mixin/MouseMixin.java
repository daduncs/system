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
import dlindustries.uk.daduncs.event.events.MouseMoveListener;
import dlindustries.uk.daduncs.event.events.MouseUpdateListener;
import dlindustries.uk.daduncs.gui.ConfigDrop;
import dlindustries.uk.daduncs.managers.LowPriorityCoordinator;
import dlindustries.uk.daduncs.module.modules.client.ClickGUI;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import net.minecraft.client.input.MouseInput;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Path;
import java.util.List;

@Mixin(Mouse.class)
public abstract class MouseMixin {
	@Shadow @Final private MinecraftClient client;
	@Shadow public abstract double getX();
	@Shadow public abstract double getY();

	@Unique private double system$lastMouseX;
	@Unique private double system$lastMouseY;
	@Unique private boolean system$initialized;
	@Unique private final java.util.Set<Integer> system$menuButtons = new java.util.HashSet<>();

	@Inject(method = "onFilesDropped", at = @At("HEAD"), cancellable = true)
	private void onFilesDroppedHook(long window, List<Path> paths, int invalidFilesCount, CallbackInfo ci) {
		if (ConfigDrop.onDrop(paths)) {
			ci.cancel();
		}
	}

	@Inject(method = "onMouseButton", at = @At("HEAD"), cancellable = true)
	private void onMouseButtonHook(long window, MouseInput input, int action, CallbackInfo ci) {
		if (client == null || client.getWindow() == null || window != client.getWindow().getHandle()) return;
		var screen = client.currentScreen;
		boolean blocked = LowPriorityCoordinator.isManagedScreen(screen);
		EventManager.fire(new ButtonListener.ButtonEvent(input.button(), window, action));
		// The shortcut owns the click in both directions. In particular, SAO
		// treats a right click delivered to the newly opened screen as Back.
		var after = client.currentScreen;
		if (action == org.lwjgl.glfw.GLFW.GLFW_PRESS) {
			if (ClickGUI.ours(screen) || ClickGUI.ours(after)) system$menuButtons.add(input.button());
			else system$menuButtons.remove(input.button());
		} else if (after == null) {
			system$menuButtons.remove(input.button());
		}
		if (action != org.lwjgl.glfw.GLFW.GLFW_RELEASE
				&& (blocked || (screen != after && (ClickGUI.ours(screen) || ClickGUI.ours(after))))) {
			ci.cancel();
		}
	}

	// Let the shortcut and native mouse state process button-up. An inventory
	// revealed by the menu must not treat that release as a stack placement.
	@Inject(method = "onMouseButton", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/screen/Screen;mouseReleased(Lnet/minecraft/client/gui/Click;)Z"), cancellable = true)
	private void system$beforeScreenRelease(long window, MouseInput input, int action, CallbackInfo ci) {
		if (system$menuButtons.remove(input.button()) && !ClickGUI.ours(client.currentScreen)) ci.cancel();
	}

	@Inject(method = "onMouseScroll", at = @At("HEAD"), cancellable = true)
	private void onMouseScrollHook(long window, double horizontal, double vertical, CallbackInfo ci) {
		if (client == null || client.getWindow() == null || window != client.getWindow().getHandle()) return;
		if (LowPriorityCoordinator.isBlockingManualInput()) {
			ci.cancel();
		}
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void onMouseUpdate(CallbackInfo ci) {
		EventManager.fire(new MouseUpdateListener.MouseUpdateEvent());
		long window = client.getWindow().getHandle();
		double x = getX();
		double y = getY();

		if (!system$initialized) {
			system$initialized = true;
			system$lastMouseX = x;
			system$lastMouseY = y;

			return;
		}

		if (x != system$lastMouseX || y != system$lastMouseY) {
			system$lastMouseX = x;
			system$lastMouseY = y;
			EventManager.fire(new MouseMoveListener.MouseMoveEvent(window, x, y));
		}
	}
}
