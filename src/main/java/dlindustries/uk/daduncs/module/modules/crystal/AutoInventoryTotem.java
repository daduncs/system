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

import dlindustries.uk.daduncs.event.events.MouseUpdateListener;
import dlindustries.uk.daduncs.event.events.PlayerTickListener;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.managers.LowPriorityCoordinator;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.modules.client.ClickGUI;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.mode;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.module.setting.range;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.InventoryUtils;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class AutoInventoryTotem extends Module implements TickListener, PlayerTickListener, MouseUpdateListener {
	public enum Mode {
		Blatant, Random
	}

	private enum State {
		IDLE,
		AWAIT_OPEN_DELAY,
		EQUIP_OFFHAND,
		AWAIT_INTER_CLICK,
		EQUIP_HOTBAR,
		COMPLETED,
		AWAIT_CLOSE
	}

	private final mode<Mode> mode = new mode<>(EncryptedString.of("Mode"), Mode.Random, Mode.class)
			.setDescription(EncryptedString.of("Whether to randomize the toteming pattern or no"));
	private final number delay = new number(EncryptedString.of("Delay"), 0, 20, 1, 1)
			.setDescription(EncryptedString.of("Base delay in ticks before the first swap and between swaps"));
	private final bool hotbar = new bool(EncryptedString.of("Hotbar"), true)
			.setDescription(EncryptedString.of("Puts a totem in your hotbar as well, if enabled (Setting below will work if this is enabled)"));
	private final number totemSlot = new number(EncryptedString.of("Totem Slot"), 1, 9, 9, 1)
			.setDescription(EncryptedString.of("Your preferred totem slot"));
	private final bool autoSwitch = new bool(EncryptedString.of("Auto Switch"), true)
			.setDescription(EncryptedString.of("Switches to the totem slot before opening inventory."));
	private final range switchDelay = new range(EncryptedString.of("Switch Delay"), 1, 50, 1, 1, 4)
			.setDescription(EncryptedString.of("Delay in milliseconds before switching to the totem slot"))
			.setVisibility(autoSwitch::getValue);
	private final TotemSlotSwitch slotSwitch = new TotemSlotSwitch(totemSlot, switchDelay);
	private final bool forceTotem = new bool(EncryptedString.of("Force Totem"), true)
			.setDescription(EncryptedString.of("Puts the totem in the slot, regardless if its space is taken up by something else"));
	private final bool autoOpen = new bool(EncryptedString.of("Auto Open"), false)
			.setDescription(EncryptedString.of("will get you banned on servers with totemguard installed."))
			.setTag(EncryptedString.of("BANNABLE"))
			.setShowDescription(true);
	private final number stayOpenFor = new number(EncryptedString.of("Stay Open For"), 0, 20, 0, 1)
			.setDescription(EncryptedString.of("Base delay in ticks before Auto Open closes the inventory"));
	private final bool additionalDelays = new bool(EncryptedString.of("Additional Delays"), false)
			.setTag(EncryptedString.of("info"))
			.setDescription(EncryptedString.of("turn this on when autototem detection technology gets too advanced"))
			.setShowDescription(true)
			.setDivider(true);
	private final range openJitter = new range(EncryptedString.of("Open Jitter"), -50, 150, 1, -15, 45)
			.setDescription(EncryptedString.of("Random jitter range (ms) added to the reaction delay after opening inventory"))
			.setVisibility(additionalDelays::getValue);
	private final number openKinetic = new number(EncryptedString.of("Open Kinetic"), 0, 2, 0.28, 0.01)
			.setDescription(EncryptedString.of("Extra delay (ms per pixel) based on cursor distance to the first totem slot"))
			.setVisibility(additionalDelays::getValue);
	private final number clickScale = new number(EncryptedString.of("Click Scale"), 0, 2, 0.75, 0.05)
			.setDescription(EncryptedString.of("Multiplier applied to Delay for the wait between offhand and hotbar clicks"))
			.setVisibility(additionalDelays::getValue);
	private final range clickJitter = new range(EncryptedString.of("Click Jitter"), -50, 150, 1, -12, 35)
			.setDescription(EncryptedString.of("Random jitter range (ms) added between the offhand and hotbar clicks"))
			.setVisibility(additionalDelays::getValue);
	private final number clickKinetic = new number(EncryptedString.of("Click Kinetic"), 0, 2, 0.22, 0.01)
			.setDescription(EncryptedString.of("Extra delay (ms per pixel) based on distance between offhand and hotbar totem slots"))
			.setVisibility(additionalDelays::getValue);
	private final number minDelay = new number(EncryptedString.of("Min Delay"), 0, 100, 20, 1)
			.setDescription(EncryptedString.of("Minimum floor (ms) for reaction and inter-click delays"))
			.setVisibility(additionalDelays::getValue);
	private final number closeJitter = new number(EncryptedString.of("Close Jitter"), 0, 100, 15, 1)
			.setDescription(EncryptedString.of("Random extra delay (ms) added before Auto Open closes the inventory"))
			.setVisibility(additionalDelays::getValue);

	private final TotemDelay actionTimer = new TotemDelay();
	private final Random random = new Random();

	private State state = State.IDLE;
	private InventoryScreen activeScreen;
	private InventoryScreen openedScreen;
	private int lastSwappedSlot = -1;
	private int earliestClickTick = -1;
	private int tickStartAge;
	private int sprintStopTick = -1;
	private int screenOpenTick = -1;
	private int lastPacketAge = -1;
	private int managedOpenAge = -1;

	public AutoInventoryTotem() {
		super(EncryptedString.of("Auto Inv Totem"),
				EncryptedString.of("Automatically equips a totem in your offhand and main hand if empty"),
				-1,
				Category.CRYSTAL);
		autoSwitch.setOnChange(enabled -> slotSwitch.reset());
		addSettings(mode, delay, hotbar, totemSlot, autoSwitch, switchDelay, forceTotem, autoOpen, stayOpenFor,
				additionalDelays, openJitter, openKinetic, clickScale, clickJitter, clickKinetic, minDelay, closeJitter);
	}

	@Override
	public void onEnable() {
		TotemSlotSwitch.disableConflicts(this);
		eventManager.add(TickListener.class, this, Integer.MAX_VALUE - 2);
		eventManager.add(PlayerTickListener.class, this);
		eventManager.add(MouseUpdateListener.class, this);
		resetState();
		super.onEnable();
	}

	public boolean isAutoOpenEnabled() {
		return autoOpen.getValue();
	}

	public boolean hasPendingManagedWork(InventoryScreen screen) {
		if (screen == null || mc.player == null || mc.currentScreen != screen
				|| !mc.player.isAlive() || mc.player.isSpectator() || mc.player.isInCreativeMode()
				|| mc.player.currentScreenHandler != screen.getScreenHandler()
				|| !screen.getScreenHandler().getCursorStack().isEmpty()) {
			return false;
		}
		if (screen == activeScreen && state == State.COMPLETED) {
			return false;
		}
		if (InventoryUtils.countItemExceptHotbar(item -> item == Items.TOTEM_OF_UNDYING) <= 0) {
			return false;
		}
		if (mc.player.getOffHandStack().getItem() != Items.TOTEM_OF_UNDYING) {
			return true;
		}
		if (hotbar.getValue()) {
			int targetHotbar = totemSlot.getValueInt() - 1;
			ItemStack hotbarStack = mc.player.getInventory().getStack(targetHotbar);
			return hotbarStack.isEmpty() || (forceTotem.getValue() && hotbarStack.getItem() != Items.TOTEM_OF_UNDYING);
		}
		return false;
	}

	public boolean deferInventoryScreen(net.minecraft.client.gui.screen.Screen screen) {
		return isEnabled() && autoSwitch.getValue() && slotSwitch.deferInventoryScreen(screen);
	}

	@Override
	public void onDisable() {
		eventManager.remove(TickListener.class, this);
		eventManager.remove(PlayerTickListener.class, this);
		eventManager.remove(MouseUpdateListener.class, this);
		resetState();
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		resetState();
	}

	public void onInventoryQueued() {
		if (isEnabled() && autoSwitch.getValue()) slotSwitch.onInventoryQueued();
	}

	@Override
	public void onMouseUpdate() {

		if (!autoSwitch.getValue() || !autoOpen.getValue() || slotSwitch.isManualPending()
				|| UtilitySwapper.isSwapping || LowPriorityCoordinator.isAutoInventoryLocked()
				|| !InventoryUtils.canOpenPlayerInventory() || InventoryUtils.isPlayerInventoryOpenQueued()) return;
		if (needsRefill()) slotSwitch.prepare(false);
		else slotSwitch.reset();
	}

	@Override
	public void onPlayerTick() {

		if (mc.currentScreen instanceof InventoryScreen screen && screen != activeScreen
				&& !UtilitySwapper.isSwapping && !LowPriorityCoordinator.isAutoInventoryLocked()) {
			processInventoryLogic();
		}
	}

	public void afterInventoryTick() {
		if (delay.getValueInt() != 0 || additionalDelays.getValue()
				|| activeScreen == null || mc.currentScreen != activeScreen
				|| state == State.IDLE || state == State.COMPLETED
				|| (state == State.AWAIT_CLOSE && stayOpenFor.getValueInt() != 0)
				|| LowPriorityCoordinator.isManagedScreen(activeScreen)
				|| mc.player == null || mc.player.isSprinting() || mc.player.age <= tickStartAge
				|| mc.interactionManager == null || mc.interactionManager.isBreakingBlock()) return;

		int previousClick = lastPacketAge;
		processInventoryLogic();
		if (lastPacketAge >= 0 && lastPacketAge != previousClick) {
			AntibanbyDaduncs.reserveNextTickInventoryClick();
		}
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.world == null) {
			resetState();
			return;
		}
		tickStartAge = mc.player.age;

		if (UtilitySwapper.isSwapping || LowPriorityCoordinator.isAutoInventoryLocked()) return;

		if (autoSwitch.getValue() && slotSwitch.tickManual()) return;
		if (InventoryUtils.isPlayerInventoryOpenQueued()) {
			if (!AntibanbyDaduncs.hasPendingInventoryKey()) {
				AntibanbyDaduncs.reserveInventoryOpen();
			}
		}

		if (autoOpen.getValue() && shouldOpenScreen()) {
			if (autoSwitch.getValue()) slotSwitch.prepare(false);
			if (mc.player.isUsingItem() || mc.player.isSneaking() || hasActiveMovementInput()) {
				return;
			}
			if (mc.interactionManager != null && mc.interactionManager.isBreakingBlock()) {
				if (!AntibanbyDaduncs.isDiggingSent() && AntibanbyDaduncs.canInventoryActionNow()) {
					mc.interactionManager.cancelBlockBreaking();
				}
				return;
			}
			if (mc.player.isSprinting()) {
				mc.player.setSprinting(false);
				sprintStopTick = mc.player.age;
				return;
			}
			if (mc.player.age <= sprintStopTick) {
				return;
			}
			if (autoSwitch.getValue() && !slotSwitch.trySwitch()) return;
			slotSwitch.reset();
			var screen = new InventoryScreen(mc.player);
			mc.setScreen(screen);
			if (mc.currentScreen != screen) return;
			openedScreen = activeScreen = screen;
			screenOpenTick = tickStartAge;
			earliestClickTick = -1;
			state = State.AWAIT_OPEN_DELAY;
			startOpenDelay(-1);
			lastSwappedSlot = -1;
			return;
		}

		slotSwitch.reset();
		processInventoryLogic();
	}

	private boolean hasActiveMovementInput() {
		if (mc.player == null || mc.player.input == null || mc.player.input.playerInput == null) return false;
		var pi = mc.player.input.playerInput;
		return pi.forward() || pi.backward() || pi.left() || pi.right() || pi.jump() || pi.sneak() || pi.sprint();
	}

	private void processInventoryLogic() {
		if (mc.player == null || mc.world == null || mc.interactionManager == null
				|| !mc.player.isAlive() || mc.player.isSpectator() || mc.player.isInCreativeMode()
				|| mc.getOverlay() != null || !mc.isWindowFocused()) {
			resetState();
			return;
		}

		if (!(mc.currentScreen instanceof InventoryScreen screen)
				|| mc.player.currentScreenHandler != screen.getScreenHandler()) {
			if (activeScreen != null) resetState();
			return;
		}
		if (screen != activeScreen) {
			resetState();
			activeScreen = screen;
			screenOpenTick = tickStartAge;
			if (LowPriorityCoordinator.isManagedScreen(screen)) {
				managedOpenAge = tickStartAge;
			}
		}

		if (UtilitySwapper.isSwapping || LowPriorityCoordinator.isAutoInventoryLocked()) return;
		if (!screen.getScreenHandler().getCursorStack().isEmpty()) return;

		if (mc.player.age < earliestClickTick || mc.player.age <= sprintStopTick) return;

		if (state == State.IDLE) {
			if (mc.player.isSprinting()) {
				stopSprintBeforeClick();
			}
			state = State.AWAIT_OPEN_DELAY;
			boolean needsOffhand = mc.player.getOffHandStack().getItem() != Items.TOTEM_OF_UNDYING;
			int candidateSlot = -1;
			if (needsOffhand) {
				candidateSlot = getBestTotemSlot(-1, 4, 0);
			} else if (hotbar.getValue()) {
				int targetHotbar = totemSlot.getValueInt() - 1;
				ItemStack hotbarStack = mc.player.getInventory().getStack(targetHotbar);
				boolean needsHotbar = hotbarStack.isEmpty() || (forceTotem.getValue() && hotbarStack.getItem() != Items.TOTEM_OF_UNDYING);
				if (needsHotbar) {
					candidateSlot = getBestTotemSlot(-1, 4, 0);
				}
			}
			startOpenDelay(candidateSlot);
			lastSwappedSlot = -1;
			return;
		}

		if (state == State.AWAIT_OPEN_DELAY) {
			if (mc.player.isSprinting()) {
				stopSprintBeforeClick();
				return;
			}
			if (actionTimer.ready(mc.player.age, System.nanoTime())) {
				state = State.EQUIP_OFFHAND;
			} else {
				return;
			}
		}

		if (state == State.EQUIP_OFFHAND) {
			if (mc.player.isSprinting()) {
				stopSprintBeforeClick();
				return;
			}
			if (mc.player.isSneaking() || mc.player.isUsingItem() || hasActiveMovementInput()) {
				return;
			}
			if (mc.interactionManager.isBreakingBlock()) {
				if (!AntibanbyDaduncs.isDiggingSent() && AntibanbyDaduncs.canInventoryActionNow()) {
					mc.interactionManager.cancelBlockBreaking();
				}
				return;
			}

			if (!AntibanbyDaduncs.canClickSlotNow()
					|| mc.player.age <= lastPacketAge
					|| mc.player.age <= screenOpenTick
					|| mc.player.age <= sprintStopTick) {
				return;
			}
			if (LowPriorityCoordinator.isManagedScreen(screen) && mc.player.age <= managedOpenAge) {
				return;
			}

			boolean needsOffhand = mc.player.getOffHandStack().getItem() != Items.TOTEM_OF_UNDYING;
			if (needsOffhand) {
				int slot = getBestTotemSlot(-1, 4, 0);
				if (slot != -1) {
					if (!InventoryUtils.swapInventorySlot(screen, slot, 40)) return;
					lastPacketAge = mc.player.age;
					lastSwappedSlot = slot;

					int nextSlot = -1;
					if (hotbar.getValue()) {
						int targetHotbar = totemSlot.getValueInt() - 1;
						ItemStack hotbarStack = mc.player.getInventory().getStack(targetHotbar);
						boolean needsHotbar = hotbarStack.isEmpty() || (forceTotem.getValue() && hotbarStack.getItem() != Items.TOTEM_OF_UNDYING);
						if (needsHotbar) {
							nextSlot = findTotemSlotFromSlot(lastSwappedSlot);
						}
					}
					if (nextSlot == -1) {
						finishSwaps(screen);
						return;
					}
					if (additionalDelays.getValue()) {
						actionTimer.startMillis(System.nanoTime(), clickDelay(lastSwappedSlot, nextSlot));
					} else {
						actionTimer.startTicks(mc.player.age, delay.getValueInt());
					}
					state = State.AWAIT_INTER_CLICK;
					return;
				}
			}
			state = State.EQUIP_HOTBAR;
		}

		if (state == State.AWAIT_INTER_CLICK) {
			if (actionTimer.ready(mc.player.age, System.nanoTime())) {
				state = State.EQUIP_HOTBAR;
			} else {
				return;
			}
		}

		if (state == State.EQUIP_HOTBAR) {
			if (mc.player.isSprinting()) {
				stopSprintBeforeClick();
				return;
			}
			if (mc.player.isSneaking() || mc.player.isUsingItem() || hasActiveMovementInput()) {
				return;
			}
			if (mc.interactionManager.isBreakingBlock()) {
				if (!AntibanbyDaduncs.isDiggingSent() && AntibanbyDaduncs.canInventoryActionNow()) {
					mc.interactionManager.cancelBlockBreaking();
				}
				return;
			}

			if (!AntibanbyDaduncs.canClickSlotNow()
					|| mc.player.age <= lastPacketAge
					|| mc.player.age <= screenOpenTick
					|| mc.player.age <= sprintStopTick) {
				return;
			}
			if (LowPriorityCoordinator.isManagedScreen(screen) && mc.player.age <= managedOpenAge) {
				return;
			}

			if (hotbar.getValue()) {
				int targetHotbar = totemSlot.getValueInt() - 1;
				ItemStack hotbarStack = mc.player.getInventory().getStack(targetHotbar);
				boolean needsHotbar = hotbarStack.isEmpty() || (forceTotem.getValue() && hotbarStack.getItem() != Items.TOTEM_OF_UNDYING);

				if (needsHotbar) {
					int slot = findTotemSlotFromSlot(lastSwappedSlot);
					if (slot != -1) {
						if (!InventoryUtils.swapInventorySlot(screen, slot, targetHotbar)) return;
						lastPacketAge = mc.player.age;
						lastSwappedSlot = slot;
					}
				}
			}

			finishSwaps(screen);
			return;
		}

		if (state == State.AWAIT_CLOSE) {
			if (actionTimer.ready(mc.player.age, System.nanoTime())) {
				if (screen == openedScreen && autoOpen.getValue()) {
					if (!AntibanbyDaduncs.canInventoryActionNow()
							|| mc.player.age <= lastPacketAge
							|| mc.player.age <= screenOpenTick
							|| mc.player.age <= sprintStopTick) {
						return;
					}
					mc.player.closeHandledScreen();
				}
				resetState();
			}
		}
	}

	private void finishSwaps(InventoryScreen screen) {
		state = State.COMPLETED;
		if (!autoOpen.getValue() || screen != openedScreen) return;
		state = State.AWAIT_CLOSE;
		if (additionalDelays.getValue()) {
			actionTimer.startMillis(System.nanoTime(), stayOpenDelay());
		} else {
			actionTimer.startTicks(mc.player.age, stayOpenFor.getValueInt());
		}
	}

	private void stopSprintBeforeClick() {
		mc.player.setSprinting(false);
		sprintStopTick = mc.player.age;
		earliestClickTick = mc.player.age + 1;
	}

	private int getBestTotemSlot(int excludeSlot, int cursorCol, int cursorRow) {
		if (mc.player == null) return -1;
		PlayerInventory inv = mc.player.getInventory();

		if (mode.isMode(Mode.Blatant)) {
			for (int i = 9; i < 36; i++) {
				if (i == excludeSlot) continue;
				if (inv.getStack(i).getItem() == Items.TOTEM_OF_UNDYING) {
					return i;
				}
			}
			return -1;
		}

		List<Integer> availableSlots = new ArrayList<>();
		for (int i = 9; i < 36; i++) {
			if (i == excludeSlot) continue;
			if (inv.getStack(i).getItem() == Items.TOTEM_OF_UNDYING) {
				availableSlots.add(i);
			}
		}
		if (availableSlots.isEmpty()) return -1;
		if (availableSlots.size() == 1) return availableSlots.get(0);

		int totalWeight = 0;
		int[] weights = new int[availableSlots.size()];
		for (int i = 0; i < availableSlots.size(); i++) {
			int slot = availableSlots.get(i);
			double dist = getDistanceToCursor(slot, cursorCol, cursorRow);
			int weight = Math.max(2, (int) Math.round(140.0 / (10.0 + dist)));
			weights[i] = weight;
			totalWeight += weight;
		}

		int pick = random.nextInt(totalWeight);
		int cumulative = 0;
		for (int i = 0; i < availableSlots.size(); i++) {
			cumulative += weights[i];
			if (pick < cumulative) {
				return availableSlots.get(i);
			}
		}

		return availableSlots.get(random.nextInt(availableSlots.size()));
	}

	private int findTotemSlotFromSlot(int fromSlot) {
		if (fromSlot < 9 || fromSlot >= 36) {
			return getBestTotemSlot(-1, 4, 0);
		}
		int col = (fromSlot - 9) % 9;
		int row = (fromSlot - 9) / 9;
		return getBestTotemSlot(fromSlot, col, row);
	}

	private double getDistanceToCursor(int slot, int cursorCol, int cursorRow) {
		if (slot < 9 || slot >= 36) return 30.0;
		int slotCol = (slot - 9) % 9;
		int slotRow = (slot - 9) / 9;
		double deltaX = (slotCol - cursorCol) * 18.0;
		double deltaY;
		if (cursorRow == 0 && cursorCol == 4) {
			deltaY = (slotRow * 18.0) + 9.0;
		} else {
			deltaY = (slotRow - cursorRow) * 18.0;
		}
		return Math.sqrt(deltaX * deltaX + deltaY * deltaY);
	}

	private double slotDist(int slot1, int slot2) {
		if (slot1 < 9 || slot1 >= 36 || slot2 < 9 || slot2 >= 36) return 18.0;
		int c1 = (slot1 - 9) % 9;
		int r1 = (slot1 - 9) / 9;
		int c2 = (slot2 - 9) % 9;
		int r2 = (slot2 - 9) / 9;
		double dx = (c2 - c1) * 18.0;
		double dy = (r2 - r1) * 18.0;
		return Math.sqrt(dx * dx + dy * dy);
	}

	private long sampleJitter(long min, long max, double gaussRatio, double expRatio, double shiftRatio) {
		long low = Math.min(min, max);
		long high = Math.max(min, max);
		long span = high - low;
		if (span == 0L) return low;

		double gaussian = random.nextGaussian() * (span * gaussRatio);
		double exponential = -(span * expRatio) * Math.log(1.0 - Math.min(0.98, random.nextDouble()));
		double shift = low + span * shiftRatio;
		long jitter = Math.round(gaussian + exponential + shift);
		return Math.max(low, Math.min(high, jitter));
	}

	private void startOpenDelay(int targetSlot) {
		if (additionalDelays.getValue()) {
			actionTimer.startMillis(System.nanoTime(), reactionDelay(targetSlot));
		} else {
			actionTimer.startTicks(tickStartAge, delay.getValueInt());
		}
	}

	private long reactionDelay(int targetSlot) {
		if (delay.getValueLong() == 0) return 0L;
		long userDelayMs = delay.getValueLong() * 50L;

		long jitter = sampleJitter(openJitter.getMinLong(), openJitter.getMaxLong(), 11.0 / 60.0, 8.0 / 60.0, 10.0 / 60.0);

		if (ClickGUI.randomisedTiming.getValue()) {
			double maxVariance = ClickGUI.variance.getValue();
			jitter += (long) ((random.nextDouble() * 2.0 - 1.0) * (maxVariance * 0.35));
		}

		double distance = targetSlot != -1 ? getDistanceToCursor(targetSlot, 4, 0) : 10.0;
		long kineticDelay = Math.round(distance * openKinetic.getValue());

		return Math.max(minDelay.getValueLong(), userDelayMs + jitter + kineticDelay);
	}

	private long clickDelay(int fromSlot, int toSlot) {
		if (delay.getValueLong() == 0) return 0L;
		long userDelayMs = delay.getValueLong() * 50L;

		long baseline = (long) (userDelayMs * clickScale.getValue());
		long jitter = sampleJitter(clickJitter.getMinLong(), clickJitter.getMaxLong(), 9.0 / 47.0, 6.0 / 47.0, 8.0 / 47.0);

		if (ClickGUI.randomisedTiming.getValue()) {
			double maxVariance = ClickGUI.variance.getValue();
			jitter += (long) ((random.nextDouble() * 2.0 - 1.0) * (maxVariance * 0.3));
		}

		double transitionDist = (fromSlot != -1 && toSlot != -1) ? slotDist(fromSlot, toSlot) : 18.0;
		long kineticDelay = Math.round(transitionDist * clickKinetic.getValue());

		return Math.max(minDelay.getValueLong(), baseline + jitter + kineticDelay);
	}

	private long stayOpenDelay() {
		if (stayOpenFor.getValueLong() == 0) return 0L;
		long userStayMs = stayOpenFor.getValueLong() * 50L;

		double jitterScale = closeJitter.getValue();
		long jitter = jitterScale > 0.0 ? Math.round(Math.abs(random.nextGaussian() * jitterScale)) : 0L;
		return Math.max(0L, userStayMs + jitter);
	}

	public boolean shouldOpenScreen() {
		if (!InventoryUtils.canOpenPlayerInventory() || AntibanbyDaduncs.isInventoryOpenReserved()
				|| !AntibanbyDaduncs.canInventoryActionNow()) return false;
		return needsRefill();
	}

	private boolean needsRefill() {
		int targetHotbar = totemSlot.getValueInt() - 1;
		boolean offhandMissing = mc.player.getOffHandStack().getItem() != Items.TOTEM_OF_UNDYING;
		ItemStack stack = mc.player.getInventory().getStack(targetHotbar);
		boolean hotbarMissing = hotbar.getValue() && (stack.isEmpty() || (forceTotem.getValue() && !stack.isOf(Items.TOTEM_OF_UNDYING)));

		return (offhandMissing || hotbarMissing) &&
				InventoryUtils.countItemExceptHotbar(item -> item == Items.TOTEM_OF_UNDYING) > 0;
	}

	public boolean shouldCloseScreen() {
		if (mc.player == null) return false;
		if (hotbar.getValue()) {
			return mc.player.getInventory().getStack(totemSlot.getValueInt() - 1).getItem() == Items.TOTEM_OF_UNDYING &&
					mc.player.getOffHandStack().getItem() == Items.TOTEM_OF_UNDYING;
		} else {
			return mc.player.getOffHandStack().getItem() == Items.TOTEM_OF_UNDYING;
		}
	}

	private void resetState() {
		slotSwitch.reset();
		activeScreen = null;
		openedScreen = null;
		earliestClickTick = -1;
		sprintStopTick = -1;
		screenOpenTick = -1;
		lastPacketAge = -1;
		managedOpenAge = -1;
		state = State.IDLE;
		lastSwappedSlot = -1;
	}
}
