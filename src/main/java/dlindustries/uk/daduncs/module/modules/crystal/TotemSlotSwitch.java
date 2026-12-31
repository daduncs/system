package dlindustries.uk.daduncs.module.modules.crystal;

import dlindustries.uk.daduncs.gui.Notice;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.mixin.ClientPlayerInteractionManagerAccessor;
import dlindustries.uk.daduncs.mixin.KeyBindingAccessor;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.module.setting.range;
import dlindustries.uk.daduncs.utils.InventoryUtils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;

import java.util.concurrent.ThreadLocalRandom;

final class TotemSlotSwitch {
	private final MinecraftClient mc = MinecraftClient.getInstance();
	private final number slot;
	private final range delay;
	private final TotemDelay timer = new TotemDelay();
	private boolean waiting;
	private boolean manual;
	private Object pendingPlayerIdentity;
	private InventoryScreen deferredScreen;

	TotemSlotSwitch(number slot, range delay) {
		this.slot = slot;
		this.delay = delay;
	}

	static void disableConflicts(Module active) {
		var system = dlindustries.uk.daduncs.System.INSTANCE;
		if (system == null || system.getModuleManager() == null) return;
		for (Module other : system.getModuleManager().getModules()) {
			if (other == active || !other.isEnabled()) continue;
			if (other instanceof DHand || other instanceof AutoInventoryTotem || other instanceof HoverTotem) {
				other.setEnabled(false);
				Notice.show(active.getName() + " disabled " + other.getName());
			}
		}
	}

	void onInventoryQueued() {
		if (!isManualPending() && InventoryUtils.canOpenPlayerInventory()) prepare(true);
	}

	boolean isManualPending() {
		return pendingPlayerIdentity != null;
	}

	boolean deferInventoryScreen(Screen screen) {
		if (!isManualPending() || !(screen instanceof InventoryScreen inv)) return false;
		deferredScreen = inv;
		// Vanilla opens the inventory here and clears the later screen keys.
		// Only discard presses already queued in this input pass.
		((KeyBindingAccessor) mc.options.advancementsKey).setTimesPressed(0);
		((KeyBindingAccessor) mc.options.quickActionsKey).setTimesPressed(0);
		((KeyBindingAccessor) mc.options.chatKey).setTimesPressed(0);
		((KeyBindingAccessor) mc.options.commandKey).setTimesPressed(0);
		return true;
	}

	void reset() {
		waiting = manual = false;
		pendingPlayerIdentity = null;
		deferredScreen = null;
	}

	boolean tickManual() {
		if (!isManualPending()) {
			if (!InventoryUtils.isPlayerInventoryOpenQueued()) return false;
			pendingPlayerIdentity = mc.player;
			prepare(true);
		}
		if (mc.player != pendingPlayerIdentity || !InventoryUtils.canOpenPlayerInventory()) {
			reset();
			return false;
		}
		if (AntibanbyDaduncs.hasPendingInventoryKey()) return true;
		if (mc.player.isUsingItem()) {
			if (deferredScreen == null) {
				reset();
				return true;
			}
			mc.interactionManager.stopUsingItem(mc.player);
		} else if (trySwitch()) {
			if (mc.interactionManager.isBreakingBlock()) {
				// Vanilla aborts after queued clicks. Only stop a break that survived that pass.
				if (deferredScreen != null && !AntibanbyDaduncs.isDiggingSent()
						&& AntibanbyDaduncs.canInventoryActionNow()) {
					mc.interactionManager.cancelBlockBreaking();
				}
			} else {
				var screen = deferredScreen;
				reset();
				if (screen != null && InventoryUtils.canOpenPlayerInventory()) mc.setScreen(screen);
			}
		}
		// With the switch resolved and no deferred screen, vanilla still opens E.
		if (isManualPending() || mc.currentScreen != null) AntibanbyDaduncs.reserveDeferredInventoryOpen();
		else AntibanbyDaduncs.reserveInventoryOpen();
		return true;
	}

	void prepare(boolean manualOpen) {
		if (waiting && manual == manualOpen) return;
		waiting = true;
		manual = manualOpen;
		long min = delay.getMinLong();
		long waitMs = ThreadLocalRandom.current().nextLong(min, Math.max(min, delay.getMaxLong()) + 1);
		timer.startMillis(System.nanoTime(), waitMs);
	}

	boolean trySwitch() {
		prepare(isManualPending());
		if (!AntibanbyDaduncs.canSwapSlotNow() || AntibanbyDaduncs.isSlotPending()) return false;
		int target = slot.getValueInt() - 1;
		var accessor = (ClientPlayerInteractionManagerAccessor) mc.interactionManager;
		if (mc.player.getInventory().getSelectedSlot() == target && accessor.getLastSelectedSlot() == target) return true;
		return timer.ready(mc.player.age, System.nanoTime()) && InventoryUtils.setInvSlot(target);
	}
}
