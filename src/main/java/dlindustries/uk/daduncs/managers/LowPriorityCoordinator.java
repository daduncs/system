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

import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.ModuleManager;
import dlindustries.uk.daduncs.module.modules.cart.InvCart;
import dlindustries.uk.daduncs.module.modules.crystal.AnchorMacro;
import dlindustries.uk.daduncs.module.modules.crystal.AutoCrystal;
import dlindustries.uk.daduncs.module.modules.crystal.AutoInventoryTotem;
import dlindustries.uk.daduncs.module.modules.crystal.AutoOffhandTotem;
import dlindustries.uk.daduncs.module.modules.crystal.AutoRegear;
import dlindustries.uk.daduncs.module.modules.crystal.DHand;
import dlindustries.uk.daduncs.module.modules.crystal.DoubleAnchor;
import dlindustries.uk.daduncs.module.modules.crystal.DtapSetup;
import dlindustries.uk.daduncs.module.modules.crystal.HitManager;
import dlindustries.uk.daduncs.module.modules.crystal.LedgeDashPrepare;
import dlindustries.uk.daduncs.module.modules.crystal.UtilitySwapper;
import dlindustries.uk.daduncs.module.modules.mace.Grappler;
import dlindustries.uk.daduncs.module.modules.mace.MaceSwap;
import dlindustries.uk.daduncs.module.modules.misc.AutoPearlPull;
import dlindustries.uk.daduncs.module.modules.misc.AutoXP;
import dlindustries.uk.daduncs.module.modules.misc.ElytraSwap;
import dlindustries.uk.daduncs.module.modules.misc.FireworkMacro;
import dlindustries.uk.daduncs.module.modules.misc.KeyPearl;
import dlindustries.uk.daduncs.module.modules.render.Freecam;
import dlindustries.uk.daduncs.module.modules.spear.SpearLunge;
import dlindustries.uk.daduncs.module.modules.sword.MarlowTBot;
import dlindustries.uk.daduncs.module.modules.sword.SilentHitbox;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;

public final class LowPriorityCoordinator {
	private static Object activeRunner;
	private static Object screenOwner;
	private static Object chatMoveOwner;
	private static InventoryScreen managedScreen;
	private static boolean autoInventoryLocked;

	private LowPriorityCoordinator() {}

	public static void resetAll() {
		activeRunner = null;
		screenOwner = null;
		chatMoveOwner = null;
		managedScreen = null;
		autoInventoryLocked = false;
	}

	public static void beginRun(Object owner) {
		activeRunner = owner;
	}

	public static void releaseRunner(Object owner) {
		if (activeRunner == owner) {
			activeRunner = null;
		}
		if (chatMoveOwner == owner) {
			chatMoveOwner = null;
		}
	}

	public static void endRun(Object owner) {
		if (activeRunner == owner) {
			activeRunner = null;
		}
		if (chatMoveOwner == owner) {
			chatMoveOwner = null;
		}
		releaseManagedScreen(owner);
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc == null || mc.player == null || !mc.player.isAlive() || mc.player.isDead() || mc.player.isSpectator()) {
			resetAll();
		}
	}

	public static void setSuppressingMovementForChat(Object owner, boolean suppress) {
		if (suppress) {
			chatMoveOwner = owner;
		} else if (chatMoveOwner == owner) {
			chatMoveOwner = null;
		}
	}

	public static boolean isSuppressingMovementForChat() {
		return chatMoveOwner != null;
	}

	public static boolean isBlockingManualInput() {
		return activeRunner != null;
	}

	public static boolean isRunner(Object owner) {
		return activeRunner == owner;
	}

	public static void claimManagedScreen(Object owner, InventoryScreen screen) {
		screenOwner = owner;
		managedScreen = screen;
		autoInventoryLocked = false;
	}

	public static void lockAutoInventory(Object owner) {
		if (screenOwner == owner) {
			autoInventoryLocked = true;
		}
	}

	public static void releaseManagedScreen(Object owner) {
		if (screenOwner == owner) {
			screenOwner = null;
			managedScreen = null;
			autoInventoryLocked = false;
		}
	}

	public static boolean isManagedScreen(Screen screen) {
		return screen != null && managedScreen != null && screen == managedScreen;
	}

	public static boolean isManagedScreenActive() {
		MinecraftClient mc = MinecraftClient.getInstance();
		return mc != null && isManagedScreen(mc.currentScreen);
	}

	public static boolean isHoverTotemPaused() {
		return isManagedScreenActive() || isBlockingManualInput();
	}

	public static boolean isAutoInventoryLocked() {
		return (autoInventoryLocked && isManagedScreenActive())
				|| (isBlockingManualInput() && !isManagedScreenActive());
	}

	public static boolean isAutoInventoryWorking(InventoryScreen screen) {
		if (screen == null || !isManagedScreen(screen)) return false;
		ModuleManager mm = moduleManager();
		if (mm == null) return false;

		AutoInventoryTotem ait = mm.getModule(AutoInventoryTotem.class);
		if (ait != null && ait.isEnabled() && ait.hasPendingManagedWork(screen)) {
			return true;
		}

		InvCart invCart = mm.getModule(InvCart.class);
		if (invCart != null && invCart.isEnabled() && invCart.hasPendingManagedWork(screen)) {
			return true;
		}

		return false;
	}

	public static boolean isHigherPriorityModuleActive(Object requester) {
		if (AntibanbyDaduncs.isInventoryOpenReserved() || AntibanbyDaduncs.hasPendingInventoryKey()) {
			return true;
		}
		if (UtilitySwapper.isSwapping || SlotManager.INSTANCE.hasActiveSwaps() || MaceSwap.isSwapActive()) {
			return true;
		}
		ModuleManager mm = moduleManager();
		if (SilentRot.on() && !SilentRot.isOwnedBy(requester) && !SilentRot.isOrphanReturning()) {
			boolean heldByPreemptableRegear = requester instanceof LedgeDashPrepare
					&& mm != null && SilentRot.isOwnedBy(mm.getModule(AutoRegear.class));
			if (!heldByPreemptableRegear) {
				return true;
			}
		}

		if (mm == null) return false;

		if (isEnabled(mm, Freecam.class)) return true;

		MarlowTBot bot = mm.getModule(MarlowTBot.class);
		if (bot != null && bot.isEnabled()) return true;

		UtilitySwapper utilitySwapper = mm.getModule(UtilitySwapper.class);
		if (utilitySwapper != null && utilitySwapper.isEnabled()
				&& (utilitySwapper.holdsShieldUse() || utilitySwapper.isBusy())) {
			return true;
		}

		ElytraSwap elytraSwap = mm.getModule(ElytraSwap.class);
		if (elytraSwap != null && elytraSwap.isEnabled() && elytraSwap.isSwapping()) return true;

		HitManager hitManager = mm.getModule(HitManager.class);
		if (hitManager != null && hitManager.isEnabled() && hitManager.isSlamActive()) return true;

		MaceSwap maceSwap = mm.getModule(MaceSwap.class);
		if (maceSwap != null && maceSwap.isEnabled() && maceSwap.isSlamActive()) return true;

		SpearLunge spearLunge = mm.getModule(SpearLunge.class);
		if (spearLunge != null && spearLunge.isEnabled() && spearLunge.isLunging()) return true;

		AutoCrystal autoCrystal = mm.getModule(AutoCrystal.class);
		if (autoCrystal != null && autoCrystal.isEnabled()
				&& (autoCrystal.crystalling || autoCrystal.isAutoBopActive()
				|| autoCrystal.hasPendingAntiWeaknessRestore() || autoCrystal.hasPendingReleasePlace())) {
			return true;
		}

		Grappler grappler = mm.getModule(Grappler.class);
		if (grappler != null && grappler.isEnabled() && grappler.isThrowing()) return true;

		SilentHitbox silentHitbox = mm.getModule(SilentHitbox.class);
		if (silentHitbox != null && silentHitbox.isEnabled() && silentHitbox.isActive()) return true;

		DHand dhand = mm.getModule(DHand.class);
		if (dhand != null && dhand.isEnabled() && dhand.isBusy()) return true;

		AutoOffhandTotem autoOffhand = mm.getModule(AutoOffhandTotem.class);
		if (autoOffhand != null && autoOffhand.isEnabled() && autoOffhand.isBusy()) return true;

		DtapSetup dtap = mm.getModule(DtapSetup.class);
		if (dtap != null && dtap.isEnabled() && dtap.isBusy()) return true;

		DoubleAnchor doubleAnchor = mm.getModule(DoubleAnchor.class);
		if (doubleAnchor != null && doubleAnchor.isEnabled() && doubleAnchor.isBusy()) return true;

		AnchorMacro anchorMacro = mm.getModule(AnchorMacro.class);
		if (anchorMacro != null && anchorMacro.isEnabled() && anchorMacro.isBusy()) return true;

		KeyPearl keyPearl = mm.getModule(KeyPearl.class);
		if (keyPearl != null && keyPearl.isEnabled() && keyPearl.isBusy()) return true;

		FireworkMacro fireworkMacro = mm.getModule(FireworkMacro.class);
		if (fireworkMacro != null && fireworkMacro.isEnabled() && fireworkMacro.isBusy()) return true;

		AutoPearlPull pearlPull = mm.getModule(AutoPearlPull.class);
		if (pearlPull != null && pearlPull.isEnabled() && pearlPull.isBusy()) return true;

		AutoXP autoXP = mm.getModule(AutoXP.class);
		if (autoXP != null && autoXP.isEnabled() && autoXP.isBusy()) return true;

		return false;
	}

	private static boolean isEnabled(ModuleManager mm, Class<? extends Module> type) {
		Module module = mm.getModule(type);
		return module != null && module.isEnabled();
	}

	private static ModuleManager moduleManager() {
		return System.INSTANCE == null ? null : System.INSTANCE.getModuleManager();
	}
}
