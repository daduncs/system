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

import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.EncryptedString;
import net.minecraft.block.Blocks;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Direction;

public final class FastPlace extends Module {
	private final number delay = new number(EncryptedString.of("Delay"), 0, 4, 0, 1)
			.setDescription(EncryptedString.of("Placement cooldown cap (0 and 1 both place every 1 tick due to vanilla's pre-input decrement; 2=2t, 3=3t, 4=4t vanilla)"));
	private final bool excludeAnchors = new bool(EncryptedString.of("Exclude Anchors"), true)
			.setDescription(EncryptedString.of("Keeps vanilla delay for respawn anchors and glowstone"));

	public FastPlace() {
		super(EncryptedString.of("Fast Place"),
				EncryptedString.of("Reduces the delay between automatic block placements while holding right click"),
				-1,
				Category.MISC);
		addSettings(delay, excludeAnchors);
	}

	private boolean placementAttempt;
	private boolean offhandPlacement;

	public static FastPlace active() {
		var system = dlindustries.uk.daduncs.System.INSTANCE;
		if (system == null || system.getModuleManager() == null) return null;
		var fast = system.getModuleManager().getModule(FastPlace.class);
		return fast != null && fast.isEnabled() ? fast : null;
	}

	public void beginUse() {
		offhandPlacement = false;
		// A miss while bridging can lead straight into a placement.
		placementAttempt = mc.crosshairTarget != null && mc.crosshairTarget.getType() == net.minecraft.util.hit.HitResult.Type.MISS
				&& placementDelay() < 4;
	}

	public void onBlockItemAttempt(Item item, boolean offhand) {
		// Capture the actual item before placing the last block empties its hand.
		if (item instanceof BlockItem && placementDelay() < 4) {
			placementAttempt = true;
			offhandPlacement = offhand;
		}
	}

	public void onOffhandBlockAccepted() {
		// A main-hand miss can pass to a tool or a target action.
		if (!offhandPlacement) placementAttempt = false;
	}

	public void onItemUseAccepted() {
		// A missed placement can still lead to a successful offhand use.
		placementAttempt = false;
	}

	@Override
	public void onPlayerChanged() {
		placementAttempt = false;
		offhandPlacement = false;
	}

	@Override
	public void onDisable() {
		placementAttempt = false;
		offhandPlacement = false;
	}

	// Read after slot selection. Leave Minecraft's actual cooldown intact
	// for shields, excluded blocks and interactions handled by the target.
	public int heldDelay(int remaining) {
		if (!placementAttempt || remaining <= 0) return remaining;
		if (4 - remaining < Math.max(1, placementDelay())) return remaining;
		return wouldTuneNoteBlock() ? remaining : 0;
	}

	private boolean wouldTuneNoteBlock() {
		if (mc.world == null || mc.player == null || !(mc.crosshairTarget instanceof BlockHitResult hit)
				|| hit.getType() != HitResult.Type.BLOCK || !mc.world.getBlockState(hit.getBlockPos()).isOf(Blocks.NOTE_BLOCK)
				|| mc.player.shouldCancelInteraction()) return false;
		// Even an empty main hand tunes before an offhand placement can run.
		return !(hit.getSide() == Direction.UP && mc.player.getMainHandStack().isIn(ItemTags.NOTEBLOCK_TOP_INSTRUMENTS));
	}

	// Retain the explicit cooldown cap for callers of the existing API.
	// The tick handler uses heldDelay instead of changing the shared timer.
	public void apply() {
		if (!isEnabled() || mc.player == null) return;
		var input = (dlindustries.uk.daduncs.mixin.MinecraftClientAccessor) mc;
		int target = placementDelay();
		if (input.getItemUseCooldown() > target) input.setItemUseCooldown(target);
	}

	private int placementDelay() {
		if (!isEnabled() || mc.player == null) return 4;

		Item main = mc.player.getMainHandStack().getItem();
		Item off = mc.player.getOffHandStack().getItem();
		boolean mainEmpty = mc.player.getMainHandStack().isEmpty();
		boolean holdingBlock = main instanceof BlockItem || (mainEmpty && off instanceof BlockItem);

		if (!holdingBlock)
			return 4;

		if (excludeAnchors.getValue() && isAnchorOrGlowstone(main, off))
			return 4;
		return delay.getValueInt();
	}

	private static boolean isAnchorOrGlowstone(Item main, Item off) {
		return main == Items.RESPAWN_ANCHOR || off == Items.RESPAWN_ANCHOR
				|| main == Items.GLOWSTONE || off == Items.GLOWSTONE;
	}
}
