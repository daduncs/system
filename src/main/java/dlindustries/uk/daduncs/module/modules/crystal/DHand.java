package dlindustries.uk.daduncs.module.modules.crystal;

import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.module.setting.range;
import dlindustries.uk.daduncs.utils.EncryptedString;

public final class DHand extends Module implements TickListener {

	private final number totemSlot = new number(EncryptedString.of("Totem Slot"), 1, 9, 9, 1);
	private final range delay = new range(EncryptedString.of("Delay"), 0, 50, 1, 1, 4);
	private final TotemSlotSwitch slotSwitch = new TotemSlotSwitch(totemSlot, delay);

	public boolean isBusy() {
		return slotSwitch.isManualPending();
	}

	public boolean deferInventoryScreen(net.minecraft.client.gui.screen.Screen screen) {
		return isEnabled() && slotSwitch.deferInventoryScreen(screen);
	}

	public DHand() {
		super(EncryptedString.of("DHand"), EncryptedString.of("Goes on your totem hotbar slot when you open inv."), -1, Category.CRYSTAL);
		addSettings(totemSlot, delay);
	}

	@Override
	public void onEnable() {
		TotemSlotSwitch.disableConflicts(this);
		eventManager.add(TickListener.class, this, Integer.MAX_VALUE);
		super.onEnable();
		slotSwitch.reset();
	}

	@Override
	public void onDisable() {
		eventManager.remove(TickListener.class, this);
		slotSwitch.reset();
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		slotSwitch.reset();
	}

	@Override
	public void onTick() {
		slotSwitch.tickManual();
	}
}
