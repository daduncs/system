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

package dlindustries.uk.daduncs.module.modules.crystal;

import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.event.events.ItemUseListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.utils.BlockUtils;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.KeyUtils;
import dlindustries.uk.daduncs.utils.WorldUtils;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFW;

public final class DoubleAnchor extends Module implements TickListener, ItemUseListener {
	public DoubleAnchor() {
		super(EncryptedString.of("Double Anchor"),
				EncryptedString.of("Helps you do the air place/double anchor - required for airplace mode to work in anchormacro"),
				-1,
				Category.CRYSTAL);
	}

	private BlockPos pos;
	private boolean suppressUse;

	public boolean isBusy() {
		if (!isEnabled() || mc.player == null || mc.world == null
				|| mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused()
				|| !mc.player.isAlive() || mc.player.isSpectator() || mc.player.isRiding()
				|| mc.player.isUsingItem() || SilentRot.on()
				|| !mc.player.getMainHandStack().isOf(Items.RESPAWN_ANCHOR)
				|| !KeyUtils.isKeyPressed(GLFW.GLFW_MOUSE_BUTTON_RIGHT)) {
			return false;
		}
		AnchorMacro anchorMacro = System.INSTANCE != null && System.INSTANCE.getModuleManager() != null
				? System.INSTANCE.getModuleManager().getModule(AnchorMacro.class)
				: null;
		if (anchorMacro != null && anchorMacro.isEnabled()) {
			return false;
		}
		if (mc.crosshairTarget instanceof BlockHitResult h) {
			BlockPos hitPos = h.getBlockPos();
			if (BlockUtils.isBlock(hitPos, net.minecraft.block.Blocks.RESPAWN_ANCHOR)) {
				return true;
			}
			if (pos != null && (hitPos.equals(pos) || (hitPos.equals(pos.down()) && h.getSide() == net.minecraft.util.math.Direction.UP))) {
				return true;
			}
		}
		return false;
	}

	@Override
	public void onItemUse(ItemUseEvent event) {
		if (suppressUse && mc.player != null && mc.player.getMainHandStack().isOf(Items.RESPAWN_ANCHOR)) event.cancel();
	}

	@Override
	public void onPlayerChanged() {
		suppressUse = false;
		pos = null;
	}

	@Override
	public void onEnable() {
		suppressUse = false;
		eventManager.add(TickListener.class, this);
		eventManager.add(ItemUseListener.class, this);
		pos = null;
		super.onEnable();
	}

	@Override
	public void onDisable() {
		suppressUse = false;
		eventManager.remove(TickListener.class, this);
		eventManager.remove(ItemUseListener.class, this);
		pos = null;
		super.onDisable();
	}

	public static boolean doAirplace(BlockHitResult hit) {
		net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
		if (mc.player == null || mc.interactionManager == null || hit == null || mc.player.isRiding() || SilentRot.on()) {
			return false;
		}
		if (AntibanbyDaduncs.isSlotPending()
				|| AntibanbyDaduncs.isActionSent()
				|| AntibanbyDaduncs.isMovementSent()
				|| !AntibanbyDaduncs.canBlockActionNow()) {
			return false;
		}
		if (mc.player.isUsingItem() || !mc.player.getMainHandStack().isOf(Items.RESPAWN_ANCHOR)) {
			return false;
		}

		boolean first = WorldUtils.placeBlock(hit, true);
		if (!first) {
			return false;
		}
		WorldUtils.placeBlock(hit, true);
		return true;
	}

	@Override
	public void onTick() {
		suppressUse = false;
		if (mc.currentScreen != null || mc.player == null || mc.world == null
				|| mc.getOverlay() != null || !mc.isWindowFocused() || !mc.player.isAlive() || mc.player.isSpectator()
				|| mc.player.isRiding() || mc.player.isUsingItem() || SilentRot.on() || AntibanbyDaduncs.isInventoryOpenReserved()
				|| AntibanbyDaduncs.hasPendingInventoryKey() || !mc.player.getMainHandStack().isOf(Items.RESPAWN_ANCHOR)) {
			pos = null;
			return;
		}

		AnchorMacro anchorMacro = System.INSTANCE != null && System.INSTANCE.getModuleManager() != null
				? System.INSTANCE.getModuleManager().getModule(AnchorMacro.class)
				: null;
		if (anchorMacro != null && anchorMacro.isEnabled()) {
			pos = null;
			return;
		}

		if (!KeyUtils.isKeyPressed(GLFW.GLFW_MOUSE_BUTTON_RIGHT)) {
			pos = null;
			return;
		}

		WorldUtils.refreshCrosshairTarget();

		if (mc.crosshairTarget instanceof net.minecraft.util.hit.EntityHitResult) {
			if (pos != null) {
				suppressUse = true;
			}
			return;
		}

		if (mc.crosshairTarget instanceof BlockHitResult h) {
			BlockPos hitPos = h.getBlockPos();

			if (pos != null) {
				if (hitPos.equals(pos) || (hitPos.equals(pos.down()) && h.getSide() == net.minecraft.util.math.Direction.UP)) {
					suppressUse = true;
				}
			}

			if (BlockUtils.isBlock(hitPos, net.minecraft.block.Blocks.RESPAWN_ANCHOR)) {
				suppressUse = true;

				if (BlockUtils.isAnchorCharged(hitPos)) {
					if (hitPos.equals(pos)) {
						return;
					}

					if (doAirplace(h)) pos = hitPos;
				}
			}
		}
	}
}
