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

package dlindustries.uk.daduncs.module.modules.render;

import dlindustries.uk.daduncs.event.events.CameraUpdateListener;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.imixin.IKeyBinding;
import dlindustries.uk.daduncs.mixin.KeyBindingAccessor;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.EncryptedString;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

public final class Freecam extends Module implements TickListener, CameraUpdateListener {
	private final number speed = new number(EncryptedString.of("Speed"), 1, 10, 1, 1);
	public Vec3d oldPos;
	public Vec3d pos;

	private boolean savedToggleSprint = false;
	private boolean savedToggleSneak = false;
	private boolean savedToggleState = false;
	private boolean savedToggleUse;
	private boolean savedToggleAttack;

	public Freecam() {
		super(EncryptedString.of("Freecam"),
				EncryptedString.of("Lets you move freely around the world without actually moving"),
				-1,
				Category.RENDER);
		addSettings(speed);

		oldPos = Vec3d.ZERO;
		pos = Vec3d.ZERO;
	}

	@Override
	public void onEnable() {
		eventManager.add(TickListener.class, this);
		eventManager.add(CameraUpdateListener.class, this);
		if (mc.world != null && mc.player != null) {
			this.oldPos = this.pos = mc.player.getEyePos();
		} else {
			this.oldPos = Vec3d.ZERO;
			this.pos = Vec3d.ZERO;
		}
		// A screen has already released the keys. Let vanilla restore its
		// saved toggles before the camera takes its first gameplay snapshot.
		savedToggleState = false;
		if (mc.currentScreen == null) saveToggles();

		super.onEnable();
	}

	private void saveToggles() {
		if (mc.options != null) {
			savedToggleSprint = mc.options.sprintKey.isPressed();
			savedToggleSneak = mc.options.sneakKey.isPressed();
			savedToggleUse = mc.options.getUseToggled().getValue() && mc.options.useKey.isPressed();
			savedToggleAttack = mc.options.getAttackToggled().getValue() && mc.options.attackKey.isPressed();
			savedToggleState = true;
		} else {
			savedToggleSprint = false;
			savedToggleSneak = false;
			savedToggleState = false;
		}

	}

	@Override
	public void onDisable() {
		eventManager.remove(TickListener.class, this);
		eventManager.remove(CameraUpdateListener.class, this);

		// A screen owns its input until vanilla returns focus to the game.
		if (mc.options != null && mc.player != null && mc.world != null
				&& mc.currentScreen == null && mc.getOverlay() == null && mc.isWindowFocused()) {
			// The screen may have closed since our most recent camera tick.
			if (!savedToggleState) saveToggles();
			// A key can be tapped while detached and released before our next tick.
			// Consume those clicks before handing control back to the player.
			clearActionKeys();
			restoreAction(mc.options.useKey, mc.options.getUseToggled().getValue(), savedToggleUse);
			restoreAction(mc.options.attackKey, mc.options.getAttackToggled().getValue(), savedToggleAttack);
			((IKeyBinding) mc.options.dropKey).resetPressed();
			((IKeyBinding) mc.options.swapHandsKey).resetPressed();
			((IKeyBinding) mc.options.pickItemKey).resetPressed();
			if (mc.options.hotbarKeys != null) {
				for (KeyBinding hotbarKey : mc.options.hotbarKeys) {
					if (hotbarKey != null) ((IKeyBinding) hotbarKey).resetPressed();
				}
			}
			((IKeyBinding) mc.options.forwardKey).resetPressed();
			((IKeyBinding) mc.options.backKey).resetPressed();
			((IKeyBinding) mc.options.leftKey).resetPressed();
			((IKeyBinding) mc.options.rightKey).resetPressed();
			((IKeyBinding) mc.options.jumpKey).resetPressed();
			if (savedToggleState && mc.options.getSprintToggled().getValue()) {
				((IKeyBinding) mc.options.sprintKey).setRawPressed(savedToggleSprint);
			} else {
				((IKeyBinding) mc.options.sprintKey).resetPressed();
			}
			if (savedToggleState && mc.options.getSneakToggled().getValue()) {
				((IKeyBinding) mc.options.sneakKey).setRawPressed(savedToggleSneak);
			} else {
				((IKeyBinding) mc.options.sneakKey).resetPressed();
			}
		}
		savedToggleState = false;
		savedToggleSprint = false;
		savedToggleSneak = false;

		if (mc.world != null && mc.worldRenderer != null) {
			mc.worldRenderer.reload();
		}
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		if (isEnabled()) {
			setEnabled(false);
		}
		oldPos = Vec3d.ZERO;
		pos = Vec3d.ZERO;
		savedToggleState = false;
		savedToggleSprint = false;
		savedToggleSneak = false;
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.world == null || mc.options == null)
			return;

		if (mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused()) {
			unpressKeysForPause();
			return;
		}

		if (!savedToggleState) saveToggles();
		clearActionKeys();
		clearMovementKeys();

		float f = (float) Math.PI / 180;
		float f2 = (float) Math.PI;
		Vec3d vec3d = new Vec3d(-MathHelper.sin(-mc.player.getYaw() * f - f2), 0.0, -MathHelper.cos(-mc.player.getYaw() * f - f2));
		Vec3d vec3d2 = new Vec3d(0.0, 1.0, 0.0);
		Vec3d vec3d3 = vec3d2.crossProduct(vec3d);
		Vec3d vec3d4 = vec3d.crossProduct(vec3d2);
		Vec3d vec3d5 = Vec3d.ZERO;

		if (((IKeyBinding) mc.options.forwardKey).isActuallyPressed()) {
			vec3d5 = vec3d5.add(vec3d);
		}

		if (((IKeyBinding) mc.options.backKey).isActuallyPressed()) {
			vec3d5 = vec3d5.subtract(vec3d);
		}

		if (((IKeyBinding) mc.options.leftKey).isActuallyPressed()) {
			vec3d5 = vec3d5.add(vec3d3);
		}

		if (((IKeyBinding) mc.options.rightKey).isActuallyPressed()) {
			vec3d5 = vec3d5.add(vec3d4);
		}

		if (((IKeyBinding) mc.options.jumpKey).isActuallyPressed()) {
			vec3d5 = vec3d5.add(0.0, speed.getValue(), 0.0);
		}

		if (((IKeyBinding) mc.options.sneakKey).isActuallyPressed()) {
			vec3d5 = vec3d5.add(0.0, -speed.getValue(), 0.0);
		}

		vec3d5 = vec3d5.normalize().multiply(speed.getValue() * (((IKeyBinding) mc.options.sprintKey).isActuallyPressed() ? 2 : 1));

		oldPos = pos;
		pos = pos.add(vec3d5);
	}

	// Vanilla snapshots toggles just before releasing all keys for a screen.
	// Give it the player's state, even if the camera is disabled inside that screen.
	public void beforeScreenRelease() {
		if (!savedToggleState) return;
		savedToggleSprint = screenToggle(mc.options.sprintKey, mc.options.getSprintToggled().getValue(), savedToggleSprint);
		savedToggleSneak = screenToggle(mc.options.sneakKey, mc.options.getSneakToggled().getValue(), savedToggleSneak);
		savedToggleAttack = screenToggle(mc.options.attackKey, mc.options.getAttackToggled().getValue(), savedToggleAttack);
		savedToggleUse = false;
	}

	private static boolean screenToggle(KeyBinding key, boolean toggle, boolean saved) {
		// Keep the same keyboard-only rule when Freecam outlives the screen.
		boolean restore = toggle && saved && ((KeyBindingAccessor) key).getBoundKey().getCategory() == InputUtil.Type.KEYSYM;
		((IKeyBinding) key).setRawPressed(restore);
		return restore;
	}

	private void unpressKeysForPause() {
		if (mc.options == null) return;
		savedToggleUse = false;
		if (mc.currentScreen == null || mc.getOverlay() != null || !mc.isWindowFocused()) savedToggleAttack = false;
		clearActionKeys();
		clearMovementKeys();
	}

	private void clearActionKeys() {
		drainAndUnpress(mc.options.useKey);
		drainAndUnpress(mc.options.attackKey);
		drainAndUnpress(mc.options.dropKey);
		drainAndUnpress(mc.options.swapHandsKey);
		drainAndUnpress(mc.options.pickItemKey);
		if (mc.options.hotbarKeys != null) {
			for (KeyBinding hotbarKey : mc.options.hotbarKeys) {
				drainAndUnpress(hotbarKey);
			}
		}
	}

	private void clearMovementKeys() {
		mc.options.forwardKey.setPressed(false);
		mc.options.backKey.setPressed(false);
		mc.options.leftKey.setPressed(false);
		mc.options.rightKey.setPressed(false);
		mc.options.jumpKey.setPressed(false);
		((IKeyBinding) mc.options.sneakKey).setRawPressed(false);
		((IKeyBinding) mc.options.sprintKey).setRawPressed(false);
	}

	private static void drainAndUnpress(KeyBinding key) {
		if (key == null) return;
		while (key.wasPressed()) {}
		// A normal release leaves a toggle binding latched.
		((IKeyBinding) key).setRawPressed(false);
	}

	private void restoreAction(KeyBinding key, boolean toggle, boolean saved) {
		IKeyBinding input = (IKeyBinding) key;
		if (toggle) input.setRawPressed(savedToggleState && saved);
		else input.resetPressed();
	}

	@Override
	public void onCameraUpdate(CameraUpdateEvent event) {
		if (mc.player == null || mc.world == null || mc.currentScreen != null || mc.getRenderTickCounter() == null)
			return;

		float tickDelta = mc.getRenderTickCounter().getTickProgress(true);

		event.setX(MathHelper.lerp(tickDelta, oldPos.x, pos.x));
		event.setY(MathHelper.lerp(tickDelta, oldPos.y, pos.y));
		event.setZ(MathHelper.lerp(tickDelta, oldPos.z, pos.z));

	}
}
