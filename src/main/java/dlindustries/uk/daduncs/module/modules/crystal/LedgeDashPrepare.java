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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.managers.LowPriorityCoordinator;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.button;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.InventoryUtils;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import net.minecraft.block.ShapeContext;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.HashSet;
import java.util.Set;

public final class LedgeDashPrepare extends Module implements TickListener {

	private enum Phase {
		IDLE,
		OPENING_INV,
		SWAPPING,
		CLOSING_INV
	}

	private record SavedSlot(Identifier itemId, String potionSignature) {
		boolean matches(ItemStack stack) {
			if (stack == null || stack.isEmpty()) return false;
			Identifier id = Registries.ITEM.getId(stack.getItem());
			if (!itemId.equals(id)) return false;
			if (potionSignature != null && !potionSignature.isEmpty()) {
				return potionSignature.equals(InventoryUtils.getPotionEffectSignature(stack));
			}
			return true;
		}
	}

	private record SwapAction(int slotId, int hotbarSlot) {}

	private static final int TICK_PRIORITY = -1000;
	private static final int MAX_SIMULATION_TICKS = 120;
	private static final int PRE_YIELD_TIMEOUT_TICKS = 40;
	private static final String EXTRA_KEY = "rememberedHotbar";

	private final SavedSlot[] savedSlots = new SavedSlot[9];

	private final button rememberHotbar = new button(
			EncryptedString.of("Remember Hotbar"),
			"Remember",
			this::rememberCurrentHotbar
	).setDescription(EncryptedString.of("Saves your current hotbar layout as the combat hotbar"));

	private final number range = new number(EncryptedString.of("Pearl Landing Range"), 1.0, 20.0, 7.0, 0.5)
			.setDescription(EncryptedString.of("Restore your saved hotbar when a pearl is predicted to land within this many blocks of you."))
			.setShowDescription(true);

	private Phase phase = Phase.IDLE;
	private InventoryScreen managedScreen;
	private int screenOpenTick = -1;
	private int lastClickTick = -1;
	private boolean autoInvLocked;
	private boolean pendingDeferredClose;
	private int activePearlId = -1;
	private final Set<Integer> handledPearlIds = new HashSet<>();

	public LedgeDashPrepare() {
		super(EncryptedString.of("Ledge Dash Prepare"),
				EncryptedString.of("Restores your saved hotbar when an incoming pearl is about to land near you."),
				-1,
				Category.CRYSTAL);
		addSettings(rememberHotbar, range);
	}

	private void rememberCurrentHotbar() {
		if (mc.player == null) {
			rememberHotbar.showFeedback("Join world", 1500L);
			return;
		}

		PlayerInventory inv = mc.player.getInventory();
		int count = 0;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = inv.getStack(i);
			if (stack.isEmpty()) {
				savedSlots[i] = null;
			} else {
				Identifier id = Registries.ITEM.getId(stack.getItem());
				String potionSig = InventoryUtils.getPotionEffectSignature(stack);
				savedSlots[i] = new SavedSlot(id, potionSig);
				count++;
			}
		}

		rememberHotbar.showFeedback("Saved (" + count + ")", 1800L);
		if (System.INSTANCE != null && System.INSTANCE.getProfileManager() != null) {
			System.INSTANCE.getProfileManager().saveProfile();
		}
		if (System.INSTANCE != null && System.INSTANCE.getConfigManager() != null) {
			System.INSTANCE.getConfigManager().save();
		}
	}

	private boolean hasRememberedHotbar() {
		for (SavedSlot slot : savedSlots) {
			if (slot != null) return true;
		}
		return false;
	}

	@Override
	public void writeExtra(JsonObject moduleConfig) {
		if (!hasRememberedHotbar()) return;
		JsonArray array = new JsonArray();
		for (int i = 0; i < 9; i++) {
			SavedSlot slot = savedSlots[i];
			if (slot == null) {
				array.add(JsonNull.INSTANCE);
			} else {
				JsonObject obj = new JsonObject();
				obj.addProperty("item", slot.itemId.toString());
				if (slot.potionSignature != null && !slot.potionSignature.isEmpty()) {
					obj.addProperty("potion", slot.potionSignature);
				}
				array.add(obj);
			}
		}
		moduleConfig.add(EXTRA_KEY, array);
	}

	@Override
	public void readExtra(JsonObject moduleConfig) {
		resetExtra();
		if (moduleConfig == null || !moduleConfig.has(EXTRA_KEY) || !moduleConfig.get(EXTRA_KEY).isJsonArray()) {
			return;
		}
		JsonArray array = moduleConfig.getAsJsonArray(EXTRA_KEY);
		int len = Math.min(9, array.size());
		for (int i = 0; i < len; i++) {
			JsonElement elem = array.get(i);
			if (elem == null || elem.isJsonNull() || !elem.isJsonObject()) continue;
			JsonObject obj = elem.getAsJsonObject();
			if (!obj.has("item") || !obj.get("item").isJsonPrimitive()) continue;
			Identifier id = Identifier.tryParse(obj.get("item").getAsString());
			if (id == null) continue;
			String potionSig = obj.has("potion") && obj.get("potion").isJsonPrimitive()
					? obj.get("potion").getAsString()
					: "";
			savedSlots[i] = new SavedSlot(id, potionSig);
		}
	}

	@Override
	public void resetExtra() {
		for (int i = 0; i < 9; i++) {
			savedSlots[i] = null;
		}
	}

	@Override
	public void onEnable() {
		eventManager.add(TickListener.class, this, TICK_PRIORITY);
		resetRunState();
		handledPearlIds.clear();
		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(TickListener.class, this);
		cleanup(false);
		handledPearlIds.clear();
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		cleanup(false);
		handledPearlIds.clear();
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.world == null || mc.interactionManager == null
				|| !mc.player.isAlive() || mc.player.isSpectator()
				|| mc.getOverlay() != null || !mc.isWindowFocused()) {
			cleanup(false);
			return;
		}

		pruneHandledPearls();

		if (pendingDeferredClose) {
			if (managedScreen == null || mc.currentScreen != managedScreen) {
				cleanup(false);
			} else if (canSafelyCloseManagedScreen()) {
				mc.player.closeHandledScreen();
				cleanup(false);
			}
			return;
		}

		if (!meetsBaseConditions()) {
			if (phase != Phase.IDLE) {
				abortWithSafeClose(false);
			}
			return;
		}

		if (LowPriorityCoordinator.isHigherPriorityModuleActive(this)) {
			if (phase != Phase.IDLE) {
				abortWithSafeClose(true);
			}
			return;
		}

		if (phase == Phase.IDLE) {
			if (!hasRememberedHotbar()) return;
			if (computeNextBestSwap(mc.player.getInventory()) == null) return;

			int pearlId = findIncomingPearlWithinRange();
			if (pearlId == -1) return;

			AutoRegear.ScreenHandoff handoff = abortAutoRegearIfRunning();
			if (handoff == null && SilentRot.on() && !SilentRot.isOrphanReturning()) return;
			activePearlId = pearlId;
			LowPriorityCoordinator.beginRun(this);

			if (handoff != null && handoff.screen() != null && mc.currentScreen == handoff.screen()) {
				managedScreen = handoff.screen();
				LowPriorityCoordinator.claimManagedScreen(this, managedScreen);
				screenOpenTick = handoff.screenOpenTick();
				lastClickTick = handoff.lastClickTick();
				autoInvLocked = false;
				phase = Phase.SWAPPING;
			} else if (mc.currentScreen != null) {

				LowPriorityCoordinator.endRun(this);
				activePearlId = -1;
				return;
			} else {
				phase = Phase.OPENING_INV;
			}
		}

		switch (phase) {
			case OPENING_INV -> tickOpenInventory();
			case SWAPPING -> tickSwapping();
			case CLOSING_INV -> tickCloseInventory();
			default -> {}
		}
	}

	private boolean meetsBaseConditions() {
		if (mc.player.isInCreativeMode() || mc.interactionManager.hasRidingInventory()
				|| mc.player.isRiding() || !mc.player.isOnGround()) {
			return false;
		}
		ItemStack chest = mc.player.getEquippedStack(EquipmentSlot.CHEST);
		return !chest.isOf(Items.ELYTRA);
	}

	private AutoRegear.ScreenHandoff abortAutoRegearIfRunning() {
		if (System.INSTANCE == null || System.INSTANCE.getModuleManager() == null) return null;
		AutoRegear regear = System.INSTANCE.getModuleManager().getModule(AutoRegear.class);
		if (regear != null && regear.isRunning()) {
			return regear.abortForLedgeDash(true);
		}
		return null;
	}

	private void tickOpenInventory() {
		if (SilentRot.on()) {

			return;
		}
		if (computeNextBestSwap(mc.player.getInventory()) == null) {
			finishRun();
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
		mc.setScreen(managedScreen);
		if (mc.currentScreen != managedScreen) {
			LowPriorityCoordinator.releaseManagedScreen(this);
			managedScreen = null;
			return;
		}
		screenOpenTick = mc.player.age;
		lastClickTick = mc.player.age;
		autoInvLocked = false;
		phase = Phase.SWAPPING;
	}

	private void tickSwapping() {
		if (managedScreen == null || mc.currentScreen != managedScreen
				|| mc.player.currentScreenHandler != managedScreen.getScreenHandler()) {
			cleanup(false);
			return;
		}
		if (mc.player.isInCreativeMode() || mc.interactionManager.hasRidingInventory()) {
			abortWithSafeClose(false);
			return;
		}
		if (mc.interactionManager.isBreakingBlock()) {
			if (!AntibanbyDaduncs.isDiggingSent() && AntibanbyDaduncs.canInventoryActionNow()) {
				mc.interactionManager.cancelBlockBreaking();
			}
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
			if (AntibanbyDaduncs.isInventoryActionSent()) {
				return;
			}
		}

		SwapAction next = computeNextBestSwap(mc.player.getInventory());
		if (next == null) {
			phase = Phase.CLOSING_INV;
			return;
		}

		if (mc.player.age <= lastClickTick || !AntibanbyDaduncs.canClickSlotNow()) {
			return;
		}

		if (InventoryUtils.swapAnyInventorySlot(managedScreen, next.slotId, next.hotbarSlot)) {
			lastClickTick = mc.player.age;
			if (computeNextBestSwap(mc.player.getInventory()) == null) {
				phase = Phase.CLOSING_INV;
			}
		}
	}

	private void tickCloseInventory() {
		if (managedScreen == null || mc.currentScreen != managedScreen) {
			finishRun();
			return;
		}
		if (!canSafelyCloseManagedScreen()) {
			return;
		}
		mc.player.closeHandledScreen();
		finishRun();
	}

	private SwapAction computeNextBestSwap(PlayerInventory inv) {
		boolean[] satisfied = new boolean[9];
		boolean anyUnsatisfied = false;

		for (int i = 0; i < 9; i++) {
			SavedSlot desired = savedSlots[i];
			if (desired == null || desired.matches(inv.getStack(i))) {
				satisfied[i] = true;
			} else {
				anyUnsatisfied = true;
			}
		}
		if (!anyUnsatisfied) return null;

		for (int a = 0; a < 9; a++) {
			if (satisfied[a]) continue;
			for (int b = a + 1; b < 9; b++) {
				if (satisfied[b]) continue;
				if (savedSlots[b].matches(inv.getStack(a)) && savedSlots[a].matches(inv.getStack(b))) {
					return new SwapAction(36 + a, b);
				}
			}
		}

		for (int dst = 0; dst < 9; dst++) {
			if (satisfied[dst]) continue;
			SavedSlot want = savedSlots[dst];
			for (int src = 0; src < 9; src++) {
				if (src == dst) continue;
				if (savedSlots[src] != null && savedSlots[src].matches(inv.getStack(src))) continue;
				if (want.matches(inv.getStack(src))) {
					return new SwapAction(36 + src, dst);
				}
			}
		}

		for (int dst = 0; dst < 9; dst++) {
			if (satisfied[dst]) continue;
			SavedSlot want = savedSlots[dst];
			for (int src = 9; src < 36; src++) {
				if (want.matches(inv.getStack(src))) {
					return new SwapAction(src, dst);
				}
			}
		}

		return null;
	}

	private int findIncomingPearlWithinRange() {
		double maxDist = range.getValue();
		double maxDistSq = maxDist * maxDist;
		Vec3d playerPos = mc.player.getEntityPos();
		Vec3d eyePos = mc.player.getEyePos();

		for (Entity entity : mc.world.getEntities()) {
			if (!(entity instanceof EnderPearlEntity pearl) || !pearl.isAlive()) continue;
			if (handledPearlIds.contains(pearl.getId())) continue;

			Entity owner = pearl.getOwner();
			if (owner == mc.player) continue;

			if (owner == null && pearl.age <= 2 && pearl.getEntityPos().squaredDistanceTo(eyePos) < 3.24) {
				continue;
			}

			Vec3d landing = simulatePearlLanding(pearl);
			if (landing != null && landing.squaredDistanceTo(playerPos) <= maxDistSq) {
				return pearl.getId();
			}
		}
		return -1;
	}

	private Vec3d simulatePearlLanding(EnderPearlEntity pearl) {
		Vec3d pos = pearl.getEntityPos();
		Vec3d vel = pearl.getVelocity();
		if (vel.lengthSquared() < 1.0E-8) {
			return pos;
		}

		for (int tick = 0; tick < MAX_SIMULATION_TICKS; tick++) {
			Vec3d nextPos = pos.add(vel);
			BlockHitResult hit = mc.world.getCollisionsIncludingWorldBorder(new RaycastContext(
					pos,
					nextPos,
					RaycastContext.ShapeType.COLLIDER,
					RaycastContext.FluidHandling.NONE,
					ShapeContext.absent()
			));
			if (hit != null && hit.getType() != HitResult.Type.MISS) {
				return hit.getPos();
			}
			pos = nextPos;
			vel = vel.add(0.0, -0.03, 0.0).multiply(0.99F);
			if (pos.y < mc.world.getBottomY() - 16) {
				return null;
			}
		}
		return null;
	}

	private void pruneHandledPearls() {
		if (handledPearlIds.isEmpty() || mc.world == null) return;
		handledPearlIds.removeIf(id -> {
			Entity entity = mc.world.getEntityById(id);
			return !(entity instanceof EnderPearlEntity) || !entity.isAlive();
		});
	}

	private void finishRun() {
		if (activePearlId != -1) {
			handledPearlIds.add(activePearlId);
		}
		LowPriorityCoordinator.releaseManagedScreen(this);
		LowPriorityCoordinator.endRun(this);
		resetRunState();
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

	private void abortWithSafeClose(boolean higherPriorityTakeover) {
		if (managedScreen != null && mc.player != null && mc.currentScreen == managedScreen) {
			if (canSafelyCloseManagedScreen()) {
				mc.player.closeHandledScreen();
				cleanup(false);
				return;
			}
			if (isEnabled() && mc.isWindowFocused() && mc.getOverlay() == null
					&& mc.player.isAlive() && !mc.player.isSpectator()) {

				LowPriorityCoordinator.lockAutoInventory(this);
				pendingDeferredClose = true;
				phase = Phase.CLOSING_INV;
				return;
			}
		}
		cleanup(false);
	}

	private void cleanup(boolean allowClosePacket) {
		if (managedScreen != null) {
			if (allowClosePacket && canSafelyCloseManagedScreen()) {
				mc.player.closeHandledScreen();
			}
			LowPriorityCoordinator.releaseManagedScreen(this);
			managedScreen = null;
		}
		LowPriorityCoordinator.endRun(this);
		resetRunState();
	}

	private void resetRunState() {
		phase = Phase.IDLE;
		managedScreen = null;
		screenOpenTick = -1;
		lastClickTick = -1;
		autoInvLocked = false;
		pendingDeferredClose = false;
		activePearlId = -1;
	}
}
