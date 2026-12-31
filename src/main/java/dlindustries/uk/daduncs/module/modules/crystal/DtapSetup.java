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

import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.event.events.AttackListener;
import dlindustries.uk.daduncs.event.events.ItemUseListener;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.managers.InputContext;
import dlindustries.uk.daduncs.mixin.MinecraftClientAccessor;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.modules.client.ClickGUI;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.bind;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.*;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFW;

public final class DtapSetup extends Module implements TickListener, ItemUseListener, AttackListener {
	private final bind activateKey = new bind(EncryptedString.of("crystal bind"), GLFW.GLFW_KEY_UNKNOWN, false)
			.setDescription(EncryptedString.of("your crystal keybind"));
	private final bool checkPlace = new bool(EncryptedString.of("Check Place"), false)
			.setDescription(EncryptedString.of("Checks if you can place the obsidian on that block"));
	private final number switchDelay = new number(EncryptedString.of("Switch Delay"), 0, 20, 0, 1);
	private final number switchChance = new number(EncryptedString.of("Switch Chance"), 0, 100, 100, 1);
	private final number placeDelay = new number(EncryptedString.of("Place Delay"), 0, 20, 0, 1);
	private final number placeChance = new number(EncryptedString.of("Place Chance"), 0, 100, 100, 1).setDescription(EncryptedString.of("Randomization"));

	private final TimerUtils switchTimer = new TimerUtils();
	private final TimerUtils placeTimer = new TimerUtils();
	private long lastObsidianPlaceTime = 0;
	private BlockPos lastObsidianPos;
	private boolean activateKeyWasPressed;
	private boolean active;
	private boolean crystalling;
	private boolean delegatedAutoCrystal;
	private record PendingObsidian(int slot, BlockPos target) {}
	private PendingObsidian pendingObsidian;
	private int pendingCrystalSlot = -1;

	public DtapSetup() {
		super(EncryptedString.of("DtapSetup"),
				EncryptedString.of("automatically sets up an obsidian crystal the second you press your crystal keybind provided you are holding right click"),
				-1,
				Category.CRYSTAL);
		addSettings(activateKey, checkPlace, switchDelay, switchChance, placeDelay, placeChance);
	}

	@Override
	public void onEnable() {

		eventManager.add(TickListener.class, this, 1);
		eventManager.add(ItemUseListener.class, this);
		eventManager.add(AttackListener.class, this);
		reset();

		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(TickListener.class, this);
		eventManager.remove(ItemUseListener.class, this);
		eventManager.remove(AttackListener.class, this);
		reset();
		super.onDisable();
	}

	public boolean isBusy() {
		return active || crystalling;
	}

	@Override
	public void onTick() {
		pendingObsidian = null;
		pendingCrystalSlot = -1;
		if (mc.player == null || mc.world == null || mc.currentScreen != null
				|| mc.player.isRiding() || mc.player.isUsingItem() || !mc.player.isAlive() || mc.player.isSpectator()
				|| mc.getOverlay() != null || !mc.isWindowFocused()) {
			reset();
			return;
		}
		if (AntibanbyDaduncs.isInventoryOpenReserved() || AntibanbyDaduncs.hasPendingInventoryKey()) {
			return;
		}

		long switchDelayMs = switchDelay.getValueLong() * 50L;
		long placeDelayMs = placeDelay.getValueLong() * 50L;

		if (ClickGUI.randomisedTiming.getValue()) {
			long variance = ClickGUI.variance.getValueLong();
			if (switchDelayMs > 0L) {
				switchDelayMs += (long) (Math.random() * variance);
			}
			if (placeDelayMs > 0L) {
				placeDelayMs += (long) (Math.random() * variance);
			}
		}

		boolean switchReady = switchDelayMs == 0L || switchTimer.hasReached(switchDelayMs);
		boolean placeReady = placeDelayMs == 0L || placeTimer.hasReached(placeDelayMs);

		boolean isActivateKeyPressed = (activateKey.getKey() != -1 && KeyUtils.isKeyPressed(activateKey.getKey()));
		boolean isRmbPressed = GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
		boolean isHoldingCrystal = mc.player.isHolding(Items.END_CRYSTAL);
		if ((isActivateKeyPressed || crystalling || delegatedAutoCrystal) && AutoCrystal.manualHitPending()) {
			if (delegatedAutoCrystal) {
				var delegated = getAutoCrystal();
				if (delegated != null && !delegated.isEnabled()) delegated.yieldToManualHit();
			}
			return;
		}

		boolean fJustPressed = isActivateKeyPressed && !activateKeyWasPressed;
		activateKeyWasPressed = isActivateKeyPressed;

		if (!SilentRot.on()) {
			WorldUtils.refreshCrosshairTarget();
		}

		AutoCrystal autoCrystal = getAutoCrystal();

		if (delegatedAutoCrystal && autoCrystal != null && !autoCrystal.isEnabled()
				&& autoCrystal.isFinishingLastCrystal()) {
			autoCrystal.onTick();
			return;
		}

		if (fJustPressed && crystalling) {
			if (mc.crosshairTarget instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
				BlockPos targetPos = hit.getBlockPos();
				boolean isObiOrBedrock = BlockUtils.isBlock(targetPos, Blocks.OBSIDIAN) || BlockUtils.isBlock(targetPos, Blocks.BEDROCK);
				boolean isSameRecentObi = targetPos.equals(lastObsidianPos) && (java.lang.System.currentTimeMillis() - lastObsidianPlaceTime < 500);

				if (!isObiOrBedrock && !isSameRecentObi) {
					crystalling = false;
					active = false;
					switchTimer.reset();
					placeTimer.reset();
					clearDelegatedAutoCrystal();
				}
			}
		}

		boolean pendingAntiWeaknessRestore = crystalling
				&& delegatedAutoCrystal
				&& autoCrystal != null
				&& !autoCrystal.isEnabled()
				&& autoCrystal.hasPendingAntiWeaknessRestore();

		if (isActivateKeyPressed || (crystalling && isRmbPressed && (isHoldingCrystal || mc.player.isHolding(Items.OBSIDIAN) || pendingAntiWeaknessRestore))) {
			// A separate number key plus Use selects the intended item before
			// the click, even if setup would otherwise switch from a weapon.
			boolean freshUse = ((dlindustries.uk.daduncs.mixin.KeyBindingAccessor) mc.options.useKey).getTimesPressed() > 0;
			if (!pendingAntiWeaknessRestore && freshUse) {
				int next = InputContext.queuedHotbarSlot();
				if (next >= 0 && !isSetupKey(mc.options.hotbarKeys[next])) {
					var chosen = mc.player.getInventory().getStack(next);
					if (!chosen.isOf(Items.END_CRYSTAL) && !chosen.isOf(Items.OBSIDIAN)) {
						drainSetupKey();
						reset();
						return;
					}
				}
			}
			if (mc.crosshairTarget instanceof BlockHitResult hitResult && mc.crosshairTarget.getType() == HitResult.Type.BLOCK) {
				boolean isObiOrBedrock = BlockUtils.isBlock(hitResult.getBlockPos(), Blocks.OBSIDIAN)
						|| BlockUtils.isBlock(hitResult.getBlockPos(), Blocks.BEDROCK);
				// Don't claim a crystal click when setup can't start. Even a
				// failed vanilla use sets the cooldown for the next held item.
				if (!crystalling && mc.player.getMainHandStack().isOf(Items.END_CRYSTAL)
						&& (isObiOrBedrock ? !CrystalUtils.canPlaceOrBreakAbove(hitResult.getBlockPos())
						: !InventoryUtils.hasItemInHotbar(item -> item == Items.OBSIDIAN))) {
					if (isObiOrBedrock) drainSetupKey();
					active = false;
					return;
				}
				if (!active && checkPlace.getValue() && !isObiOrBedrock
						&& !BlockUtils.canPlaceBlockClient(hitResult.getBlockPos().offset(hitResult.getSide()))) {
					return;
				}
			}

			ItemStack mainHandStack = mc.player.getMainHandStack();

			if (!(WorldUtils.isWeapon(mainHandStack) || mainHandStack.isOf(Items.MACE) || mainHandStack.isOf(Items.END_CRYSTAL) || mainHandStack.isOf(Items.OBSIDIAN))) {
				reset();
				return;
			}

			// A fresh attack has not yet set the mining flag. Let vanilla
			// decide whether that attack leaves a block available for Use.
			if (!pendingAntiWeaknessRestore && InputContext.hasQueuedAttack()
					&& ((MinecraftClientAccessor) mc).getAttackCooldown() <= 0
					&& mc.crosshairTarget instanceof BlockHitResult target && target.getType() == HitResult.Type.BLOCK) return;

			// A miss or an unrelated entity can't start setup. Let the
			// original click reach the entity or fall through to the offhand.
			if (!crystalling && (mc.crosshairTarget == null || mc.crosshairTarget.getType() != HitResult.Type.BLOCK)
					&& !(mc.crosshairTarget instanceof EntityHitResult e && e.getEntity() instanceof EndCrystalEntity)) {
				active = false;
				return;
			}
			active = true;

			boolean starting = !crystalling;
			if (starting) {
				if (mc.crosshairTarget instanceof BlockHitResult hit) {
					if (hit.getType() == HitResult.Type.MISS)
						return;

					if (!BlockUtils.isBlock(hit.getBlockPos(), Blocks.OBSIDIAN) && !BlockUtils.isBlock(hit.getBlockPos(), Blocks.BEDROCK)) {
						if (BlockUtils.isBlock(hit.getBlockPos(), Blocks.RESPAWN_ANCHOR) && BlockUtils.isAnchorCharged(hit.getBlockPos()))
							return;

						if (mc.interactionManager != null && mc.interactionManager.isBreakingBlock()) {
							return;
						}

						// A manual obsidian selection takes priority over the first
						// stack in the hotbar. Keep the setup bind's own key reserved.
						int slot = InputContext.queuedHotbarSlot();
						var inventory = mc.player.getInventory();
						if (slot >= 0 && slot != inventory.getSelectedSlot()
								&& inventory.getStack(slot).isOf(Items.OBSIDIAN)
								&& !isSetupKey(mc.options.hotbarKeys[slot])) {
							if (placeReady) pendingObsidian = new PendingObsidian(slot, hit.getBlockPos().toImmutable());
							return;
						}

						if (!mc.player.getMainHandStack().isOf(Items.OBSIDIAN)) {
							if (!switchReady || SilentRot.on() || !AntibanbyDaduncs.canSwapSlotNow() || AntibanbyDaduncs.isSlotPending()) {
								return;
							}

							int randomNum = MathUtils.randomInt(1, 100);
							if (randomNum <= switchChance.getValueInt()) {
								if (InventoryUtils.selectItemFromHotbar(Items.OBSIDIAN)) {
									drainConflictKeys();
									switchTimer.reset();
								}
							}
						}

						// The preselected and automatic paths reach this point
						// before the cooldown decrement. Use the same input phase
						// as a number-key selection, still on this tick.
						if (placeReady && mc.player.getMainHandStack().isOf(Items.OBSIDIAN))
							pendingObsidian = new PendingObsidian(inventory.getSelectedSlot(), hit.getBlockPos().toImmutable());
						return;
					} else {
						if (mc.interactionManager != null && mc.interactionManager.isBreakingBlock()) {
							return;
						}
						if (SilentRot.on()) {
							return;
						}
						// Keep the click for vanilla's Use phase after selection.
						if (freshUse) drainSetupKey();
						else drainConflictKeys();
						crystalling = true;
					}
				}
			}

			if (crystalling) {
				if (pendingAntiWeaknessRestore) {
					autoCrystal.onTick();
					if (mc.player.getMainHandStack().isOf(Items.END_CRYSTAL) || autoCrystal.hasPendingAntiWeaknessRestore()) {
						return;
					}
				}

				// The delegated module has no selection listener. Let the
				// player's final crystal slot win over a hotbar search.
				int slot = InputContext.queuedHotbarSlot();
				var inventory = mc.player.getInventory();
				if (slot >= 0 && slot != inventory.getSelectedSlot()
						&& inventory.getStack(slot).isOf(Items.END_CRYSTAL)
						&& !isSetupKey(mc.options.hotbarKeys[slot])) {
					pendingCrystalSlot = slot;
					return;
				}

				if (!mc.player.getMainHandStack().isOf(Items.END_CRYSTAL)) {
					clearDelegatedAutoCrystal();
					if (!switchReady || SilentRot.on() || !AntibanbyDaduncs.canSwapSlotNow() || AntibanbyDaduncs.isSlotPending()) {
						if (starting && freshUse) drainConflictKeys();
						return;
					}

					if (MathUtils.randomInt(1, 100) <= switchChance.getValueInt()
							&& InventoryUtils.selectItemFromHotbar(Items.END_CRYSTAL)) {
						if (freshUse) drainSetupKey();
						else drainConflictKeys();
						switchTimer.reset();
					} else if (starting && freshUse) {
						// A delayed or failed switch must not use the old item.
						drainConflictKeys();
					}
				}

				continueCrystal(autoCrystal);
			}
		} else {
			if (pendingAntiWeaknessRestore) {
				autoCrystal.onTick();
			}
			reset();
		}
	}

	private void continueCrystal(AutoCrystal autoCrystal) {
		if (!mc.player.getMainHandStack().isOf(Items.END_CRYSTAL)) {
			clearDelegatedAutoCrystal();
			return;
		}
		WorldUtils.refreshCrosshairTarget();
		delegatedAutoCrystal = autoCrystal != null && !autoCrystal.isEnabled();
		if (delegatedAutoCrystal) autoCrystal.onTick();
	}

	public void onHotbarSelected(int slot) {
		if (slot == pendingCrystalSlot) {
			pendingCrystalSlot = -1;
			continueCrystal(getAutoCrystal());
			return;
		}
		placePendingObsidian();
	}

	public void placePendingObsidian() {
		var pending = pendingObsidian;
		if (pending == null || mc.player == null || mc.player.getInventory().getSelectedSlot() != pending.slot()) return;
		pendingObsidian = null;
		if (mc.crosshairTarget instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
				&& pending.target().equals(hit.getBlockPos()))
			placeObsidian(hit);
	}

	private void placeObsidian(BlockHitResult hit) {
		if (!mc.player.getMainHandStack().isOf(Items.OBSIDIAN) || SilentRot.on()
				|| mc.interactionManager == null || mc.interactionManager.isBreakingBlock()
				|| !AntibanbyDaduncs.canInteractBlockNow(net.minecraft.util.Hand.MAIN_HAND, hit)
				|| AntibanbyDaduncs.isSlotPending()) return;
		if (MathUtils.randomInt(1, 100) > placeChance.getValueInt() || !WorldUtils.placeBlock(hit, true)) return;

		lastObsidianPlaceTime = java.lang.System.currentTimeMillis();
		lastObsidianPos = hit.getBlockPos();
		placeTimer.reset();
		crystalling = true;
		drainConflictKeys();
		switchTimer.reset();
	}

	@Override
	public void onItemUse(ItemUseEvent event) {
		if (mc.player == null)
			return;

		ItemStack mainHandStack = mc.player.getMainHandStack();

		if (mainHandStack.isOf(Items.OBSIDIAN)) {
			// The post-placement guard must not swallow a new click in air or on an entity.
			if (active || crystalling || (mc.crosshairTarget instanceof BlockHitResult hit
					&& hit.getType() == HitResult.Type.BLOCK
					&& java.lang.System.currentTimeMillis() - lastObsidianPlaceTime < 500)) {
				event.cancel();
			}
		} else if (mainHandStack.isOf(Items.END_CRYSTAL)) {
			if (active || crystalling) {
				var crystal = getAutoCrystal();
				if (crystal == null || !crystal.hasQueuedPlacement()) event.cancel();
			}
		}
	}

	public void reset() {
		pendingObsidian = null;
		pendingCrystalSlot = -1;
		clearDelegatedAutoCrystal();
		if (suppressedUseKey && mc.options != null && mc.options.useKey != null) {
			((dlindustries.uk.daduncs.imixin.IKeyBinding) mc.options.useKey).resetPressed();
			suppressedUseKey = false;
		}
		switchTimer.reset();
		placeTimer.reset();
		active = false;
		crystalling = false;
		activateKeyWasPressed = false;
		lastObsidianPos = null;
	}

	private AutoCrystal getAutoCrystal() {
		if (System.INSTANCE == null || System.INSTANCE.getModuleManager() == null) {
			return null;
		}
		return System.INSTANCE.getModuleManager().getModule(AutoCrystal.class);
	}

	private void clearDelegatedAutoCrystal() {
		if (!delegatedAutoCrystal) return;
		delegatedAutoCrystal = false;
		AutoCrystal autoCrystal = getAutoCrystal();
		if (autoCrystal != null && !autoCrystal.isEnabled()) {
			autoCrystal.clearExternalState();
		}
	}

	@Override
	public void onPlayerChanged() {
		reset();
		lastObsidianPlaceTime = 0;
	}

	@Override
	public void onAttack(AttackEvent event) {

		if (mc.player == null || event.manual) return;
		if ((active || crystalling)
				&& mc.player.getMainHandStack().isOf(Items.END_CRYSTAL)
				&& (!mc.isWindowFocused() || mc.getWindow() == null
						|| GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS)) {
			event.cancel();
		}
	}

	private boolean isSetupKey(net.minecraft.client.option.KeyBinding hotbarKey) {
		return hotbarKey != null && activateKey.getKey() != -1
				&& ((dlindustries.uk.daduncs.mixin.KeyBindingAccessor) hotbarKey).getBoundKey().getCode() == activateKey.getKey();
	}

	private void drainSetupKey() {
		if (mc.options == null) return;
		if (mc.options.hotbarKeys != null && activateKey.getKey() != -1) {
			for (net.minecraft.client.option.KeyBinding hotbarKey : mc.options.hotbarKeys) {
				if (isSetupKey(hotbarKey)) {
					while (hotbarKey.wasPressed()) {}
				}
			}
		}
	}

	private void drainConflictKeys() {
		drainSetupKey();
		if (mc.options != null && mc.options.useKey != null) {
			while (mc.options.useKey.wasPressed()) {}
			// Toggle Use ignores a forced key-up. Do not restore it from
			// the physical button when the setup key is released.
			if (mc.options.getUseToggled().getValue()) return;
			mc.options.useKey.setPressed(false);
			suppressedUseKey = true;
		}
	}

	private boolean suppressedUseKey;
}
