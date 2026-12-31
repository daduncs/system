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

package dlindustries.uk.daduncs.managers;

import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.*;
import net.minecraft.network.packet.s2c.play.GameJoinS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.network.packet.s2c.play.PositionFlag;
import net.minecraft.network.packet.s2c.play.UpdateSelectedSlotS2CPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class AntibanbyDaduncs {
	private static boolean gameplayInput;
	private static final AtomicBoolean actionSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean attackSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean blockActionSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean blockPlaceMainSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean blockPlaceOffSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean entityInteractSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean entityInteractOffSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean inventoryActionSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean releasingSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean diggingSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean digStartStopSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean digProgressSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean useItemMainSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean useItemOffSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean moduleUseMainSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean moduleUseOffSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean droppingSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean swapHandsSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean slotSentInTick = new AtomicBoolean(false);

	private static final AtomicBoolean pendingAttackSwing = new AtomicBoolean(false);
	private static boolean dropInputPending;
	private static boolean swapHandsInputPending;
	private enum InventoryOpen { NONE, MANUAL, DEFERRED, DEFERRED_INPUT }
	private static InventoryOpen inventoryOpen = InventoryOpen.NONE;

	private static boolean nextTickInventoryClick;

	public static void reserveNextTickInventoryClick() {
		nextTickInventoryClick = true;
	}

	public static void reserveInventoryOpen() {
		if (inventoryOpen == InventoryOpen.NONE) inventoryOpen = InventoryOpen.MANUAL;
	}

	public static void reserveDeferredInventoryOpen() { inventoryOpen = InventoryOpen.DEFERRED; }
	public static void onDeferredInventoryInput() {
		// Only the pass that actually consumed Inventory retains its queued clicks.
		if (inventoryOpen == InventoryOpen.DEFERRED) inventoryOpen = InventoryOpen.DEFERRED_INPUT;
	}
	public static boolean isInventoryOpenReserved() { return inventoryOpen != InventoryOpen.NONE; }

	// Manual E reserves the tick against modules. Vanilla still syncs the
	// wheel before opening and processes queued clicks on the new screen.
	private static boolean inventoryBlocksInput() {
		if (inventoryOpen == InventoryOpen.DEFERRED_INPUT) {
			return MinecraftClient.getInstance().currentScreen != null || InputContext.isModuleUse()
					|| !(InputContext.isVanillaAttack() || InputContext.isVanillaUse());
		}
		if (inventoryOpen != InventoryOpen.MANUAL) return isInventoryOpenReserved();
		if (InputContext.isVanillaSlotSync()) return false;
		return inputScreen == null || MinecraftClient.getInstance().currentScreen != inputScreen
				|| InputContext.isModuleUse() || !(InputContext.isVanillaAttack() || InputContext.isVanillaUse());
	}
	private static final AtomicBoolean pendingDropSwing = new AtomicBoolean(false);
	private static final AtomicBoolean pendingDigSwing = new AtomicBoolean(false);
	private static boolean airSwingSentInTick;
	private static boolean nativeAirSwing;
	private static int syncingKeySlot = -1;
	private static int numberKeySlot = -1;
	private static net.minecraft.client.gui.screen.Screen inputScreen;
	private static BlockPos nativeDigStart;
	private static boolean nativeReleaseInTick;
	private static boolean nonNativeUseInTick;
	private static final AtomicBoolean swingSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean suppressedActionInTick = new AtomicBoolean(false);
	private static volatile net.minecraft.util.hit.BlockHitResult lastPlaceMainHit = null;
	private static volatile net.minecraft.util.hit.BlockHitResult lastPlaceOffHit = null;
	private static final AtomicInteger lastInteractEntityId = new AtomicInteger(-1);
	private static final AtomicInteger pendingSlot = new AtomicInteger(-1);
	private static final AtomicInteger lastSentSlot = new AtomicInteger(-1);
	private static final AtomicInteger serverSelectedSlot = new AtomicInteger(-1);
	private static boolean mainItemFallsThrough;
	private static Hand pendingUseSwing;

	private static volatile float lastSentYaw = 0.0f;
	private static volatile float lastSentPitch = 0.0f;
	private static volatile boolean hasSentRotation = false;

	private static final AtomicBoolean movementSentInTick = new AtomicBoolean(false);
	private static final AtomicBoolean tickEnded = new AtomicBoolean(false);
	private static final AtomicBoolean inTick = new AtomicBoolean(false);

	private static int preTickSelectedSlot = -1;
	private static boolean preTickSelectedSlotActive = false;
	private static net.minecraft.entity.player.PlayerEntity preTickPlayer = null;

	private AntibanbyDaduncs() {}

	public static void capturePreTickSlot(net.minecraft.entity.player.PlayerEntity player) {
		if (player == null) {
			clearPreTickSlot();
			return;
		}
		preTickPlayer = player;
		preTickSelectedSlot = player.getInventory().getSelectedSlot();
		preTickSelectedSlotActive = true;
	}

	public static void clearPreTickSlot() {
		preTickSelectedSlotActive = false;
		preTickSelectedSlot = -1;
		preTickPlayer = null;
	}

	public static int getPreTickSlot(net.minecraft.entity.player.PlayerInventory inventory) {
		if (!preTickSelectedSlotActive || inventory == null || inventory.player != preTickPlayer) {
			return -1;
		}
		return preTickSelectedSlot;
	}

	public static boolean isWindowReady(MinecraftClient mc) {
		return mc == null || mc.isWindowFocused();
	}

	public static boolean isAttackSent() {
		return attackSentInTick.get();
	}

	public static boolean isMovementSent() {
		return movementSentInTick.get();
	}

	public static boolean isInTick() {
		return inTick.get();
	}

	public static boolean isTickEnded() {
		return tickEnded.get();
	}

	public static boolean isSlotSent() {
		return slotSentInTick.get();
	}

	public static boolean isSlotPending() {
		return pendingSlot.get() != -1;
	}

	private static boolean isHoldingPiercingWeapon() {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc == null || mc.player == null) {
			return false;
		}
		int slot = lastSentSlot.get();
		var stack = slot >= 0 && slot < 9 ? mc.player.getInventory().getStack(slot) : mc.player.getMainHandStack();
		return stack.contains(DataComponentTypes.PIERCING_WEAPON);
	}

	public static int getPendingSlot() {
		return pendingSlot.get();
	}

	public static boolean isBlockActionSent() {
		return blockActionSentInTick.get();
	}

	public static boolean isActionSent() {
		return isInventoryOpenReserved() || actionSentInTick.get();
	}

	public static boolean isEntityInteractSent() {
		return entityInteractSentInTick.get();
	}

	public static boolean isReleasingSent() {
		return releasingSentInTick.get();
	}

	public static boolean isDiggingSent() {
		return diggingSentInTick.get();
	}

	public static boolean isDigStartStopSent() {
		return digStartStopSentInTick.get();
	}

	public static boolean isBlockPlaceSent() {
		return blockPlaceMainSentInTick.get() || blockPlaceOffSentInTick.get();
	}

	public static boolean isUseItemSent() {
		return useItemMainSentInTick.get() || useItemOffSentInTick.get();
	}

	public static boolean isInventoryActionSent() {
		return inventoryActionSentInTick.get();
	}

	public static boolean hasPendingInventoryKey() {
		return dropInputPending || swapHandsInputPending;
	}

	public static void reserveInventoryKeys(boolean swapHands, boolean drop) {
		swapHandsInputPending = swapHands;
		dropInputPending = drop;
	}

	private static boolean beforeMovement() {
		return inTick.get() && !movementSentInTick.get() && !tickEnded.get();
	}

	public static void onNumberKeySelection(int slot) {
		numberKeySlot = slot;
	}

	// Opening a screen resets Swap and Drop, but Attack and Use are toggle-capable
	// bindings and retain their queued clicks for the rest of this input pass.
	public static void onInputScreen(net.minecraft.client.gui.screen.Screen screen) {
		inputScreen = screen;
		reserveInventoryKeys(false, false);
	}

	public static boolean queuedScreenAttack(net.minecraft.client.gui.screen.Screen screen) {
		return screen != null && screen == inputScreen && InputContext.isVanillaAttack();
	}

	private static boolean canSyncNumberKey(int slot) {
		if (slot < 0 || slot != numberKeySlot || !InputContext.isNativeInteraction() || hasPendingInventoryKey())
			return false;

		// After an instant break, queued Use can be the first vanilla call
		// that syncs the number key. Ongoing mining still blocks that Use.
		// Changing tools while re-clicking can abort the old break and start
		// its replacement in one click, before held mining syncs the slot.
		boolean restarting = InputContext.isDigRestart() && !digStartStopSentInTick.get()
				&& !blockActionSentInTick.get();
		boolean afterDigStart = !digProgressSentInTick.get() && (restarting || (nativeDigStart != null
				&& (InputContext.isVanillaMining() || (InputContext.isVanillaUse() && !digBlocksUse()))));
		// A miss does not sync the hotbar. The player's queued Use can be
		// the first operation that needs the newly selected slot.
		return (afterDigStart || queuedUseAfterMiss() || !actionSentInTick.get()
				|| swapHandsSentInTick.get() || droppingSentInTick.get())
				&& canProcessInventoryKey(afterDigStart, true);
	}

	private static boolean queuedUseAfterMiss() {
		return nativeAirSwing && InputContext.isVanillaUse() && !nonNativeUseInTick;
	}

	public static boolean hasBlockedPendingSlotSync() {
		if (!gameplayInput) return false;
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc == null || mc.player == null || mc.interactionManager == null
				|| !(mc.interactionManager instanceof dlindustries.uk.daduncs.mixin.ClientPlayerInteractionManagerAccessor accessor)) {
			return false;
		}
		int selectedSlot = mc.player.getInventory().getSelectedSlot();
		if (selectedSlot == accessor.getLastSelectedSlot() || lastSentSlot.get() == selectedSlot) {
			return false;
		}
		return ((slotSentInTick.get() || actionSentInTick.get()) && !canSyncNumberKey(selectedSlot))
				|| movementSentInTick.get() || tickEnded.get() || !inTick.get()
				|| inventoryBlocksInput() || hasPendingInventoryKey()
				|| (mc.currentScreen != null && !queuedSelection(selectedSlot))
				|| mc.getOverlay() != null || !isWindowReady(mc);
	}

	private static boolean queuedSelection(int slot) {
		return slot >= 0 && slot == numberKeySlot && inputScreen != null
				&& MinecraftClient.getInstance().currentScreen == inputScreen
				&& (InputContext.isVanillaUse() || InputContext.isVanillaAttack() || InputContext.isVanillaRelease());
	}

	private static boolean canStartWorldAction() {
		return beforeMovement() && !inventoryBlocksInput() && !hasPendingInventoryKey()
				&& !isSlotPending() && !hasBlockedPendingSlotSync();
	}

	public static boolean canDropNow() {
		return !gameplayInput || canProcessInventoryKey(false, false);
	}

	private static boolean canProcessInventoryKey(boolean afterDigStart, boolean syncingSelection) {
		MinecraftClient mc = MinecraftClient.getInstance();
		return beforeMovement() && (!airSwingSentInTick || (syncingSelection && queuedUseAfterMiss()))
				&& !inventoryBlocksInput()
				&& (mc == null || mc.currentScreen == null || (syncingSelection && queuedSelection(numberKeySlot)))
				&& !isSlotPending() && !attackSentInTick.get()
				&& !entityInteractSentInTick.get() && !inventoryActionSentInTick.get()
				&& !releasingSentInTick.get()
				&& (afterDigStart || (!blockActionSentInTick.get() && !diggingSentInTick.get()))
				&& !useItemMainSentInTick.get() && !useItemOffSentInTick.get();
	}

	public static boolean canSwapHandsNow() {
		return !gameplayInput || (canDropNow() && !droppingSentInTick.get());
	}

	public static void finishDrop(boolean droppedItem) {
		if (!droppedItem) pendingDropSwing.set(false);
	}

	public static boolean canSwapSlotNow() {
		MinecraftClient mc = MinecraftClient.getInstance();
		boolean inputReady = mc == null || (mc.currentScreen == null && mc.getOverlay() == null && isWindowReady(mc)
				&& (mc.player == null || (!mc.player.isSpectator() && mc.player.isAlive() && !mc.player.isDead())));
		return canStartWorldAction() && !actionSentInTick.get() && !slotSentInTick.get() && inputReady;
	}

	public static boolean canAttackNow() {
		return canAttack(false);
	}

	public static boolean canAttackPacketNow() {
		return !gameplayInput || canAttack(InputContext.isVanillaAttack());
	}

	public static boolean canSwingAirNow() {
		if (!gameplayInput) return true;
		boolean repeatedBlockClick = InputContext.isVanillaAttack() && nativeDigStart != null;
		return canStartWorldAction()
				&& (InputContext.isVanillaAttack() || !attackSentInTick.get())
				&& !blockPlaceMainSentInTick.get()
				&& !blockPlaceOffSentInTick.get()
				&& (repeatedBlockClick || !digStartStopSentInTick.get())
				&& !entityInteractSentInTick.get()
				&& !inventoryActionSentInTick.get()
				&& !releasingSentInTick.get()
				&& (repeatedBlockClick || !diggingSentInTick.get())
				&& !useItemMainSentInTick.get()
				&& !useItemOffSentInTick.get()
				&& !suppressedActionInTick.get()
				&& (InputContext.isVanillaAttack() || !swingSentInTick.get());
	}

	private static boolean canAttack(boolean repeatedInput) {
		return canStartWorldAction()
				&& (repeatedInput || !attackSentInTick.get())
				&& !blockActionSentInTick.get()
				&& !entityInteractSentInTick.get()
				&& !inventoryActionSentInTick.get()
				&& !releasingSentInTick.get()
				&& !diggingSentInTick.get()
				&& !useItemMainSentInTick.get()
				&& !useItemOffSentInTick.get();
	}

	public static boolean canBlockActionNow() {
		return canBlockActionNow(Hand.MAIN_HAND);
	}

	private static boolean canBlockActionNow(Hand hand) {
		return canStartWorldAction()
				&& !entityInteractSentInTick.get() && !inventoryActionSentInTick.get()
				&& !releasingSentInTick.get() && !digBlocksUse()
				&& canFollowItemUse(hand);
	}

	// A queued Use still runs when a manual attack broke the block instantly.
	private static boolean digBlocksUse() {
		if (!diggingSentInTick.get()) return false;
		if (nativeDigStart == null || !InputContext.isVanillaUse()) return true;
		MinecraftClient mc = MinecraftClient.getInstance();
		return mc.interactionManager == null || mc.interactionManager.isBreakingBlock();
	}

	private static boolean canFollowItemUse(Hand hand) {
		if (hand == Hand.MAIN_HAND && InputContext.offhandStarted(
				blockPlaceOffSentInTick.get() || entityInteractOffSentInTick.get())) return false;
		return !usedHand(Hand.OFF_HAND) && (!usedHand(Hand.MAIN_HAND)
				|| (hand == Hand.OFF_HAND && mainItemFallsThrough));
	}

	private static boolean usedHand(Hand hand) {
		return InputContext.usedHand(hand,
				hand == Hand.MAIN_HAND ? useItemMainSentInTick.get() : useItemOffSentInTick.get(),
				hand == Hand.MAIN_HAND ? moduleUseMainSentInTick.get() : moduleUseOffSentInTick.get());
	}

	public static boolean shouldSwing(net.minecraft.util.ActionResult result) {
		return result instanceof net.minecraft.util.ActionResult.Success success
				&& success.swingSource() == net.minecraft.util.ActionResult.SwingSource.CLIENT;
	}

	public static void onInteractionResult(Hand hand, net.minecraft.util.ActionResult result, boolean itemUse) {
		onInteractionResult(hand, result, itemUse, null);
	}

	public static void onInteractionResult(Hand hand, net.minecraft.util.ActionResult result, boolean itemUse, net.minecraft.item.Item usedItem) {
		InputContext.recordResult(result);
		// A cooling pearl can pass a shared click to the offhand. Once
		// either hand accepts it, the pending press has been served.
		if (result.isAccepted() && InputContext.isVanillaUse()) {
			var system = dlindustries.uk.daduncs.System.INSTANCE;
			if (system != null && system.getModuleManager() != null) {
				var pearl = system.getModuleManager().getModule(dlindustries.uk.daduncs.module.modules.misc.KeyPearl.class);
				if (pearl != null && pearl.isEnabled()) pearl.onSharedUseAccepted(usedItem == net.minecraft.item.Items.ENDER_PEARL);
			}
		}
		if (itemUse && hand == Hand.MAIN_HAND) mainItemFallsThrough = !(result instanceof net.minecraft.util.ActionResult.Success);
		if (shouldSwing(result)) pendingUseSwing = hand;
	}

	public static boolean canStartItemUseNow() {
		if (!gameplayInput) return true;

		if (moduleUseMainSentInTick.get() || moduleUseOffSentInTick.get()) return false;
		return canStartWorldAction()
				&& !inventoryActionSentInTick.get()
				&& !digBlocksUse()
				&& !releasingSentInTick.get();
	}

	public static boolean canUseItemNow(Hand hand) {
		if (!gameplayInput) return true;
		if (!canStartWorldAction()
				|| inventoryActionSentInTick.get() || releasingSentInTick.get()
				|| digBlocksUse()) {
			return false;
		}
		return canFollowItemUse(hand);
	}

	public static boolean canInventoryActionNow() {
		if (!gameplayInput) return true;
		if (!inTick.get()) {
			MinecraftClient mc = MinecraftClient.getInstance();
			return mc == null || mc.currentScreen != null;
		}
		return !airSwingSentInTick && !hasPendingInventoryKey() && !movementSentInTick.get()
				&& !attackSentInTick.get() && !blockActionSentInTick.get()
				&& !entityInteractSentInTick.get() && !diggingSentInTick.get()
				&& !droppingSentInTick.get() && !swapHandsSentInTick.get()
				&& !inventoryActionSentInTick.get() && !releasingSentInTick.get()
				&& !useItemMainSentInTick.get() && !useItemOffSentInTick.get();
	}

	public static boolean canClickSlotNow() {
		if (!gameplayInput) return true;
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc != null && mc.currentScreen == null) return false;
		return canInventoryActionNow();
	}

	public static void onSuppressedAction() {
		if (gameplayInput && inTick.get()) {
			suppressedActionInTick.set(true);
		}
	}

	public static boolean canStartStopDigNow() {
		return canDig(false);
	}

	public static boolean canHandleBlockInput(BlockPos pos) {
		return canDig(nativeDigStart != null && nativeDigStart.equals(pos) && InputContext.isVanillaMining());
	}

	private static boolean canDig(boolean continuing) {
		if (!gameplayInput) return true;
		// Vanilla processes held mining after Use and checks active item use itself.
		boolean heldAfterUse = InputContext.isHeldMining() && !nonNativeUseInTick;
		return canStartWorldAction() && !attackSentInTick.get()
				&& (heldAfterUse || (!isBlockPlaceSent() && !isUseItemSent()))
				&& (continuing || !digStartStopSentInTick.get()) && !digProgressSentInTick.get()
				&& !entityInteractSentInTick.get() && !inventoryActionSentInTick.get()
				&& (!releasingSentInTick.get() || (nativeReleaseInTick && InputContext.isHeldMining()));
	}

	public static boolean canUpdateDigProgressNow() {
		return canStartStopDigNow();
	}

	public static void onAttackBlockAccepted() {
		if (inTick.get()) {
			pendingDigSwing.set(true);
			suppressedActionInTick.set(false);
		}
	}

	public static void onDigProgressAccepted() {
		if (inTick.get()) {
			digProgressSentInTick.set(true);
			diggingSentInTick.set(true);
			actionSentInTick.set(true);
			pendingDigSwing.set(true);
			suppressedActionInTick.set(false);
		}
	}

	public static boolean canInteractEntityNow() {
		return canInteractEntityNow(Hand.MAIN_HAND);
	}

	public static boolean canInteractEntityNow(Hand hand) {
		if (!gameplayInput) return true;
		return canStartWorldAction() && !blockActionSentInTick.get()
				&& !inventoryActionSentInTick.get() && !releasingSentInTick.get()
				&& !diggingSentInTick.get() && canFollowItemUse(hand);
	}

	public static boolean canInteractEntityNow(Hand hand, net.minecraft.entity.Entity target) {
		if (!gameplayInput) return true;
		if (!canInteractEntityNow(hand)) return false;
		int prevId = lastInteractEntityId.get();
		return !entityInteractSentInTick.get() || target == null || prevId == -1 || target.getId() == prevId;
	}

	private static boolean sameBlockHit(net.minecraft.util.hit.BlockHitResult a, net.minecraft.util.hit.BlockHitResult b) {
		return a.getBlockPos().equals(b.getBlockPos())
				&& a.isInsideBlock() == b.isInsideBlock()
				&& a.isAgainstWorldBorder() == b.isAgainstWorldBorder()
				&& a.getSide() == b.getSide()
				&& a.getPos().equals(b.getPos());
	}

	public static boolean canInteractBlockNow(Hand hand, net.minecraft.util.hit.BlockHitResult hit) {
		if (!gameplayInput) return true;
		if (!canBlockActionNow(hand)) return false;
		if (hit == null || hit.getType() != net.minecraft.util.hit.HitResult.Type.BLOCK) return false;
		var previous = hand == Hand.MAIN_HAND ? lastPlaceMainHit : lastPlaceOffHit;
		if (previous != null && !sameBlockHit(previous, hit)) return false;
		if (hand == Hand.OFF_HAND && lastPlaceMainHit != null && !sameBlockHit(lastPlaceMainHit, hit)) return false;
		return true;
	}

	public static float getLastSentYaw() {
		if (hasSentRotation) return lastSentYaw;
		MinecraftClient mc = MinecraftClient.getInstance();
		return mc.player != null ? mc.player.getYaw() : 0.0f;
	}

	public static float getLastSentPitch() {
		if (hasSentRotation) return lastSentPitch;
		MinecraftClient mc = MinecraftClient.getInstance();
		return mc.player != null ? mc.player.getPitch() : 0.0f;
	}

	public static boolean hasSentRotation() {
		return hasSentRotation;
	}

	public static void onTickStart(boolean gameplay) {
		gameplayInput = gameplay;
		inTick.set(true);
		movementSentInTick.set(false);
		tickEnded.set(false);
		resetTickActions();
		if (nextTickInventoryClick) {
			nextTickInventoryClick = false;
			inventoryActionSentInTick.set(true);
			actionSentInTick.set(true);
		}
		dlindustries.uk.daduncs.utils.rotation.SilentRot.tickOrphanReturn(MinecraftClient.getInstance());
		flushPendingSlot();
	}

	public static void onTickEnd() {
		serverSelectedSlot.set(-1);
		inTick.set(false);
		movementSentInTick.set(true);
		tickEnded.set(true);
		resetTickActions();
	}

	private static void resetTickActions() {
		numberKeySlot = -1;
		inputScreen = null;
		nativeDigStart = null;
		inventoryOpen = InventoryOpen.NONE;
		reserveInventoryKeys(false, false);
		pendingDropSwing.set(false);
		mainItemFallsThrough = false;
		pendingUseSwing = null;
		actionSentInTick.set(false);
		attackSentInTick.set(false);
		blockActionSentInTick.set(false);
		blockPlaceMainSentInTick.set(false);
		blockPlaceOffSentInTick.set(false);
		lastPlaceMainHit = null;
		lastPlaceOffHit = null;
		entityInteractSentInTick.set(false);
		entityInteractOffSentInTick.set(false);
		lastInteractEntityId.set(-1);
		inventoryActionSentInTick.set(false);
		releasingSentInTick.set(false);
		nativeReleaseInTick = false;
		nonNativeUseInTick = false;
		diggingSentInTick.set(false);
		digStartStopSentInTick.set(false);
		digProgressSentInTick.set(false);
		useItemMainSentInTick.set(false);
		useItemOffSentInTick.set(false);
		moduleUseMainSentInTick.set(false);
		moduleUseOffSentInTick.set(false);
		droppingSentInTick.set(false);
		swapHandsSentInTick.set(false);
		slotSentInTick.set(false);
		pendingAttackSwing.set(false);
		pendingDigSwing.set(false);
		swingSentInTick.set(false);
		airSwingSentInTick = false;
		nativeAirSwing = false;
		suppressedActionInTick.set(false);
	}

	public static void reset() {
		serverSelectedSlot.set(-1);
		gameplayInput = false;
		nextTickInventoryClick = false;
		inTick.set(false);
		movementSentInTick.set(false);
		tickEnded.set(false);
		resetTickActions();
		clearPreTickSlot();
		pendingSlot.set(-1);
		lastSentSlot.set(-1);
		lastSentYaw = 0.0f;
		lastSentPitch = 0.0f;
		hasSentRotation = false;
	}

	public static void onServerPositionLook(PlayerPositionLookS2CPacket packet) {
		if (packet != null) {
			var relatives = packet.relatives();
			float newYaw = relatives.contains(PositionFlag.Y_ROT) ? lastSentYaw + packet.change().yaw() : packet.change().yaw();
			float newPitch = relatives.contains(PositionFlag.X_ROT) ? lastSentPitch + packet.change().pitch() : packet.change().pitch();
			if (Float.isFinite(newYaw)) {
				lastSentYaw = newYaw;
			}
			if (Float.isFinite(newPitch)) {
				lastSentPitch = Math.max(-90.0f, Math.min(90.0f, newPitch));
			}
			hasSentRotation = true;
		}
		onServerPositionLook();
	}

	public static void onServerPositionLook() {
		dlindustries.uk.daduncs.utils.rotation.SilentRot.stop();
	}

	public static void onServerRespawn() {
		serverSelectedSlot.set(-1);
		pendingSlot.set(-1);
		lastSentSlot.set(-1);
		resetTickActions();
		clearPreTickSlot();
		hasSentRotation = false;
		dlindustries.uk.daduncs.utils.rotation.SilentRot.stop();
	}

	public static void onServerSelectedSlot(int slot) {

		serverSelectedSlot.set(slot);
		lastSentSlot.set(-1);
		pendingSlot.set(-1);
	}

	public static void onPacketReceive(Packet<?> packet) {
		if (packet instanceof UpdateSelectedSlotS2CPacket slotPacket) {
			onServerSelectedSlot(slotPacket.slot());
		} else if (packet instanceof PlayerPositionLookS2CPacket posPacket) {
			onServerPositionLook(posPacket);
		} else if (packet instanceof GameJoinS2CPacket) {
			reset();
		} else if (packet instanceof PlayerRespawnS2CPacket) {
			onServerRespawn();
		}
	}

	public static boolean isActionPacket(Packet<?> packet) {
		return packet instanceof PlayerInteractEntityC2SPacket ||
				packet instanceof PlayerInteractBlockC2SPacket ||
				packet instanceof PlayerInteractItemC2SPacket ||
				packet instanceof PlayerActionC2SPacket;
	}

	private static boolean isPostMovementSuppressedPacket(Packet<?> packet) {
		if (!isActionPacket(packet)) {
			return false;
		}
		if (packet instanceof PlayerActionC2SPacket actionPacket) {
			PlayerActionC2SPacket.Action action = actionPacket.getAction();

			if (action == PlayerActionC2SPacket.Action.RELEASE_USE_ITEM ||
					action == PlayerActionC2SPacket.Action.ABORT_DESTROY_BLOCK) {
				return false;
			}
		}
		return true;
	}

	private static int getEntityId(PlayerInteractEntityC2SPacket packet) {
		if (packet instanceof dlindustries.uk.daduncs.mixin.PlayerInteractEntityC2SPacketAccessor accessor) {
			return accessor.getEntityId();
		}
		try {
			var field = PlayerInteractEntityC2SPacket.class.getDeclaredField("entityId");
			field.setAccessible(true);
			return field.getInt(packet);
		} catch (Exception ignored) {
			return -1;
		}
	}

	public static boolean filterPacket(Packet<?> packet) {

		if (packet instanceof HandSwingC2SPacket swing && InputContext.consumeExpectedSwing(swing.getHand())) return false;
		if (packet instanceof ClientTickEndC2SPacket) {
			inTick.set(false);
			movementSentInTick.set(true);
			tickEnded.set(true);
			resetTickActions();
			return false;
		}

		if (packet instanceof PlayerMoveC2SPacket movePacket) {
			movementSentInTick.set(true);
			if (movePacket.changesLook()) {
				lastSentYaw = movePacket.getYaw(lastSentYaw);
				lastSentPitch = movePacket.getPitch(lastSentPitch);
				hasSentRotation = true;
			}
			return false;
		}

		if (!gameplayInput) {
			if (packet instanceof UpdateSelectedSlotC2SPacket slot) lastSentSlot.set(slot.getSelectedSlot());
			return false;
		}

		if (isPostMovementSuppressedPacket(packet)) {
			if (movementSentInTick.get() || tickEnded.get() || !inTick.get()) {
				suppressedActionInTick.set(true);
				return true;
			}
		}

		if (isSlotPending() && (packet instanceof PlayerInteractEntityC2SPacket
				|| packet instanceof PlayerInteractBlockC2SPacket
				|| packet instanceof PlayerInteractItemC2SPacket)) {
			suppressedActionInTick.set(true);
			return true;
		}

		if (packet instanceof PlayerInteractEntityC2SPacket entityPacket) {
			final boolean[] isAttack = {false};
			final Hand[] interactionHand = {Hand.MAIN_HAND};
			entityPacket.handle(new PlayerInteractEntityC2SPacket.Handler() {
				@Override
				public void interact(Hand hand) { interactionHand[0] = hand; }

				@Override
				public void interactAt(Hand hand, net.minecraft.util.math.Vec3d pos) { interactionHand[0] = hand; }

				@Override
				public void attack() {
					isAttack[0] = true;
				}
			});

			if (isAttack[0]) {
				if (!canAttackPacketNow() || (isHoldingPiercingWeapon() && !InputContext.isSpectatorSelection())) {
					suppressedActionInTick.set(true);
					return true;
				}
				suppressedActionInTick.set(false);
				actionSentInTick.set(true);
				attackSentInTick.set(true);
				pendingAttackSwing.set(true);
			} else {
				int entityId = getEntityId(entityPacket);
				int prevId = lastInteractEntityId.get();
				boolean entityMismatch = entityInteractSentInTick.get() && entityId != -1 && prevId != -1 && entityId != prevId;
				if (!canInteractEntityNow(interactionHand[0]) || entityMismatch) {
					suppressedActionInTick.set(true);
					return true;
				}
				suppressedActionInTick.set(false);
				actionSentInTick.set(true);
				entityInteractSentInTick.set(true);
				if (interactionHand[0] == Hand.OFF_HAND) {
					entityInteractOffSentInTick.set(true);
					InputContext.recordOffhandInteraction();
				}
				if (entityId != -1) {
					lastInteractEntityId.set(entityId);
				}
			}
			return false;
		}

		if (packet instanceof PlayerInteractBlockC2SPacket blockPacket) {
			if (!canInteractBlockNow(blockPacket.getHand(), blockPacket.getBlockHitResult())) {
				suppressedActionInTick.set(true);
				return true;
			}

			if (!InputContext.isVanillaUse()) nonNativeUseInTick = true;
			boolean isMain = blockPacket.getHand() == Hand.MAIN_HAND;
			net.minecraft.util.hit.BlockHitResult hitNow = blockPacket.getBlockHitResult();

			suppressedActionInTick.set(false);
			actionSentInTick.set(true);
			blockActionSentInTick.set(true);
			if (isMain) {
				blockPlaceMainSentInTick.set(true);
				lastPlaceMainHit = hitNow;
			} else {
				blockPlaceOffSentInTick.set(true);
				InputContext.recordOffhandInteraction();
				lastPlaceOffHit = hitNow;
			}
			return false;
		}

		if (packet instanceof PlayerInteractItemC2SPacket itemPacket) {
			boolean isMain = itemPacket.getHand() == Hand.MAIN_HAND;
			if (!canUseItemNow(itemPacket.getHand())) {
				suppressedActionInTick.set(true);
				return true;
			}

			suppressedActionInTick.set(false);
			actionSentInTick.set(true);
			if (!InputContext.isVanillaUse()) nonNativeUseInTick = true;
			InputContext.recordHandUse(itemPacket.getHand());
			if (isMain) {
				mainItemFallsThrough = false;
				useItemMainSentInTick.set(true);
				if (InputContext.isModuleUse()) moduleUseMainSentInTick.set(true);
			} else {
				useItemOffSentInTick.set(true);
				if (InputContext.isModuleUse()) moduleUseOffSentInTick.set(true);
			}
			return false;
		}

		if (packet instanceof PlayerActionC2SPacket actionPacket) {
			PlayerActionC2SPacket.Action action = actionPacket.getAction();
			if (action == PlayerActionC2SPacket.Action.START_DESTROY_BLOCK ||
					action == PlayerActionC2SPacket.Action.STOP_DESTROY_BLOCK) {
				if (!canStartStopDigNow()) {
					suppressedActionInTick.set(true);
					return true;
				}
				suppressedActionInTick.set(false);
				actionSentInTick.set(true);
				blockActionSentInTick.set(true);
				diggingSentInTick.set(true);
				digStartStopSentInTick.set(true);
				nativeDigStart = action == PlayerActionC2SPacket.Action.START_DESTROY_BLOCK && InputContext.isVanillaAttack()
						? actionPacket.getPos().toImmutable() : null;
				pendingDigSwing.set(true);
			} else if (action == PlayerActionC2SPacket.Action.STAB) {
				if (!canAttackPacketNow() || !isHoldingPiercingWeapon()) {
					suppressedActionInTick.set(true);
					return true;
				}
				suppressedActionInTick.set(false);
				actionSentInTick.set(true);
				attackSentInTick.set(true);
				pendingAttackSwing.set(true);
			} else if (action == PlayerActionC2SPacket.Action.RELEASE_USE_ITEM) {
				actionSentInTick.set(true);
				releasingSentInTick.set(true);
				nativeReleaseInTick = InputContext.isVanillaRelease();
			} else if (action == PlayerActionC2SPacket.Action.ABORT_DESTROY_BLOCK) {
				InputContext.noteDigAbort();
				nativeDigStart = null;

				actionSentInTick.set(true);
				diggingSentInTick.set(true);
			} else if (action == PlayerActionC2SPacket.Action.DROP_ITEM
					|| action == PlayerActionC2SPacket.Action.DROP_ALL_ITEMS) {
				if (!canDropNow()) {
					suppressedActionInTick.set(true);
					return true;
				}
				dropInputPending = false;
				suppressedActionInTick.set(false);
				pendingDropSwing.set(true);
				actionSentInTick.set(true);
				droppingSentInTick.set(true);
			} else if (action == PlayerActionC2SPacket.Action.SWAP_ITEM_WITH_OFFHAND) {
				if (!canSwapHandsNow()) {
					suppressedActionInTick.set(true);
					return true;
				}
				swapHandsInputPending = false;
				suppressedActionInTick.set(false);
				actionSentInTick.set(true);
				swapHandsSentInTick.set(true);
			} else {
				actionSentInTick.set(true);
			}
			return false;
		}

		if (packet instanceof HandSwingC2SPacket swingPacket) {
			if (movementSentInTick.get() || tickEnded.get() || !inTick.get()) {
				return true;
			}
			boolean required = (pendingAttackSwing.get() && swingPacket.getHand() == Hand.MAIN_HAND)
					|| (pendingDropSwing.get() && swingPacket.getHand() == Hand.MAIN_HAND)
					|| (pendingDigSwing.get() && swingPacket.getHand() == Hand.MAIN_HAND)
					|| pendingUseSwing == swingPacket.getHand();
			boolean wasSuppressed = suppressedActionInTick.get();
			if (!required && (swingPacket.getHand() == Hand.OFF_HAND || !canSwingAirNow())) {
				if (swingPacket.getHand() == Hand.MAIN_HAND && wasSuppressed) {
					suppressedActionInTick.set(false);
				}
				return true;
			}
			if (swingPacket.getHand() == Hand.MAIN_HAND) {
				pendingAttackSwing.set(false);
				pendingDropSwing.set(false);
				pendingDigSwing.set(false);
			}
			if (pendingUseSwing == swingPacket.getHand()) pendingUseSwing = null;
			if (!required) {
				airSwingSentInTick = true;
				nativeAirSwing = InputContext.isVanillaAttack();
				actionSentInTick.set(true);
			}
			swingSentInTick.set(true);
			return false;
		}

		if (packet instanceof CloseHandledScreenC2SPacket) {
			if (inTick.get()) {
				actionSentInTick.set(true);
				inventoryActionSentInTick.set(true);
			}
			return false;
		}

		if (packet instanceof ClickSlotC2SPacket) {
			if (!canClickSlotNow()) return true;
			if (inTick.get()) {
				actionSentInTick.set(true);
				inventoryActionSentInTick.set(true);
			}
			return false;
		}

		if (packet instanceof UpdateSelectedSlotC2SPacket slotPacket) {
			int slot = slotPacket.getSelectedSlot();

			boolean serverSync = serverSelectedSlot.getAndSet(-1) == slot;
			if (lastSentSlot.get() == slot) {
				pendingSlot.set(-1);
				return true;
			}

			MinecraftClient client = MinecraftClient.getInstance();
			// Number + inventory can open a screen before vanilla syncs the selection.
			boolean inputBlocked = !serverSync && !InputContext.isVanillaSlotSync() && !queuedSelection(slot) && client != null
					&& (client.currentScreen != null || client.getOverlay() != null || !isWindowReady(client));
			if (inputBlocked || inventoryBlocksInput() || (hasPendingInventoryKey() && slot != syncingKeySlot)
					|| ((slotSentInTick.get() || actionSentInTick.get()) && !canSyncNumberKey(slot))
					|| movementSentInTick.get() || tickEnded.get() || !inTick.get()) {
				pendingSlot.set(slot);
				return true;
			}

			numberKeySlot = -1;
			slotSentInTick.set(true);
			pendingSlot.set(-1);
			lastSentSlot.set(slot);
		}

		return false;
	}

	public static void syncInventoryKeySlot() {
		if (!gameplayInput || !hasPendingInventoryKey() || !beforeMovement() || isInventoryOpenReserved()
				|| slotSentInTick.get() || actionSentInTick.get()) return;
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.player == null || mc.interactionManager == null || mc.currentScreen != null
				|| mc.getOverlay() != null || !isWindowReady(mc)) return;
		var manager = (dlindustries.uk.daduncs.mixin.ClientPlayerInteractionManagerAccessor) mc.interactionManager;
		syncingKeySlot = mc.player.getInventory().getSelectedSlot();
		try {
			if (pendingSlot.getAndSet(-1) != -1) manager.setLastSelectedSlot(lastSentSlot.get());
			manager.syncSlot();
		} finally {
			syncingKeySlot = -1;
		}
	}

	public static void flushPendingSlot() {
		if (!isSlotPending()) return;
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc == null || mc.currentScreen != null || mc.getOverlay() != null || !isWindowReady(mc)
				|| mc.player == null || mc.interactionManager == null) {
			return;
		}
		if (pendingSlot.getAndSet(-1) != -1) {

			var manager = (dlindustries.uk.daduncs.mixin.ClientPlayerInteractionManagerAccessor) mc.interactionManager;
			manager.setLastSelectedSlot(lastSentSlot.get());
			manager.syncSlot();
		}
	}
}
