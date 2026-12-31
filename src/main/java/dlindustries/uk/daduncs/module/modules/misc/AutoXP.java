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

import dlindustries.uk.daduncs.event.events.ItemUseListener;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.imixin.IKeyBinding;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.managers.InputContext;
import dlindustries.uk.daduncs.mixin.KeyBindingAccessor;
import dlindustries.uk.daduncs.mixin.MinecraftClientAccessor;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.MathUtils;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import net.minecraft.util.ActionResult;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;

public final class AutoXP extends Module implements TickListener, ItemUseListener {
	private final number delay = new number(EncryptedString.of("Delay"), 0, 20, 0, 1);
	private final number chance = new number(EncryptedString.of("Chance"), 0, 100, 100, 1)
			.setDescription(EncryptedString.of("Randomization"));
	private int clock;
	private boolean allowQueuedUse;
	private boolean waitingForRetry;

	public AutoXP() {
		super(EncryptedString.of("Auto XP"),
				EncryptedString.of("Automatically throws XP bottles for you"),
				-1,
				Category.MISC);
		addSettings(delay, chance);
	}

	@Override
	public void onEnable() {
		eventManager.add(TickListener.class, this);
		eventManager.add(ItemUseListener.class, this);

		clock = 0;
		waitingForRetry = false;
		super.onEnable();
	}

	@Override
	public void onDisable() {
		waitingForRetry = false;
		eventManager.remove(TickListener.class, this);
		eventManager.remove(ItemUseListener.class, this);
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		clock = 0;
		waitingForRetry = false;
	}

	public boolean isBusy() {
		return canUseInGame() && mc.player.getMainHandStack().getItem() == Items.EXPERIENCE_BOTTLE && holdingUse();
	}

	private boolean canUseInGame() {
		return mc != null && mc.player != null && mc.world != null
				&& mc.player.isAlive() && !mc.player.isDead() && !mc.player.isSpectator()
				&& mc.currentScreen == null && mc.getOverlay() == null && mc.isWindowFocused();
	}

	private boolean holdingUse() {
		return mc.options != null && ((IKeyBinding) mc.options.useKey).isActuallyPressed();
	}

	@Override
	public void onTick() {
		allowQueuedUse = false;
		// Changing slots during one hold doesn't end the previous click's cooldown.
		if (waitingForRetry && (!canUseInGame() || !holdingUse()
				|| ((MinecraftClientAccessor) mc).getItemUseCooldown() <= 0)) waitingForRetry = false;
	}

	public static AutoXP active() {
		var system = dlindustries.uk.daduncs.System.INSTANCE;
		if (system == null || system.getModuleManager() == null) return null;
		var xp = system.getModuleManager().getModule(AutoXP.class);
		return xp != null && xp.isEnabled() ? xp : null;
	}

	// Vanilla starts the cooldown even if both hands pass or are empty.
	public void onUseCooldownStarted() {
		if (canUseInGame() && holdingUse() && mc.player.getMainHandStack().getItem() != Items.EXPERIENCE_BOTTLE)
			waitingForRetry = true;
	}

	// Number keys and attacks precede Use. Only the last pending input
	// can spend a delay tick or roll the chance for this bottle.
	public void tryThrow(int firstUncheckedSlot) {
		if (mc.player == null || mc.world == null || mc.currentScreen != null || mc.getOverlay() != null
				|| !mc.isWindowFocused() || !mc.player.isAlive() || mc.player.isDead() || mc.player.isSpectator())
			return;

		if (SilentRot.on())
			return;

		if (mc.player.getMainHandStack().getItem() != Items.EXPERIENCE_BOTTLE)
			return;

		if (!holdingUse())
			return;

		if (InputContext.hasQueuedAttack()) return;
		// Vanilla checks each slot once in order. Remaining presses on
		// slots already visited belong to the next tick.
		var keys = mc.options.hotbarKeys;
		for (int i = firstUncheckedSlot; i < keys.length; i++) {
			if (((KeyBindingAccessor) keys[i]).getTimesPressed() > 0) return;
		}

		if (clock != 0) {
			clock--;
			return;
		}
		if (mc.player.isUsingItem() || MathUtils.randomInt(1, 100) > chance.getValueInt()) return;

		// Vanilla handles the held retry or an earlier deliberate retap.
		if (waitingForRetry || ((KeyBindingAccessor) mc.options.useKey).getTimesPressed() > 0) {
			allowQueuedUse = true;
			return;
		}
		if (!AntibanbyDaduncs.isSlotPending() && AntibanbyDaduncs.canUseItemNow(Hand.MAIN_HAND)
				&& dlindustries.uk.daduncs.utils.WorldUtils.useItem(mc.player, Hand.MAIN_HAND)) {
			clock = delay.getValueInt();
		}
	}

	public static void onTargetUsed(Hand hand, ActionResult result) {
		if (!result.isAccepted() || (hand != Hand.MAIN_HAND && !InputContext.isVanillaUse())) return;
		var xp = active();
		if (xp != null && xp.canUseInGame() && xp.holdingUse()
				&& (InputContext.isVanillaUse() || xp.mc.player.getMainHandStack().getItem() == Items.EXPERIENCE_BOTTLE)) {
			xp.waitingForRetry = true;
			// Minecraft can drain two real presses in one tick. After a
			// consumed target, let the next queued press reach it as well.
			if (InputContext.isVanillaUse() && ((KeyBindingAccessor) xp.mc.options.useKey).getTimesPressed() > 0)
				xp.allowQueuedUse = true;
		}
	}

	public void onBottleUsed() {
		waitingForRetry = false;
		if (holdingUse()) clock = delay.getValueInt();
	}

	@Override
	public void onItemUse(ItemUseEvent event) {
		if (mc.player == null)
			return;
		if (!InputContext.isModuleUse()
				&& mc.player.getMainHandStack().isOf(Items.EXPERIENCE_BOTTLE) && holdingUse()) {
			if (!allowQueuedUse) event.cancel();
			allowQueuedUse = false;
		}
	}

}
