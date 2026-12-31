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

import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.managers.LowPriorityCoordinator;
import dlindustries.uk.daduncs.mixin.MinecraftClientAccessor;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.Status;
import dlindustries.uk.daduncs.module.setting.mode;
import dlindustries.uk.daduncs.utils.BlockUtils;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.InventoryUtils;
import dlindustries.uk.daduncs.utils.RotationUtils;
import dlindustries.uk.daduncs.utils.Utils;
import dlindustries.uk.daduncs.utils.rotation.Rotation;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import dlindustries.uk.daduncs.utils.WorldUtils;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class AutoRegear extends Module implements TickListener {

	public enum Mode {
		PVPHQ,
		SWIFTS_GG,
		CENTRALPVP_NET,
		ITAPRAC_XYZ,
		MCPVP_DONUTSMP,
		AUTO
	}

	private enum Phase {
		IDLE,
		WAITING_START,
		OPEN_FIRE_INVENTORY,
		DROP_SHULKER,
		DROP_ARMOR,
		EQUIP_ARMOR,
		CLOSE_FIRE_INVENTORY,
		OPEN_INV_POTIONS,
		SWAP_POTIONS_IN,
		CLOSE_INV_POTIONS,
		AIM_GROUND,
		THROW_POTIONS,
		HOLD_AFTER_THROW,
		WAIT_ROT_CLEAR_BEFORE_RESTORE,
		OPEN_INV_RESTORE,
		RESTORE_ITEMS,
		CLOSE_INV_RESTORE,
		RESTORE_SELECTION,
		SEND_REGEAR,
		WAIT_FOR_SHULKER,
		AIM_SHULKER,
		PLACE_SHULKER,
		HOLD_AFTER_PLACE,
		OPEN_SHULKER,
		CLICK_REGEAR_SHELL
	}

	public record ScreenHandoff(InventoryScreen screen, int screenOpenTick, int lastClickTick) {}

	private record SlotSwap(int slotId, int hotbarSlot) {}

	private static final int TICK_PRIORITY = -1001;
	private static final float MAX_ROT_STEP = 60.0f;
	private static final int PRE_YIELD_TIMEOUT_TICKS = 40;
	private static final int SHULKER_WAIT_TIMEOUT_TICKS = 60;
	private static final int MAX_PLACE_ATTEMPTS = 10;

	private final mode<Mode> mode = new mode<>(EncryptedString.of("Mode"), Mode.PVPHQ, Mode.class)
			.setModeLabel(Mode.AUTO, "Auto")
			.setModeDescription(Mode.AUTO, EncryptedString.of("Use the current server's regear mode. Only activates on supported servers."))
			.setModeLabel(Mode.SWIFTS_GG, "swifts.gg")
			.setModeLabel(Mode.CENTRALPVP_NET, "centralpvp.net")
			.setModeLabel(Mode.ITAPRAC_XYZ, "itaprac.xyz")
			.setModeLabel(Mode.MCPVP_DONUTSMP, "mcpvp.com + donutsmp")
			.setModeDescription(Mode.MCPVP_DONUTSMP, EncryptedString.of("While on fire, drop a shulker and your worn armor, then equip replacement armor as it arrives."))
			.setModeDescription(Mode.ITAPRAC_XYZ, EncryptedString.of("Throw beneficial potions, restore non-sword slots and finish after /regear."))
			.setModeDescription(Mode.CENTRALPVP_NET, EncryptedString.of("Throw beneficial potions, run /regear, place and open the shulker, then click the Regear Shell."))
			.setModeDescription(Mode.PVPHQ, EncryptedString.of("Throw beneficial potions, restore non-sword slots, run /regear and place the shulker."))
			.setModeDescription(Mode.SWIFTS_GG, EncryptedString.of("Throw beneficial potions, then restore all displaced items and the selected slot."));

	private Phase phase = Phase.IDLE;
	private Mode runMode;
	private static final int FIRE_REGEAR_TIMEOUT_TICKS = 80;
	private int fireDeadline;
	private int nextArmorSlot;
	private boolean holdingTotem;
	private final ItemStack[] wornArmor = new ItemStack[4];
	private int originalSelectedSlot;
	private InventoryScreen managedScreen;
	private int screenOpenTick = -1;
	private int lastClickTick = -1;
	private boolean autoInvLocked;
	private boolean abortAfterClose;
	private String abortAfterCloseMessage;
	private boolean chatPrepSent;
	private int chatPrepTick = -1;

	private int swordSlot = -1;
	private final Deque<SlotSwap> potionSwaps = new ArrayDeque<>();
	private final Deque<Integer> throwSlots = new ArrayDeque<>();
	private final Deque<SlotSwap> restoreSwaps = new ArrayDeque<>();

	private float curYaw;
	private float curPitch;
	private float targetYaw;
	private float targetPitch;
	private final double[] gcdRemainder = new double[2];
	private boolean rotInitialized;
	private int alignedTick = -1;
	private int holdUntilTick = -1;
	private int throwAttempts;

	private final boolean[] hadShulkerBefore = new boolean[9];
	private int regearSentTick = -1;
	private int shulkerSlot = -1;
	private int placeAttempts;
	private int shulkerDeadline;
	private BlockPos targetSupportPos;
	private Direction targetFace;
	private Vec3d targetHitVec;

	public AutoRegear() {
		super(EncryptedString.of("Auto Regear"),
				EncryptedString.of("Throw beneficial splash potions, then restore your inventory or regear for the selected server."),
				-1,
				Category.CRYSTAL);
		addSetting(mode);
		addSetting(new Status("Server", this::serverStatus).setVisibility(() -> mode.isMode(Mode.AUTO)));
	}

	private String serverAddress() {
		var server = mc == null ? null : mc.getCurrentServerEntry();
		String address = server == null ? null : server.address;
		return address == null ? "" : address.strip();
	}

	private Status.Value serverStatus() {
		String address = serverAddress();
		return modeForServer(address) != null
				? new Status.Value(address, "Supported", 0xFF65E69B)
				: new Status.Value(address.isEmpty() ? "No server" : address, "Not supported. Will not activate.", 0xFFFF7676);
	}

	private static final Pattern SERVER_ADDRESS = Pattern.compile(
			"([a-z0-9-]+(?:\\.[a-z0-9-]+)*)\\.?(?::([0-9]{1,5}))?");

	public static Mode modeForServer(String address) {
		if (address == null) return null;
		var match = SERVER_ADDRESS.matcher(address.strip().toLowerCase(Locale.ROOT));
		if (!match.matches() || (match.group(2) != null && Integer.parseInt(match.group(2)) > 65535)) return null;

		String host = match.group(1);
		String domain = host.substring(host.lastIndexOf('.', host.lastIndexOf('.') - 1) + 1);
		return switch (domain) {
			case "pvphq.com" -> Mode.PVPHQ;
			case "swifts.gg" -> Mode.SWIFTS_GG;
			case "centralpvp.net" -> Mode.CENTRALPVP_NET;
			case "itaprac.xyz" -> Mode.ITAPRAC_XYZ;
			case "mcpvp.com", "donutsmp.net" -> Mode.MCPVP_DONUTSMP;
			default -> null;
		};
	}

	public boolean isRunning() {
		return isEnabled() && phase != Phase.IDLE && phase != Phase.WAITING_START;
	}

	public ScreenHandoff abortForLedgeDash(boolean keepManagedScreen) {
		ScreenHandoff handoff = null;
		if (keepManagedScreen && managedScreen != null && mc.currentScreen == managedScreen
				&& mc.player != null && mc.player.currentScreenHandler == managedScreen.getScreenHandler()
				&& managedScreen.getScreenHandler().getCursorStack().isEmpty()) {
			handoff = new ScreenHandoff(managedScreen, screenOpenTick, lastClickTick);
			LowPriorityCoordinator.releaseManagedScreen(this);
			managedScreen = null;
		}
		if (isEnabled()) {
			setEnabled(false);
		} else {
			cleanup(false);
		}
		return handoff;
	}

	@Override
	public void onEnable() {
		resetState();
		runMode = mode.isMode(Mode.AUTO) ? modeForServer(serverAddress()) : mode.getMode();
		if (runMode == null || (runMode == Mode.MCPVP_DONUTSMP && !canStartFireRegear())) {
			setEnabledStatus(false);
			return;
		}
		eventManager.add(TickListener.class, this, TICK_PRIORITY);
		phase = Phase.WAITING_START;
		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(TickListener.class, this);
		cleanup(true);
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		if (isEnabled()) {
			setEnabled(false);
		} else {
			cleanup(false);
		}
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.world == null || mc.interactionManager == null
				|| !mc.player.isAlive() || mc.player.isSpectator()
				|| mc.getOverlay() != null || !mc.isWindowFocused()) {
			abortImmediate(null);
			return;
		}

		if (abortAfterClose) {
			if (managedScreen == null || mc.currentScreen != managedScreen) {
				String msg = abortAfterCloseMessage;
				abortImmediate(msg);
				return;
			}
			if (canSafelyCloseManagedScreen()) {
				mc.player.closeHandledScreen();
				LowPriorityCoordinator.releaseManagedScreen(this);
				managedScreen = null;
				String msg = abortAfterCloseMessage;
				abortImmediate(msg);
			}
			return;
		}

		if (runMode == Mode.MCPVP_DONUTSMP && phase != Phase.CLOSE_FIRE_INVENTORY) {
			if ((phase == Phase.WAITING_START || phase == Phase.AIM_GROUND || phase == Phase.OPEN_FIRE_INVENTORY
					|| phase == Phase.DROP_SHULKER) && !canStartFireRegear()) {
				abort(null);
				return;
			}
			if (phase != Phase.WAITING_START && mc.player.age >= fireDeadline) {
				if (holdingTotem && !mc.player.playerScreenHandler.getCursorStack().isEmpty()) {
					abortImmediate("AutoRegear: Timed out. Check the held totem.");
				} else {
					abort("AutoRegear: Timed out waiting for gear.");
				}
				return;
			}
		}

		if (phase == Phase.WAITING_START) {
			if (mc.player.isInCreativeMode() || mc.interactionManager.hasRidingInventory()
					|| mc.currentScreen != null || mc.player.isUsingItem() || SilentRot.on()
					|| LowPriorityCoordinator.isHigherPriorityModuleActive(this)
					|| (LowPriorityCoordinator.isBlockingManualInput() && !LowPriorityCoordinator.isRunner(this))) {
				return;
			}
			if (!planSequence()) {
				return;
			}
		} else if (mc.player.isInCreativeMode() || mc.interactionManager.hasRidingInventory()) {
			abortWithSafeClose(null, false);
			return;
		} else if (LowPriorityCoordinator.isHigherPriorityModuleActive(this)) {
			abortWithSafeClose(null, true);
			return;
		}

		switch (phase) {
			case OPEN_FIRE_INVENTORY -> tickOpenInventory(Phase.DROP_SHULKER);
			case DROP_SHULKER, DROP_ARMOR, EQUIP_ARMOR -> tickFireInventory();
			case CLOSE_FIRE_INVENTORY -> {
				tickCloseInventory(Phase.IDLE);
				if (phase == Phase.IDLE) finish();
			}
			case OPEN_INV_POTIONS -> tickOpenInventory(Phase.SWAP_POTIONS_IN);
			case SWAP_POTIONS_IN -> tickInventorySwaps(potionSwaps, Phase.CLOSE_INV_POTIONS);
			case CLOSE_INV_POTIONS -> tickCloseInventory(!throwSlots.isEmpty() ? Phase.AIM_GROUND : afterPotions());
			case AIM_GROUND -> tickAimGround();
			case THROW_POTIONS -> tickThrowPotions();
			case HOLD_AFTER_THROW -> tickHoldAfterThrow();
			case WAIT_ROT_CLEAR_BEFORE_RESTORE -> tickWaitRotClearBeforeRestore();
			case OPEN_INV_RESTORE -> tickOpenInventory(Phase.RESTORE_ITEMS);
			case RESTORE_ITEMS -> tickInventorySwaps(restoreSwaps, Phase.CLOSE_INV_RESTORE);
			case CLOSE_INV_RESTORE -> tickCloseInventory(afterPotions());
			case RESTORE_SELECTION -> tickRestoreSelection();
			case SEND_REGEAR -> tickSendRegear();
			case WAIT_FOR_SHULKER -> tickWaitForShulker();
			case AIM_SHULKER -> tickAimShulker();
			case PLACE_SHULKER -> tickPlaceShulker();
			case HOLD_AFTER_PLACE -> tickHoldAfterPlace();
			case OPEN_SHULKER -> tickOpenShulker();
			case CLICK_REGEAR_SHELL -> tickClickRegearShell();
			default -> {}
		}
	}

	private boolean planSequence() {
		if (mc.player == null || mc.interactionManager == null
				|| mc.player.isInCreativeMode() || mc.interactionManager.hasRidingInventory()) {
			return false;
		}
		if (runMode == Mode.MCPVP_DONUTSMP) {
			LowPriorityCoordinator.beginRun(this);
			fireDeadline = mc.player.age + FIRE_REGEAR_TIMEOUT_TICKS;
			nextArmorSlot = 8;
			holdingTotem = false;
			phase = Phase.AIM_GROUND;
			return true;
		}
		originalSelectedSlot = mc.player.getInventory().getSelectedSlot();
		if (!rebuildPotionPlan()) {
			abort("AutoRegear: No free slot to clear sword for /regear.");
			return false;
		}

		LowPriorityCoordinator.beginRun(this);
		if (!potionSwaps.isEmpty()) {
			phase = Phase.OPEN_INV_POTIONS;
		} else if (!throwSlots.isEmpty()) {
			phase = Phase.AIM_GROUND;
		} else {
			phase = afterPotions();
		}
		return true;
	}

	private boolean canStartFireRegear() {
		return mc != null && mc.player != null && mc.player.isOnFire() && !mc.player.isInCreativeMode()
				&& !mc.player.isSpectator() && findFireBox(false) != -1;
	}

	private int findFireBox(boolean preferArmor) {
		var handler = mc.player.playerScreenHandler;
		int best = -1, bestScore = -1;
		for (int i = 9; i < 45; i++) {
			ItemStack stack = handler.getSlot(i).getStack();
			if (!InventoryUtils.isShulkerBox(stack)) continue;
			if (!preferArmor) return i;
			var contents = stack.get(DataComponentTypes.CONTAINER);
			int score = 0;
			if (contents != null) {
				for (ItemStack item : contents.iterateNonEmpty()) {
					score += armorSlot(item) == -1 ? 1 : 32;
				}
			}
			if (score > bestScore) {
				bestScore = score;
				best = i;
			}
		}
		return best;
	}

	private static int armorSlot(ItemStack stack) {
		if (stack.isIn(ItemTags.HEAD_ARMOR)) return 5;
		if (stack.isIn(ItemTags.CHEST_ARMOR)) return 6;
		if (stack.isIn(ItemTags.LEG_ARMOR)) return 7;
		if (stack.isIn(ItemTags.FOOT_ARMOR)) return 8;
		return -1;
	}

	private void tickFireInventory() {
		var handler = mc.player.playerScreenHandler;
		if (managedScreen == null || mc.currentScreen != managedScreen || mc.player.currentScreenHandler != handler) {
			abortImmediate(null);
			return;
		}
		if (mc.player.age <= lastClickTick || !AntibanbyDaduncs.canClickSlotNow()) return;
		if (mc.player.isSprinting()) {
			mc.player.setSprinting(false);
			return;
		}
		if (mc.player.isSneaking() || mc.player.isUsingItem() || mc.interactionManager.isBreakingBlock()
				|| InventoryUtils.hasActiveMovementInput()) return;
		ItemStack cursor = handler.getCursorStack();
		if (!cursor.isEmpty() && !(holdingTotem && cursor.isOf(Items.TOTEM_OF_UNDYING))) return;

		if (phase == Phase.DROP_SHULKER) {
			int box = findFireBox(true);
			if (box < 0 || !SilentRot.isOwnedBy(this)) {
				abort(null);
				return;
			}
			for (int id = 5; id <= 8; id++) {
				wornArmor[id - 5] = handler.getSlot(id).getStack().copy();
			}
			mc.interactionManager.clickSlot(handler.syncId, box, 0, SlotActionType.THROW, mc.player);
			lastClickTick = mc.player.age;
			if (!handler.getSlot(box).getStack().isEmpty()) {
				abort("AutoRegear: Could not drop shulker.");
				return;
			}
			phase = Phase.DROP_ARMOR;
			return;
		}

		while (phase == Phase.DROP_ARMOR && nextArmorSlot >= 5) {
			int id = nextArmorSlot--;
			var slot = handler.getSlot(id);
			if (armorSlot(slot.getStack()) != id || !slot.canTakeItems(mc.player)
					|| !ItemStack.areEqual(slot.getStack(), wornArmor[id - 5])) continue;
			mc.interactionManager.clickSlot(handler.syncId, id, 0, SlotActionType.THROW, mc.player);
			lastClickTick = mc.player.age;
			return;
		}
		phase = Phase.EQUIP_ARMOR;
		boolean complete = true;
		for (int id = 5; id <= 8; id++) {
			if (handler.getSlot(id).getStack().isEmpty()) complete = false;
		}

		int empty = -1, spareTotem = -1;
		for (int i = 9; i < 45; i++) {
			ItemStack stack = handler.getSlot(i).getStack();
			if (stack.isEmpty()) {
				if (empty == -1) empty = i;
				continue;
			}
			if (i < 36 && spareTotem == -1 && stack.isOf(Items.TOTEM_OF_UNDYING)) spareTotem = i;
			int id = armorSlot(stack);
			if (id == -1 || !handler.getSlot(id).getStack().isEmpty() || !handler.getSlot(id).canInsert(stack)) continue;
			mc.interactionManager.clickSlot(handler.syncId, i, 0, SlotActionType.QUICK_MOVE, mc.player);
			lastClickTick = mc.player.age;
			return;
		}

		if (!complete && empty == -1 && spareTotem != -1 && cursor.isEmpty() && !holdingTotem) {
			mc.interactionManager.clickSlot(handler.syncId, spareTotem, 0, SlotActionType.PICKUP, mc.player);
			holdingTotem = handler.getCursorStack().isOf(Items.TOTEM_OF_UNDYING);
			lastClickTick = mc.player.age;
		} else if (complete) {
			if (holdingTotem && !cursor.isEmpty() && empty != -1) {
				mc.interactionManager.clickSlot(handler.syncId, empty, 0, SlotActionType.PICKUP, mc.player);
				lastClickTick = mc.player.age;
			}
			if (!handler.getCursorStack().isEmpty()) {

				abortImmediate("AutoRegear: Inventory full. Check the held item.");
				return;
			}
			phase = Phase.CLOSE_FIRE_INVENTORY;
		}
	}

	private boolean rebuildPotionPlan() {
		PlayerInventory inv = mc.player.getInventory();
		swordSlot = InventoryUtils.getSwordSlot();

		Set<String> seenEffects = new LinkedHashSet<>();
		List<Integer> hotbarPotions = new ArrayList<>();
		List<Integer> invPotions = new ArrayList<>();

		for (int i = 0; i < 9; i++) {
			String sig = InventoryUtils.getBeneficialSplashEffectSignature(inv.getStack(i));
			if (sig != null && seenEffects.add(sig)) {
				hotbarPotions.add(i);
			}
		}

		for (int i = 9; i < 36; i++) {
			String sig = InventoryUtils.getBeneficialSplashEffectSignature(inv.getStack(i));
			if (sig != null && seenEffects.add(sig)) {
				invPotions.add(i);
			}
		}

		potionSwaps.clear();
		throwSlots.clear();
		restoreSwaps.clear();

		Set<Integer> reservedHotbarSlots = new HashSet<>(hotbarPotions);
		throwSlots.addAll(hotbarPotions);

		if (!invPotions.isEmpty()) {
			List<Integer> borrowOrder = buildBorrowOrder(inv, reservedHotbarSlots);
			int count = Math.min(invPotions.size(), borrowOrder.size());
			for (int i = 0; i < count; i++) {
				int srcInv = invPotions.get(i);
				int dstHotbar = borrowOrder.get(i);
				SlotSwap swap = new SlotSwap(srcInv, dstHotbar);
				potionSwaps.add(swap);
				throwSlots.add(dstHotbar);

				if (runMode == Mode.SWIFTS_GG || (dstHotbar != swordSlot && !inv.getStack(dstHotbar).isEmpty())) {
					restoreSwaps.add(swap);
				}
			}
		}

		if (runMode != Mode.SWIFTS_GG && swordSlot != -1 && !reservedHotbarSlots.contains(swordSlot) && invPotions.isEmpty()) {
			int emptyInvSlot = findEmptyMainInventorySlot(inv);
			if (emptyInvSlot != -1) {
				potionSwaps.add(new SlotSwap(emptyInvSlot, swordSlot));
			} else if (InventoryUtils.getEmptyHotbarSlots().isEmpty() && hotbarPotions.isEmpty()) {
				return false;
			}
		}
		return true;
	}

	private List<Integer> buildBorrowOrder(PlayerInventory inv, Set<Integer> reservedHotbarSlots) {
		List<Integer> order = new ArrayList<>();

		if (swordSlot != -1 && !reservedHotbarSlots.contains(swordSlot)) {
			order.add(swordSlot);
			reservedHotbarSlots.add(swordSlot);
		}

		for (int i = 0; i < 9; i++) {
			if (!reservedHotbarSlots.contains(i) && inv.getStack(i).isEmpty()) {
				order.add(i);
				reservedHotbarSlots.add(i);
			}
		}

		for (int i = 0; i < 9; i++) {
			if (!reservedHotbarSlots.contains(i) && !inv.getStack(i).isOf(Items.TOTEM_OF_UNDYING)) {
				order.add(i);
				reservedHotbarSlots.add(i);
			}
		}

		for (int i = 0; i < 9; i++) {
			if (!reservedHotbarSlots.contains(i)) {
				order.add(i);
				reservedHotbarSlots.add(i);
			}
		}
		return order;
	}

	private int findEmptyMainInventorySlot(PlayerInventory inv) {
		for (int i = 9; i < 36; i++) {
			if (inv.getStack(i).isEmpty()) return i;
		}
		return -1;
	}

	private void tickOpenInventory(Phase nextPhase) {
		if (mc.player.isInCreativeMode() || mc.interactionManager.hasRidingInventory()) {
			abortWithSafeClose(null, false);
			return;
		}
		if (SilentRot.on() && !(nextPhase == Phase.DROP_SHULKER && SilentRot.isOwnedBy(this))) {
			if (SilentRot.isOwnedBy(this)) {
				SilentRot.releaseGracefully(this);
			}
			return;
		}
		if (mc.interactionManager.isBreakingBlock()) {
			if (!AntibanbyDaduncs.isDiggingSent() && AntibanbyDaduncs.canInventoryActionNow()) {
				mc.interactionManager.cancelBlockBreaking();
			}
			return;
		}
		if (!AntibanbyDaduncs.canInventoryActionNow() || !InventoryUtils.canOpenPlayerInventory()) {
			return;
		}
		if (mc.player.isUsingItem()) {
			mc.interactionManager.stopUsingItem(mc.player);
			return;
		}
		managedScreen = new InventoryScreen(mc.player);
		LowPriorityCoordinator.claimManagedScreen(this, managedScreen);

		autoInvLocked = runMode == Mode.SWIFTS_GG || runMode == Mode.MCPVP_DONUTSMP;
		if (autoInvLocked) {
			LowPriorityCoordinator.lockAutoInventory(this);
		}
		mc.setScreen(managedScreen);
		if (mc.currentScreen != managedScreen) {
			LowPriorityCoordinator.releaseManagedScreen(this);
			managedScreen = null;
			return;
		}
		screenOpenTick = mc.player.age;
		lastClickTick = mc.player.age;
		phase = nextPhase;
	}

	private void tickInventorySwaps(Deque<SlotSwap> queue, Phase closePhase) {
		if (managedScreen == null || mc.currentScreen != managedScreen
				|| mc.player.currentScreenHandler != managedScreen.getScreenHandler()) {
			abortImmediate(null);
			return;
		}
		if (mc.player.isInCreativeMode() || mc.interactionManager.hasRidingInventory()
				|| mc.interactionManager.isBreakingBlock()) {
			abortWithSafeClose(null, false);
			return;
		}
		if (mc.player.age <= screenOpenTick) return;
		if (mc.player.isSprinting()) {
			mc.player.setSprinting(false);
			return;
		}
		if (mc.player.isSneaking() || mc.player.isUsingItem() || InventoryUtils.hasActiveMovementInput()) return;
		if (!managedScreen.getScreenHandler().getCursorStack().isEmpty()) return;

		if (!autoInvLocked) {
			boolean timedOut = mc.player.age - screenOpenTick >= PRE_YIELD_TIMEOUT_TICKS;
			if (!timedOut && LowPriorityCoordinator.isAutoInventoryWorking(managedScreen)) {
				return;
			}
			LowPriorityCoordinator.lockAutoInventory(this);
			autoInvLocked = true;

			if (phase == Phase.SWAP_POTIONS_IN) {
				if (!rebuildPotionPlan()) {
					potionSwaps.clear();
					throwSlots.clear();
					restoreSwaps.clear();
					abortAfterClose = true;
					abortAfterCloseMessage = "AutoRegear: No free slot to clear sword for /regear.";
					phase = Phase.CLOSE_INV_POTIONS;
					return;
				}
			}
			if (AntibanbyDaduncs.isInventoryActionSent()) {
				return;
			}
		}

		if (queue.isEmpty()) {
			phase = closePhase;
			return;
		}

		if (mc.player.age <= lastClickTick || !AntibanbyDaduncs.canClickSlotNow()) {
			return;
		}

		SlotSwap swap = queue.peek();
		if (swap == null) {
			phase = closePhase;
			return;
		}

		if (InventoryUtils.swapAnyInventorySlot(managedScreen, swap.slotId, swap.hotbarSlot)) {
			queue.poll();
			lastClickTick = mc.player.age;
			if (queue.isEmpty()) {
				phase = closePhase;
			}
		} else {

			PlayerInventory inv = mc.player.getInventory();
			int srcIdx = swap.slotId >= 36 ? swap.slotId - 36 : swap.slotId;
			if (ItemStack.areEqual(inv.getStack(srcIdx), inv.getStack(swap.hotbarSlot))) {
				queue.poll();
				if (queue.isEmpty()) {
					phase = closePhase;
				}
			}
		}
	}

	private void tickCloseInventory(Phase nextPhase) {
		if (managedScreen == null || mc.currentScreen != managedScreen) {
			LowPriorityCoordinator.releaseManagedScreen(this);
			managedScreen = null;
			phase = nextPhase;
			return;
		}
		if (!canSafelyCloseManagedScreen()) {
			return;
		}
		mc.player.closeHandledScreen();
		LowPriorityCoordinator.releaseManagedScreen(this);
		managedScreen = null;
		phase = nextPhase;
	}

	private void tickAimGround() {
		if (mc.currentScreen != null) {
			if (SilentRot.isOwnedBy(this)) {
				SilentRot.set(curYaw, curPitch, this);
			} else {
				rotInitialized = false;
				alignedTick = -1;
			}
			return;
		}
		if (!SilentRot.isAvailableTo(this)) {
			abort(null);
			return;
		}
		if (rotInitialized && !SilentRot.isOwnedBy(this)) {
			rotInitialized = false;
			alignedTick = -1;
		}
		if (!rotInitialized) {
			initRotationFromCurrent();
			float[] groundAngles = runMode == Mode.MCPVP_DONUTSMP ? new float[]{curYaw, 89f} : pickGroundThrowAngles(curYaw);
			targetYaw = groundAngles[0];
			targetPitch = groundAngles[1];
			alignedTick = -1;
			throwAttempts = 0;
		}

		boolean aligned = stepSilentRotationTo(targetYaw, targetPitch);
		if (aligned) {
			if (alignedTick == -1) {
				alignedTick = mc.player.age;
			} else if (mc.player.age > alignedTick) {
				phase = runMode == Mode.MCPVP_DONUTSMP ? Phase.OPEN_FIRE_INVENTORY : Phase.THROW_POTIONS;
			}
		}
	}

	private float[] pickGroundThrowAngles(float baseYaw) {

		if (!hitsInteractiveBlock(baseYaw, 89.0f)) {
			return new float[]{baseYaw, 89.0f};
		}
		float[] pitches = {82.0f, 75.0f, 68.0f};
		for (float p : pitches) {
			for (int step = 0; step < 8; step++) {
				float y = MathHelper.wrapDegrees(baseYaw + step * 45.0f);
				if (!hitsInteractiveBlock(y, p)) {
					return new float[]{y, p};
				}
			}
		}
		return new float[]{baseYaw, 89.0f};
	}

	private boolean hitsInteractiveBlock(float yaw, float pitch) {
		Vec3d eye = mc.player.getEyePos();
		Vec3d look = RotationUtils.getPlayerLookVec(yaw, pitch);
		double reach = mc.player.getBlockInteractionRange();
		Vec3d end = eye.add(look.multiply(reach));
		BlockHitResult hit = mc.world.raycast(new RaycastContext(
				eye,
				end,
				RaycastContext.ShapeType.OUTLINE,
				RaycastContext.FluidHandling.NONE,
				mc.player
		));
		if (hit != null && hit.getType() == HitResult.Type.BLOCK
				&& BlockUtils.isInteractiveBlock(hit.getBlockPos())) {
			return true;
		}
		Vec3d entityEnd = (hit != null && hit.getType() == HitResult.Type.BLOCK) ? hit.getPos() : end;
		return hasEntityOnRay(eye, entityEnd);
	}

	private void tickThrowPotions() {
		if (mc.currentScreen != null || !SilentRot.isOwnedBy(this)) {
			abort(null);
			return;
		}
		SilentRot.set(curYaw, curPitch, this);

		if (mc.player.isRiding() || mc.interactionManager.isBreakingBlock() || mc.player.isUsingItem()) {
			return;
		}

		while (!throwSlots.isEmpty()) {
			int slot = throwSlots.peek();
			if (InventoryUtils.getBeneficialSplashEffectSignature(mc.player.getInventory().getStack(slot)) == null) {
				throwSlots.poll();
				throwAttempts = 0;
				continue;
			}

			if (mc.player.getInventory().getSelectedSlot() != slot) {
				if (!AntibanbyDaduncs.canSwapSlotNow() || AntibanbyDaduncs.isSlotPending()) {
					return;
				}
				if (!InventoryUtils.setInvSlot(slot)) {
					return;
				}
			}

			if (!AntibanbyDaduncs.canUseItemNow(Hand.MAIN_HAND) || AntibanbyDaduncs.isSlotPending()) {
				return;
			}

			int beforeCount = mc.player.getInventory().getStack(slot).getCount();
			boolean used = WorldUtils.useItem(mc.player, Hand.MAIN_HAND);
			int afterCount = mc.player.getInventory().getStack(slot).getCount();

			if (used && afterCount < beforeCount) {
				throwSlots.poll();
				throwAttempts = 0;
			} else if (++throwAttempts >= 5) {
				throwSlots.poll();
				throwAttempts = 0;
			}

			if (throwSlots.isEmpty()) {
				holdUntilTick = mc.player.age + 1;
				phase = Phase.HOLD_AFTER_THROW;
			}
			return;
		}

		holdUntilTick = mc.player.age + 1;
		phase = Phase.HOLD_AFTER_THROW;
	}

	private void tickHoldAfterThrow() {
		if (SilentRot.isOwnedBy(this)) {
			SilentRot.set(curYaw, curPitch, this);
		}
		if (mc.player.age >= holdUntilTick) {
			if (SilentRot.isOwnedBy(this)) {
				SilentRot.releaseGracefully(this);
			}
			rotInitialized = false;
			if (runMode == Mode.SWIFTS_GG) {
				PlayerInventory inv = mc.player.getInventory();
				restoreSwaps.removeIf(swap -> inv.getStack(swap.slotId).isEmpty() && inv.getStack(swap.hotbarSlot).isEmpty());
			}
			if (!restoreSwaps.isEmpty()) {
				phase = Phase.WAIT_ROT_CLEAR_BEFORE_RESTORE;
			} else {
				phase = afterPotions();
			}
		}
	}

	private Phase afterPotions() {
		return runMode == Mode.SWIFTS_GG ? Phase.RESTORE_SELECTION : Phase.SEND_REGEAR;
	}

	private void tickRestoreSelection() {
		if (mc.currentScreen != null || SilentRot.on() || AntibanbyDaduncs.isSlotPending()) return;
		if (mc.player.getInventory().getSelectedSlot() == originalSelectedSlot || InventoryUtils.setInvSlot(originalSelectedSlot)) {
			finish();
		}
	}

	private void tickWaitRotClearBeforeRestore() {
		if (SilentRot.on()) return;
		phase = Phase.OPEN_INV_RESTORE;
	}

	private void tickSendRegear() {
		if (mc.currentScreen != null || SilentRot.on()) {
			if (chatPrepSent) {
				LowPriorityCoordinator.setSuppressingMovementForChat(this, false);
				chatPrepSent = false;
				chatPrepTick = -1;
			}
			return;
		}
		if (mc.getNetworkHandler() == null) {
			abort("AutoRegear: Not connected to a server.");
			return;
		}
		if (mc.player.isUsingItem() || mc.interactionManager.isBreakingBlock()
				|| mc.player.isSneaking() || AntibanbyDaduncs.isActionSent()) {
			if (chatPrepSent) {
				LowPriorityCoordinator.setSuppressingMovementForChat(this, false);
				chatPrepSent = false;
				chatPrepTick = -1;
			}
			return;
		}

		if (!chatPrepSent) {
			LowPriorityCoordinator.setSuppressingMovementForChat(this, true);
			if (mc.player.isSprinting()) {
				mc.player.setSprinting(false);
			}
			chatPrepTick = mc.player.age;
			chatPrepSent = true;
			return;
		}

		if (mc.player.age <= chatPrepTick) {
			return;
		}
		if (mc.player.isSprinting()) {
			mc.player.setSprinting(false);
			return;
		}

		if (runMode != Mode.ITAPRAC_XYZ) {
			PlayerInventory inv = mc.player.getInventory();
			for (int i = 0; i < 9; i++) {
				hadShulkerBefore[i] = InventoryUtils.isShulkerBox(inv.getStack(i));
			}
		}

		mc.getNetworkHandler().sendChatCommand("regear");
		LowPriorityCoordinator.setSuppressingMovementForChat(this, false);
		chatPrepSent = false;
		chatPrepTick = -1;
		if (runMode == Mode.ITAPRAC_XYZ) {
			finish();
			return;
		}
		regearSentTick = mc.player.age;
		shulkerSlot = -1;
		phase = Phase.WAIT_FOR_SHULKER;
	}

	private void tickWaitForShulker() {
		if (mc.currentScreen != null) return;
		PlayerInventory inv = mc.player.getInventory();

		int found = -1;

		if (swordSlot != -1 && InventoryUtils.isShulkerBox(inv.getStack(swordSlot))) {
			found = swordSlot;
		}

		if (found == -1) {
			for (int i = 0; i < 9; i++) {
				if (!hadShulkerBefore[i] && InventoryUtils.isShulkerBox(inv.getStack(i))) {
					found = i;
					break;
				}
			}
		}

		if (found == -1 && mc.player.age - regearSentTick >= 10) {
			for (int i = 0; i < 9; i++) {
				if (InventoryUtils.isShulkerBox(inv.getStack(i))) {
					found = i;
					break;
				}
			}
		}

		if (found != -1) {
			shulkerSlot = found;
			placeAttempts = 0;
			targetSupportPos = null;
			targetFace = null;
			targetHitVec = null;
			rotInitialized = false;
			alignedTick = -1;
			phase = Phase.AIM_SHULKER;
			return;
		}

		if (mc.player.age - regearSentTick > SHULKER_WAIT_TIMEOUT_TICKS) {
			abort("AutoRegear: Timed out waiting for shulker box from /regear.");
		}
	}

	private void tickAimShulker() {
		if (mc.currentScreen != null) {
			if (SilentRot.isOwnedBy(this)) {
				SilentRot.set(curYaw, curPitch, this);
			} else {
				rotInitialized = false;
				alignedTick = -1;
			}
			return;
		}
		if (!InventoryUtils.isShulkerBox(mc.player.getInventory().getStack(shulkerSlot))) {
			abort("AutoRegear: Shulker box no longer in hotbar.");
			return;
		}
		if (!SilentRot.isAvailableTo(this)) {
			abort(null);
			return;
		}
		if (rotInitialized && !SilentRot.isOwnedBy(this)) {
			rotInitialized = false;
			alignedTick = -1;
			targetSupportPos = null;
			targetFace = null;
			targetHitVec = null;
		}

		if (targetSupportPos == null || targetFace == null || targetHitVec == null) {
			BlockHitResult candidate = findShulkerPlacementTarget();
			if (candidate == null) {
				abort("AutoRegear: No valid non-interactive block within reach.");
				return;
			}
			targetSupportPos = candidate.getBlockPos();
			targetFace = candidate.getSide();
			targetHitVec = candidate.getPos();
		}

		if (!rotInitialized) {
			initRotationFromCurrent();
		}

		Rotation desired = RotationUtils.getDirection(mc.player.getEyePos(), targetHitVec);
		targetYaw = (float) desired.yaw();
		targetPitch = MathHelper.clamp((float) desired.pitch(), -90.0f, 90.0f);

		boolean aligned = stepSilentRotationTo(targetYaw, targetPitch);
		if (aligned) {
			if (alignedTick == -1) {
				alignedTick = mc.player.age;
			} else if (mc.player.age > alignedTick) {
				phase = Phase.PLACE_SHULKER;
			}
		}
	}

	private void tickPlaceShulker() {
		if (mc.currentScreen != null || !SilentRot.isOwnedBy(this)) {
			abort(null);
			return;
		}
		ItemStack shulkerStack = mc.player.getInventory().getStack(shulkerSlot);
		if (!InventoryUtils.isShulkerBox(shulkerStack)) {
			abort("AutoRegear: Shulker box missing before placement.");
			return;
		}

		SilentRot.set(curYaw, curPitch, this);

		if (mc.player.isRiding() || mc.player.isUsingItem() || mc.interactionManager.isBreakingBlock()
				|| !shulkerStack.isItemEnabled(mc.world.getEnabledFeatures())) {
			return;
		}

		BlockHitResult ray = raycastBlock(curYaw, curPitch, mc.player.getBlockInteractionRange());
		BlockPos placePos = (ray != null && ray.getType() == HitResult.Type.BLOCK)
				? ray.getBlockPos().offset(ray.getSide())
				: null;
		Box placeBox = placePos != null ? new Box(placePos) : null;
		boolean targetInvalid = ray == null
				|| ray.getType() != HitResult.Type.BLOCK
				|| !ray.getBlockPos().equals(targetSupportPos)
				|| ray.getSide() != targetFace
				|| BlockUtils.isInteractiveBlock(ray.getBlockPos())
				|| hasEntityOnRay(mc.player.getEyePos(), ray.getPos())
				|| placePos == null
				|| !mc.world.getBlockState(placePos).isReplaceable()
				|| placeBox.intersects(mc.player.getBoundingBox())
				|| hasBlockingEntity(placeBox)
				|| !mc.world.canPlace(Blocks.SHULKER_BOX.getDefaultState(), placePos, ShapeContext.absent());
		if (targetInvalid) {
			if (++placeAttempts >= MAX_PLACE_ATTEMPTS) {
				abort("AutoRegear: Failed to place shulker box.");
				return;
			}

			targetSupportPos = null;
			targetFace = null;
			targetHitVec = null;
			alignedTick = -1;
			phase = Phase.AIM_SHULKER;
			return;
		}

		if (mc.player.getInventory().getSelectedSlot() != shulkerSlot) {
			if (!AntibanbyDaduncs.canSwapSlotNow() || AntibanbyDaduncs.isSlotPending()) {
				return;
			}
			if (!InventoryUtils.setInvSlot(shulkerSlot)) {
				return;
			}
		}

		if (!AntibanbyDaduncs.canInteractBlockNow(Hand.MAIN_HAND, ray) || AntibanbyDaduncs.isSlotPending()) {
			return;
		}

		if (WorldUtils.placeBlock(ray, true)) {
			((MinecraftClientAccessor) mc).setItemUseCooldown(4);
			holdUntilTick = mc.player.age + 1;
			phase = Phase.HOLD_AFTER_PLACE;
		} else if (++placeAttempts >= MAX_PLACE_ATTEMPTS) {
			abort("AutoRegear: Failed to place shulker box.");
		}
	}

	private void tickHoldAfterPlace() {
		if (SilentRot.isOwnedBy(this)) {
			SilentRot.set(curYaw, curPitch, this);
		}
		if (mc.player.age >= holdUntilTick) {
			if (runMode == Mode.CENTRALPVP_NET) {
				shulkerDeadline = mc.player.age + SHULKER_WAIT_TIMEOUT_TICKS;
				phase = Phase.OPEN_SHULKER;
			} else {
				finish();
			}
		}
	}

	private void tickOpenShulker() {
		if (mc.currentScreen != null || !SilentRot.isOwnedBy(this)) {
			abort(null);
			return;
		}
		if (mc.player.age >= shulkerDeadline) {
			abort("AutoRegear: Could not open the placed shulker.");
			return;
		}

		SilentRot.set(curYaw, curPitch, this);
		BlockPos placed = targetSupportPos.offset(targetFace);
		if (((MinecraftClientAccessor) mc).getItemUseCooldown() > 0 || mc.player.isSneaking()
				|| AntibanbyDaduncs.isSlotPending()
				|| !(mc.world.getBlockState(placed).getBlock() instanceof ShulkerBoxBlock)) return;

		BlockHitResult ray = raycastBlock(curYaw, curPitch, mc.player.getBlockInteractionRange());
		if (ray.getType() != HitResult.Type.BLOCK || !placed.equals(ray.getBlockPos())
				|| hasEntityOnRay(mc.player.getEyePos(), ray.getPos())) return;

		if (WorldUtils.placeBlock(ray, true)) {
			SilentRot.releaseGracefully(this);
			shulkerDeadline = mc.player.age + SHULKER_WAIT_TIMEOUT_TICKS;
			phase = Phase.CLICK_REGEAR_SHELL;
		}
	}

	private void tickClickRegearShell() {
		if (mc.player.age >= shulkerDeadline) {
			abort("AutoRegear: Timed out waiting for the Regear Shell.");
			return;
		}
		if (mc.currentScreen == null) return;
		if (!(mc.currentScreen instanceof HandledScreen<?> screen)
				|| screen.getScreenHandler() != mc.player.currentScreenHandler
				|| !screen.getTitle().getString().trim().equalsIgnoreCase("Regear Shulker")) {
			abort(null);
			return;
		}

		var handler = screen.getScreenHandler();
		if (!handler.getCursorStack().isEmpty() || !AntibanbyDaduncs.canClickSlotNow()) return;

		for (var slot : handler.slots) {
			if (slot.inventory == mc.player.getInventory()) continue;
			ItemStack stack = slot.getStack();
			if (stack.isOf(Items.SHULKER_SHELL)) {
				mc.interactionManager.clickSlot(handler.syncId, slot.id, 0, SlotActionType.PICKUP, mc.player);
				finish();
				return;
			}
		}
	}

	private BlockHitResult findShulkerPlacementTarget() {
		double reach = mc.player.getBlockInteractionRange();
		int radius = (int) Math.ceil(reach);
		BlockPos origin = mc.player.getBlockPos();
		Vec3d eye = mc.player.getEyePos();
		Box playerBox = mc.player.getBoundingBox();

		float refYaw = AntibanbyDaduncs.hasSentRotation() ? AntibanbyDaduncs.getLastSentYaw() : mc.player.getYaw();
		float refPitch = AntibanbyDaduncs.hasSentRotation() ? AntibanbyDaduncs.getLastSentPitch() : mc.player.getPitch();

		BlockHitResult best = null;
		double bestScore = Double.MAX_VALUE;
		Direction[] faceOrder = {
				Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.DOWN
		};

		for (int dx = -radius; dx <= radius; dx++) {
			for (int dy = -radius; dy <= radius; dy++) {
				for (int dz = -radius; dz <= radius; dz++) {
					BlockPos placePos = origin.add(dx, dy, dz);
					BlockState placeState = mc.world.getBlockState(placePos);
					if (!placeState.isReplaceable()) continue;

					Box placeBox = new Box(placePos);
					if (placeBox.intersects(playerBox)) continue;
					if (!mc.world.canPlace(Blocks.SHULKER_BOX.getDefaultState(), placePos, ShapeContext.absent())) continue;
					if (hasBlockingEntity(placeBox)) continue;

					for (Direction face : faceOrder) {

						if (runMode == Mode.CENTRALPVP_NET && !mc.world.getBlockState(placePos.offset(face)).isAir()) continue;
						BlockPos supportPos = placePos.offset(face.getOpposite());
						BlockState supportState = mc.world.getBlockState(supportPos);
						if (supportState.isAir() || supportState.isReplaceable()) continue;
						if (supportState.getOutlineShape(mc.world, supportPos).isEmpty()) continue;
						if (BlockUtils.isInteractiveBlock(supportPos)) continue;

						Vec3d hitVec = Vec3d.ofCenter(supportPos).add(
								face.getOffsetX() * 0.5,
								face.getOffsetY() * 0.5,
								face.getOffsetZ() * 0.5
						);
						double dist = eye.distanceTo(hitVec);
						if (dist > reach - 0.08) continue;

						if (eye.subtract(hitVec).dotProduct(Vec3d.of(face.getVector())) <= 0.01) continue;

						Rotation rot = RotationUtils.getDirection(eye, hitVec);
						float yaw = (float) rot.yaw();
						float pitch = MathHelper.clamp((float) rot.pitch(), -90.0f, 90.0f);

						BlockHitResult ray = raycastBlock(yaw, pitch, reach);
						if (ray == null || ray.getType() != HitResult.Type.BLOCK) continue;
						if (!ray.getBlockPos().equals(supportPos) || ray.getSide() != face) continue;
						if (hasEntityOnRay(eye, ray.getPos())) continue;

						double angleCost = Math.abs(MathHelper.wrapDegrees(yaw - refYaw)) + Math.abs(pitch - refPitch);
						double facePenalty = face == Direction.UP ? 0.0 : 25.0;
						double score = angleCost + facePenalty + dist * 6.0;
						if (score < bestScore) {
							bestScore = score;
							best = ray;
						}
					}
				}
			}
		}
		return best;
	}

	private boolean hasBlockingEntity(Box box) {
		List<Entity> entities = mc.world.getOtherEntities(mc.player, box,
				e -> e.isAlive() && !e.isSpectator() && !(e instanceof ItemEntity) && !(e instanceof ExperienceOrbEntity));
		return !entities.isEmpty();
	}

	private boolean hasEntityOnRay(Vec3d eye, Vec3d end) {
		Vec3d delta = end.subtract(eye);
		double maxDistSq = delta.lengthSquared();
		if (maxDistSq <= 1.0E-8) return false;
		Box box = mc.player.getBoundingBox().stretch(delta).expand(1.0);
		EntityHitResult entityHit = ProjectileUtil.raycast(
				mc.player,
				eye,
				end,
				box,
				e -> !e.isSpectator() && e.canHit(),
				maxDistSq
		);
		return entityHit != null;
	}

	private BlockHitResult raycastBlock(float yaw, float pitch, double distance) {
		Vec3d eye = mc.player.getEyePos();
		Vec3d look = RotationUtils.getPlayerLookVec(yaw, pitch);
		return mc.world.raycast(new RaycastContext(
				eye,
				eye.add(look.multiply(distance)),
				RaycastContext.ShapeType.OUTLINE,
				RaycastContext.FluidHandling.NONE,
				mc.player
		));
	}

	private void initRotationFromCurrent() {
		curYaw = AntibanbyDaduncs.hasSentRotation() ? AntibanbyDaduncs.getLastSentYaw() : mc.player.getYaw();
		curPitch = MathHelper.clamp(
				AntibanbyDaduncs.hasSentRotation() ? AntibanbyDaduncs.getLastSentPitch() : mc.player.getPitch(),
				-90.0f, 90.0f);
		gcdRemainder[0] = 0.0;
		gcdRemainder[1] = 0.0;
		rotInitialized = true;
	}

	private boolean stepSilentRotationTo(float desiredYaw, float desiredPitch) {
		float dy = MathHelper.wrapDegrees(desiredYaw - curYaw);
		float dp = desiredPitch - curPitch;

		float stepYaw = curYaw + MathHelper.clamp(dy, -MAX_ROT_STEP, MAX_ROT_STEP);
		float stepPitch = MathHelper.clamp(curPitch + MathHelper.clamp(dp, -MAX_ROT_STEP, MAX_ROT_STEP), -90.0f, 90.0f);

		Rotation quantized = RotationUtils.applyGCD(curYaw, curPitch, stepYaw, stepPitch, gcdRemainder, false);
		curYaw = (float) quantized.yaw();
		curPitch = MathHelper.clamp((float) quantized.pitch(), -90.0f, 90.0f);
		SilentRot.set(curYaw, curPitch, this);

		return Math.abs(MathHelper.wrapDegrees(desiredYaw - curYaw)) < 1.5f
				&& Math.abs(desiredPitch - curPitch) < 1.5f;
	}

	private boolean canSafelyCloseManagedScreen() {
		return managedScreen != null
				&& mc.player != null
				&& mc.currentScreen == managedScreen
				&& mc.isWindowFocused()
				&& mc.getOverlay() == null
				&& mc.player.isAlive()
				&& !mc.player.isSpectator()
				&& mc.player.age > lastClickTick
				&& AntibanbyDaduncs.canInventoryActionNow()
				&& AntibanbyDaduncs.isInTick();
	}

	private void finish() {
		if (isEnabled()) {
			setEnabled(false);
		} else {
			cleanup(true);
		}
	}

	private void abort(String message) {
		abortWithSafeClose(message, false);
	}

	private void abortImmediate(String message) {
		if (message != null) {
			Utils.sendNotification(message);
		}
		if (isEnabled()) {
			setEnabled(false);
		} else {
			cleanup(true);
		}
	}

	private void abortWithSafeClose(String message, boolean higherPriorityTakeover) {
		if (managedScreen != null && mc.player != null && mc.currentScreen == managedScreen) {
			if (canSafelyCloseManagedScreen()) {
				mc.player.closeHandledScreen();
				LowPriorityCoordinator.releaseManagedScreen(this);
				managedScreen = null;
				abortImmediate(message);
				return;
			}
			if (isEnabled() && mc.isWindowFocused() && mc.getOverlay() == null
					&& mc.player.isAlive() && !mc.player.isSpectator()) {
				LowPriorityCoordinator.setSuppressingMovementForChat(this, false);

				LowPriorityCoordinator.lockAutoInventory(this);
				if (SilentRot.isOwnedBy(this)) {
					SilentRot.releaseGracefully(this);
				}
				abortAfterClose = true;
				abortAfterCloseMessage = message;
				phase = (phase == Phase.RESTORE_ITEMS || phase == Phase.CLOSE_INV_RESTORE)
						? Phase.CLOSE_INV_RESTORE
						: Phase.CLOSE_INV_POTIONS;
				return;
			}
		}
		abortImmediate(message);
	}

	private void cleanup(boolean gracefulRotation) {
		LowPriorityCoordinator.setSuppressingMovementForChat(this, false);
		if (managedScreen != null) {
			LowPriorityCoordinator.releaseManagedScreen(this);
			managedScreen = null;
		}
		if (SilentRot.isOwnedBy(this)) {
			if (gracefulRotation) {
				SilentRot.releaseGracefully(this);
			} else {
				SilentRot.stop(this);
			}
		}
		LowPriorityCoordinator.endRun(this);
		resetState();
	}

	private void resetState() {
		holdingTotem = false;
		java.util.Arrays.fill(wornArmor, null);
		phase = Phase.IDLE;
		managedScreen = null;
		screenOpenTick = -1;
		lastClickTick = -1;
		autoInvLocked = false;
		abortAfterClose = false;
		abortAfterCloseMessage = null;
		chatPrepSent = false;
		chatPrepTick = -1;
		swordSlot = -1;
		potionSwaps.clear();
		throwSlots.clear();
		restoreSwaps.clear();
		rotInitialized = false;
		alignedTick = -1;
		holdUntilTick = -1;
		throwAttempts = 0;
		regearSentTick = -1;
		shulkerSlot = -1;
		placeAttempts = 0;
		targetSupportPos = null;
		targetFace = null;
		targetHitVec = null;
		for (int i = 0; i < 9; i++) hadShulkerBefore[i] = false;
	}
}
