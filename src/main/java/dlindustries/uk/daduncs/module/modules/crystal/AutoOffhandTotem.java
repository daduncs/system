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

import dlindustries.uk.daduncs.event.events.PacketReceiveListener;
import dlindustries.uk.daduncs.event.events.PacketSendListener;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.mixin.ClientPlayerInteractionManagerAccessor;
import dlindustries.uk.daduncs.mixin.KeyBindingAccessor;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.InventoryUtils;
import dlindustries.uk.daduncs.utils.Utils;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.s2c.play.InventoryS2CPacket;
import net.minecraft.network.packet.s2c.play.ScreenHandlerSlotUpdateS2CPacket;

public final class AutoOffhandTotem extends Module implements TickListener, PacketSendListener, PacketReceiveListener {
	private enum State {
		IDLE,
		AWAIT_SWAP,
		AWAIT_SWAP_CONFIRM,
		AWAIT_SWAP_BACK
	}

	private final bool specificSlot = new bool(EncryptedString.of("Specific Slot"), false)
			.setDescription(EncryptedString.of("Only trigger on the configured Totem Slot instead of any hotbar slot holding a totem"));
	private final number totemSlot = new number(EncryptedString.of("Totem Slot"), 1, 9, 9, 1)
			.setDescription(EncryptedString.of("Your dedicated totem hotbar slot (1-9)"))
			.setVisibility(specificSlot::getValue);
	private final bool onlyEmptyOffhand = new bool(EncryptedString.of("Only Empty Offhand"), false)
			.setDescription(EncryptedString.of("Only offhand a totem when your offhand is empty"));
	private final number delay = new number(EncryptedString.of("Delay"), 0, 10, 0, 1)
			.setDescription(EncryptedString.of("Ticks to wait after selecting the totem slot before swapping to offhand"));
	private final bool swapBack = new bool(EncryptedString.of("Swap Back"), false)
			.setDescription(EncryptedString.of("Switches back to your previous hotbar slot on a later tick after offhanding"));
	private final number swapBackDelay = new number(EncryptedString.of("Swap Back Delay"), 1, 10, 1, 1)
			.setDescription(EncryptedString.of("Ticks to wait after offhanding before returning to the previous slot"))
			.setVisibility(swapBack::getValue);

	private State state = State.IDLE;
	private int targetSlot = -1;
	private int previousSlot = -1;
	private int waitTicks = 0;
	private boolean queuedSwapKey = false;

	private volatile boolean awaitingServerSync = false;
	private volatile boolean serverSlotReplySeen = false;
	private volatile int inFlightSlot = -1;
	private long inFlightUntilMs = 0L;

	public AutoOffhandTotem() {
		super(EncryptedString.of("Auto Offhand Totem"),
				EncryptedString.of("Automatically offhands a hotbar totem when you press its hotbar key"),
				-1,
				Category.CRYSTAL);
		addSettings(specificSlot, totemSlot, onlyEmptyOffhand, delay, swapBack, swapBackDelay);
	}

	@Override
	public void onEnable() {
		clearInFlight();
		resetState(false);

		eventManager.add(TickListener.class, this, Integer.MAX_VALUE - 1);
		eventManager.add(PacketSendListener.class, this);
		eventManager.add(PacketReceiveListener.class, this);
		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(TickListener.class, this);
		eventManager.remove(PacketSendListener.class, this);
		eventManager.remove(PacketReceiveListener.class, this);
		clearInFlight();
		resetState(true);
		super.onDisable();
	}

	public boolean isBusy() {
		return state != State.IDLE || queuedSwapKey || awaitingServerSync;
	}

	@Override
	public void onPlayerChanged() {
		clearInFlight();
		resetState(true);
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.world == null || mc.interactionManager == null || mc.getNetworkHandler() == null) {
			clearInFlight();
			resetState(true);
			return;
		}

		updateInFlightSync();

		if (!mc.player.isAlive() || mc.player.isSpectator()
				|| mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused()) {
			resetState(true);
			return;
		}

		if (UtilitySwapper.isSwapping) {
			resetState(true);
			return;
		}

		if (mc.player.isInCreativeMode()
				&& (mc.options.saveToolbarActivatorKey.isPressed() || mc.options.loadToolbarActivatorKey.isPressed())) {
			resetState(true);
			return;
		}

		if (AntibanbyDaduncs.isInventoryOpenReserved()
				|| InventoryUtils.isPlayerInventoryOpenQueued()
				|| ((KeyBindingAccessor) mc.options.inventoryKey).getTimesPressed() > 0) {
			resetState(true);
			return;
		}

		int pressedHotbarSlot = findLastPressedHotbarSlot();

		int swapPresses = ((KeyBindingAccessor) mc.options.swapHandsKey).getTimesPressed();
		if (swapPresses > (queuedSwapKey ? 1 : 0)) {
			resetState(true);
			return;
		}

		if (state == State.AWAIT_SWAP_CONFIRM) {
			if ((pressedHotbarSlot != -1 && pressedHotbarSlot != targetSlot)
					|| mc.player.getInventory().getSelectedSlot() != targetSlot
					|| !shouldOffhandSlot(targetSlot)) {
				resetState(true);
				if (pressedHotbarSlot == -1) return;
			} else {
				if (queuedSwapKey && ((KeyBindingAccessor) mc.options.swapHandsKey).getTimesPressed() > 0) {
					if (!ensureSlotSynced(targetSlot)) {
						unqueueSwapKey();
						state = State.AWAIT_SWAP;
						return;
					}
					AntibanbyDaduncs.reserveInventoryKeys(true,
							((KeyBindingAccessor) mc.options.dropKey).getTimesPressed() > 0);
					return;
				}
				resetState(false);
			}
		}

		if (pressedHotbarSlot != -1) {
			if (state == State.AWAIT_SWAP_BACK || (state == State.AWAIT_SWAP && pressedHotbarSlot != targetSlot)) {
				resetState(true);
			}

			if (state == State.IDLE && !awaitingServerSync
					&& isConfiguredTotemSlot(pressedHotbarSlot) && shouldOffhandSlot(pressedHotbarSlot)) {
				int currentSelected = mc.player.getInventory().getSelectedSlot();
				int lastSynced = ((ClientPlayerInteractionManagerAccessor) mc.interactionManager).getLastSelectedSlot();

				previousSlot = currentSelected;
				targetSlot = pressedHotbarSlot;
				waitTicks = delay.getValueInt();
				state = State.AWAIT_SWAP;

				if (currentSelected != targetSlot || lastSynced != targetSlot) {
					if (AntibanbyDaduncs.canSwapSlotNow() && !AntibanbyDaduncs.isSlotPending()) {
						consumeHotbarPressesUpTo(targetSlot);
						if (!InventoryUtils.setInvSlot(targetSlot)) {
							return;
						}
					} else {

						return;
					}
				} else {
					consumeHotbarPressesUpTo(targetSlot);
				}

				if (waitTicks <= 0 && ensureSlotSynced(targetSlot)) {
					tryQueueSwapHands();
				}
				return;
			}
		}

		if (state == State.AWAIT_SWAP) {
			if (mc.player.getInventory().getSelectedSlot() != targetSlot) {
				resetState(true);
				return;
			}
			if (awaitingServerSync || !shouldOffhandSlot(targetSlot)) {
				resetState(true);
				return;
			}
			if (waitTicks > 0) {
				waitTicks--;
				if (waitTicks > 0) return;
			}
			if (!ensureSlotSynced(targetSlot)) {
				return;
			}
			tryQueueSwapHands();
			return;
		}

		if (state == State.AWAIT_SWAP_BACK) {
			if (mc.player.getInventory().getSelectedSlot() != targetSlot) {
				resetState(false);
				return;
			}
			if (waitTicks > 0) {
				waitTicks--;
				if (waitTicks > 0) return;
			}
			if (previousSlot < 0 || previousSlot > 8 || previousSlot == targetSlot) {
				resetState(false);
				return;
			}
			if (mc.player.isUsingItem() || !AntibanbyDaduncs.canSwapSlotNow() || AntibanbyDaduncs.isSlotPending()) {
				return;
			}
			if (InventoryUtils.setInvSlot(previousSlot)) {
				resetState(false);
			}
		}
	}

	@Override
	public void onPacketSend(PacketSendEvent event) {
		if (!(event.packet instanceof PlayerActionC2SPacket action)
				|| action.getAction() != PlayerActionC2SPacket.Action.SWAP_ITEM_WITH_OFFHAND) {
			return;
		}
		if (state != State.AWAIT_SWAP_CONFIRM) return;

		queuedSwapKey = false;
		awaitingServerSync = true;
		serverSlotReplySeen = false;
		inFlightSlot = targetSlot;
		inFlightUntilMs = java.lang.System.currentTimeMillis() + computeInFlightTimeoutMs();

		if (swapBack.getValue() && previousSlot >= 0 && previousSlot <= 8 && previousSlot != targetSlot) {
			waitTicks = Math.max(1, swapBackDelay.getValueInt());
			state = State.AWAIT_SWAP_BACK;
		} else {
			state = State.IDLE;
			targetSlot = -1;
			previousSlot = -1;
			waitTicks = 0;
		}
	}

	@Override
	public void onPacketReceive(PacketReceiveEvent event) {
		if (!awaitingServerSync) return;
		if (event.packet instanceof ScreenHandlerSlotUpdateS2CPacket slotPacket) {
			if (slotPacket.getSyncId() == 0) {
				int slot = slotPacket.getSlot();
				int tracked = inFlightSlot;
				if (slot == 45 || (tracked >= 0 && slot == 36 + tracked)) {
					serverSlotReplySeen = true;
				}
			}
		} else if (event.packet instanceof InventoryS2CPacket invPacket) {
			if (invPacket.syncId() == 0) {
				serverSlotReplySeen = true;
			}
		}
	}

	private void updateInFlightSync() {
		if (!awaitingServerSync) return;
		int tracked = inFlightSlot;
		boolean stacksUpdated = mc.player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)
				|| (tracked >= 0 && tracked < 9
					&& !mc.player.getInventory().getStack(tracked).isOf(Items.TOTEM_OF_UNDYING));
		if (serverSlotReplySeen || stacksUpdated || java.lang.System.currentTimeMillis() >= inFlightUntilMs) {
			clearInFlight();
		}
	}

	private long computeInFlightTimeoutMs() {
		long pingMs = mc.player != null ? Math.max(0L, Utils.getPing(mc.player)) : 0L;
		return Math.min(500L, Math.max(150L, pingMs + 100L));
	}

	private int findLastPressedHotbarSlot() {
		if (mc.options == null || mc.options.hotbarKeys == null) return -1;
		for (int i = Math.min(8, mc.options.hotbarKeys.length - 1); i >= 0; i--) {
			if (((KeyBindingAccessor) mc.options.hotbarKeys[i]).getTimesPressed() > 0) {
				return i;
			}
		}
		return -1;
	}

	private void consumeHotbarPressesUpTo(int slot) {
		if (mc.options == null || mc.options.hotbarKeys == null) return;
		for (int i = 0; i < slot && i < mc.options.hotbarKeys.length; i++) {
			while (mc.options.hotbarKeys[i].wasPressed()) {

			}
		}
		if (slot >= 0 && slot < mc.options.hotbarKeys.length) {
			while (mc.options.hotbarKeys[slot].wasPressed()) {

			}
		}
	}

	private boolean isConfiguredTotemSlot(int slot) {
		if (slot < 0 || slot > 8) return false;
		return !specificSlot.getValue() || slot == totemSlot.getValueInt() - 1;
	}

	private boolean shouldOffhandSlot(int slot) {
		if (mc.player == null || slot < 0 || slot > 8) return false;
		if (!mc.player.getInventory().getStack(slot).isOf(Items.TOTEM_OF_UNDYING)) return false;
		return isOffhandEligible(mc.player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING),
				mc.player.getOffHandStack().isEmpty(),
				onlyEmptyOffhand.getValue());
	}

	public static boolean isOffhandEligible(boolean offhandIsTotem, boolean offhandIsEmpty, boolean requireEmptyOffhand) {
		if (offhandIsTotem) return false;
		return !requireEmptyOffhand || offhandIsEmpty;
	}

	private boolean ensureSlotSynced(int slot) {
		if (mc.player == null || mc.interactionManager == null) return false;
		if (mc.player.getInventory().getSelectedSlot() != slot) return false;
		var accessor = (ClientPlayerInteractionManagerAccessor) mc.interactionManager;
		if (accessor.getLastSelectedSlot() == slot) {
			return !AntibanbyDaduncs.isSlotPending();
		}
		if (!AntibanbyDaduncs.canSwapSlotNow() || AntibanbyDaduncs.isSlotPending()) {
			return false;
		}
		return InventoryUtils.setInvSlot(slot)
				&& accessor.getLastSelectedSlot() == slot
				&& !AntibanbyDaduncs.isSlotPending();
	}

	private void tryQueueSwapHands() {
		if (mc.player == null || mc.options == null) return;
		if (!AntibanbyDaduncs.canSwapHandsNow() || AntibanbyDaduncs.hasPendingInventoryKey()) {
			return;
		}
		if (AntibanbyDaduncs.isInventoryOpenReserved() || AntibanbyDaduncs.isSlotPending()) {
			return;
		}
		KeyBindingAccessor swapKey = (KeyBindingAccessor) mc.options.swapHandsKey;
		swapKey.setTimesPressed(swapKey.getTimesPressed() + 1);
		AntibanbyDaduncs.reserveInventoryKeys(true,
				((KeyBindingAccessor) mc.options.dropKey).getTimesPressed() > 0);
		queuedSwapKey = true;
		state = State.AWAIT_SWAP_CONFIRM;
	}

	private void unqueueSwapKey() {
		if (!queuedSwapKey) return;
		queuedSwapKey = false;
		if (mc.options != null && mc.options.swapHandsKey != null) {
			KeyBindingAccessor swapKey = (KeyBindingAccessor) mc.options.swapHandsKey;
			int current = swapKey.getTimesPressed();
			if (current > 0) {
				swapKey.setTimesPressed(current - 1);
			}
			boolean dropPending = mc.options.dropKey != null
					&& ((KeyBindingAccessor) mc.options.dropKey).getTimesPressed() > 0;
			AntibanbyDaduncs.reserveInventoryKeys(swapKey.getTimesPressed() > 0, dropPending);
		}
	}

	private void clearInFlight() {
		awaitingServerSync = false;
		serverSlotReplySeen = false;
		inFlightSlot = -1;
		inFlightUntilMs = 0L;
	}

	private void resetState(boolean unqueueKey) {
		if (unqueueKey) {
			unqueueSwapKey();
		} else {
			queuedSwapKey = false;
		}
		state = State.IDLE;
		targetSlot = -1;
		previousSlot = -1;
		waitTicks = 0;
	}
}
