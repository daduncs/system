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

package dlindustries.uk.daduncs.mixin;

import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.event.EventManager;
import dlindustries.uk.daduncs.event.events.*;
import dlindustries.uk.daduncs.module.modules.misc.AutoXP;
import dlindustries.uk.daduncs.module.modules.misc.FastPlace;
import dlindustries.uk.daduncs.module.modules.crystal.AnchorMacro;
import dlindustries.uk.daduncs.module.modules.crystal.AutoCrystal;
import dlindustries.uk.daduncs.module.modules.crystal.DtapSetup;
import dlindustries.uk.daduncs.module.modules.crystal.UtilitySwapper;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.Window;
import net.minecraft.client.world.ClientWorld;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import dlindustries.uk.daduncs.managers.InputContext;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.managers.LowPriorityCoordinator;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftClient.class)
public class MinecraftClientMixin {
	@Shadow
	@Nullable
	public ClientWorld world;

	@Shadow
	@Final
	private Window window;

	@Unique
	private net.minecraft.client.network.ClientPlayerEntity system$previousPlayer;

	@Unique
	private UtilitySwapper system$utilitySwapper() {
		return System.INSTANCE == null || System.INSTANCE.getModuleManager() == null ? null
				: System.INSTANCE.getModuleManager().getModule(UtilitySwapper.class);
	}

	@WrapOperation(method = "handleInputEvents", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/option/KeyBinding;isPressed()Z"))
	private boolean readHeldInput(KeyBinding key, Operation<Boolean> original) {
		MinecraftClient client = (MinecraftClient) (Object) this;
		if (system$deferredInventory && (key == client.options.attackKey || key == client.options.useKey)) return false;
		if (LowPriorityCoordinator.isBlockingManualInput()) {
			if (key == client.options.useKey && (client.player == null || !client.player.isUsingItem())) {
				return false;
			}
			if (key == client.options.attackKey && (client.interactionManager == null || !client.interactionManager.isBreakingBlock())) {
				return false;
			}
		}
		if (original.call(key)) return true;
		if (key != client.options.useKey) return false;
		var swapper = system$utilitySwapper();
		return swapper != null && swapper.holdsShieldUse();
	}

	// Only a fresh click can interrupt a pending swap. The second call
	// site is the held retry, which may still have the same aim.
	@WrapOperation(method = "handleInputEvents", at = @At(value = "INVOKE", ordinal = 0,
			target = "Lnet/minecraft/client/MinecraftClient;doItemUse()V"))
	private void useQueuedItem(MinecraftClient client, Operation<Void> original) {
		var system = dlindustries.uk.daduncs.System.INSTANCE;
		if (system != null && system.getModuleManager() != null) {
			var swap = system.getModuleManager().getModule(dlindustries.uk.daduncs.module.modules.misc.ElytraSwap.class);
			if (swap != null && swap.isEnabled()) swap.onQueuedUse();
		}
		InputContext.vanillaUse(() -> original.call(client));
	}

	@WrapOperation(method = "handleInputEvents", at = @At(value = "INVOKE", ordinal = 1,
			target = "Lnet/minecraft/client/MinecraftClient;doItemUse()V"))
	private void useEquippedItem(MinecraftClient client, Operation<Void> original) {
		InputContext.vanillaUse(() -> original.call(client));
	}

	@Inject(method = "onWindowFocusChanged", at = @At("HEAD"))
	private void updateInputFocus(boolean focused, CallbackInfo ci) {
		if (!focused) {
			dlindustries.uk.daduncs.utils.KeyUtils.clearScanCodes();
		}
	}

	@Inject(method = "tick", at = @At("HEAD"))
	private void onTick(CallbackInfo ci) {
		dlindustries.uk.daduncs.module.modules.misc.AutoReconnect.onClientTick();
		MinecraftClient client = (MinecraftClient) (Object) this;
		var player = world == null ? null : client.player;
		if (player != system$previousPlayer) {
			system$previousPlayer = player;
			AntibanbyDaduncs.clearPreTickSlot();
			dlindustries.uk.daduncs.managers.SlotManager.clear();
			LowPriorityCoordinator.resetAll();
			dlindustries.uk.daduncs.utils.rotation.SilentAim.onPlayerChanged();
			dlindustries.uk.daduncs.utils.rotation.SilentRot.stop();
			if (System.INSTANCE != null && System.INSTANCE.getModuleManager() != null) {
				System.INSTANCE.getModuleManager().onPlayerChanged();
			}
		}

		if (world != null) {
			AntibanbyDaduncs.capturePreTickSlot(player);

			boolean gameplay = System.INSTANCE != null && System.INSTANCE.getModuleManager() != null
					&& System.INSTANCE.getModuleManager().hasGameplayModulesEnabled();
			dlindustries.uk.daduncs.managers.AntibanbyDaduncs.onTickStart(gameplay);
			if (gameplay && !LowPriorityCoordinator.isBlockingManualInput() && client.currentScreen == null && client.getOverlay() == null && client.isWindowFocused() && client.player != null && !client.player.isSpectator()) {
				AntibanbyDaduncs.reserveInventoryKeys(
						((KeyBindingAccessor) client.options.swapHandsKey).getTimesPressed() > 0,
						((KeyBindingAccessor) client.options.dropKey).getTimesPressed() > 0);
			}

			TickListener.TickEvent event = new TickListener.TickEvent();

			EventManager.fire(event);
		} else {
			AntibanbyDaduncs.clearPreTickSlot();
			dlindustries.uk.daduncs.managers.AntibanbyDaduncs.reset();
			LowPriorityCoordinator.resetAll();
		}
	}

	@Inject(method = "tick", at = @At("RETURN"))
	private void onTickReturn(CallbackInfo ci) {
		AntibanbyDaduncs.clearPreTickSlot();
		if (world == null)
			return;

		if (AntibanbyDaduncs.isTickEnded() && MinecraftClient.getInstance().currentScreen instanceof net.minecraft.client.gui.screen.ingame.InventoryScreen
				&& System.INSTANCE != null && System.INSTANCE.getModuleManager() != null) {
			var autoInv = System.INSTANCE.getModuleManager().getModule(dlindustries.uk.daduncs.module.modules.crystal.AutoInventoryTotem.class);
			if (autoInv != null && autoInv.isEnabled()) autoInv.afterInventoryTick();
		}
		dlindustries.uk.daduncs.managers.AntibanbyDaduncs.onTickEnd();
	}

	@com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "handleInputEvents",
			at = @At(value = "FIELD", target = "Lnet/minecraft/client/MinecraftClient;itemUseCooldown:I"))
	private int system$heldPlacementDelay(int remaining) {
		var fast = FastPlace.active();
		return fast == null ? remaining : fast.heldDelay(remaining);
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "handleInputEvents",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MinecraftClient;setScreen(Lnet/minecraft/client/gui/screen/Screen;)V"))
	private void beforeInputScreen(MinecraftClient client, net.minecraft.client.gui.screen.Screen screen,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		if (LowPriorityCoordinator.isBlockingManualInput()) {
			return;
		}
		if (screen instanceof net.minecraft.client.gui.screen.ingame.InventoryScreen && System.INSTANCE != null
				&& System.INSTANCE.getModuleManager() != null) {
			var dhand = System.INSTANCE.getModuleManager().getModule(dlindustries.uk.daduncs.module.modules.crystal.DHand.class);
			var autoInv = System.INSTANCE.getModuleManager().getModule(dlindustries.uk.daduncs.module.modules.crystal.AutoInventoryTotem.class);
			var hover = System.INSTANCE.getModuleManager().getModule(dlindustries.uk.daduncs.module.modules.crystal.HoverTotem.class);
			if ((dhand != null && dhand.deferInventoryScreen(screen))
					|| (autoInv != null && autoInv.deferInventoryScreen(screen))
					|| (hover != null && hover.deferInventoryScreen(screen))) {
				// Opening Inventory clears ordinary presses but preserves queued Attack and Use.
				var options = client.options;
				((KeyBindingAccessor) options.swapHandsKey).setTimesPressed(0);
				((KeyBindingAccessor) options.dropKey).setTimesPressed(0);
				((KeyBindingAccessor) options.pickItemKey).setTimesPressed(0);
				AntibanbyDaduncs.reserveInventoryKeys(false, false);
				AntibanbyDaduncs.onDeferredInventoryInput();
				system$deferredInventory = true;
				return;
			}
		}
		original.call(client, screen);
	}

	@Inject(method = "onResolutionChanged", at = @At("HEAD"))
	private void onResolutionChanged(CallbackInfo ci) {
		EventManager.fire(new ResolutionListener.ResolutionEvent(this.window));
	}

	@Unique
	private boolean system$startedInGame;
	@Unique
	private boolean system$deferredInventory;

	@Inject(method = "handleInputEvents", at = @At("HEAD"))
	private void syncBeforeHotbarInput(CallbackInfo ci) {
		system$deferredInventory = false;
		system$startedInGame = ((MinecraftClient) (Object) this).currentScreen == null;
		AntibanbyDaduncs.syncInventoryKeySlot();
		if (System.INSTANCE != null && System.INSTANCE.getModuleManager() != null) {
			var setup = System.INSTANCE.getModuleManager().getModule(DtapSetup.class);
			if (setup != null && setup.isEnabled()) setup.placePendingObsidian();
		}
		// Run XP after Minecraft decrements its use cooldown. Number keys
		// and attacks can still defer this decision to their own callbacks.
		var xp = AutoXP.active();
		if (xp != null) xp.tryThrow(0);
	}

	// Chat and inventory open through different paths. Capture their result
	// at the common boundary immediately before vanilla consumes mouse clicks.
	@Inject(method = "handleInputEvents", at = @At(value = "INVOKE", ordinal = 0,
			target = "Lnet/minecraft/client/network/ClientPlayerEntity;isUsingItem()Z"))
	private void beforeQueuedClicks(CallbackInfo ci) {
		var screen = ((MinecraftClient) (Object) this).currentScreen;
		if (system$startedInGame && screen != null) AntibanbyDaduncs.onInputScreen(screen);
	}

	@WrapOperation(method = "handleInputEvents", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/entity/player/PlayerInventory;setSelectedSlot(I)V"))
	private void selectNumberKeySlot(PlayerInventory inventory, int slot, Operation<Void> original) {
		if (LowPriorityCoordinator.isBlockingManualInput()) {
			return;
		}
		original.call(inventory, slot);
		AntibanbyDaduncs.onNumberKeySelection(inventory.getSelectedSlot());
		if (System.INSTANCE != null && System.INSTANCE.getModuleManager() != null) {
			var setup = System.INSTANCE.getModuleManager().getModule(DtapSetup.class);
			if (setup != null && setup.isEnabled()) setup.onHotbarSelected(inventory.getSelectedSlot());
			var crystal = System.INSTANCE.getModuleManager().getModule(AutoCrystal.class);
			if (crystal != null && crystal.isEnabled()) crystal.onHotbarSelected(inventory.getSelectedSlot());
			var anchor = System.INSTANCE.getModuleManager().getModule(AnchorMacro.class);
			if (anchor != null && anchor.isEnabled()) anchor.onHotbarSelected(inventory.getSelectedSlot());
		}
		var xp = AutoXP.active();
		if (xp != null) xp.tryThrow(slot + 1);
	}

	@WrapOperation(method = "handleInputEvents", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/MinecraftClient;handleBlockBreaking(Z)V"))
	private void handleHeldMining(MinecraftClient client, boolean breaking, Operation<Void> original) {
		InputContext.vanillaMining(() -> original.call(client, breaking));
	}

	@WrapOperation(method = "handleInputEvents", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/network/ClientPlayerInteractionManager;stopUsingItem(Lnet/minecraft/entity/player/PlayerEntity;)V"))
	private void releaseHeldUse(net.minecraft.client.network.ClientPlayerInteractionManager manager,
			net.minecraft.entity.player.PlayerEntity player, Operation<Void> original) {
		InputContext.vanillaRelease(() -> original.call(manager, player));
	}

	@Inject(method = "doItemUse", at = @At(value = "FIELD",
			target = "Lnet/minecraft/client/MinecraftClient;itemUseCooldown:I",
			opcode = org.objectweb.asm.Opcodes.PUTFIELD, shift = At.Shift.AFTER))
	private void onUseCooldownStarted(CallbackInfo ci) {
		if (!InputContext.isVanillaUse()) return;
		var xp = AutoXP.active();
		if (xp != null) xp.onUseCooldownStarted();
	}

	@Inject(method = "doItemUse", at = @At("HEAD"), cancellable = true)
	private void onItemUse(CallbackInfo ci) {
		if (!dlindustries.uk.daduncs.managers.AntibanbyDaduncs.canStartItemUseNow()) {
			ci.cancel();
			return;
		}
		if ((dlindustries.uk.daduncs.utils.rotation.SilentRot.on() || LowPriorityCoordinator.isBlockingManualInput())
				&& !InputContext.isModuleUse()) {
			ci.cancel();
			return;
		}

		MinecraftClient client = (MinecraftClient) (Object) this;
		if (client.crosshairTarget instanceof net.minecraft.util.hit.EntityHitResult entityHit
				&& !dlindustries.uk.daduncs.managers.AntibanbyDaduncs.canInteractEntityNow(net.minecraft.util.Hand.MAIN_HAND, entityHit.getEntity())) {
			ci.cancel();
			return;
		}

		if (client.crosshairTarget instanceof net.minecraft.util.hit.BlockHitResult block
				&& block.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK
				&& !AntibanbyDaduncs.canInteractBlockNow(net.minecraft.util.Hand.MAIN_HAND, block)) {
			ci.cancel();
			return;
		}

		ItemUseListener.ItemUseEvent event = new ItemUseListener.ItemUseEvent();

		EventManager.fire(event);
		if (event.isCancelled()) ci.cancel();
		else {
			var fast = FastPlace.active();
			if (fast != null) fast.beginUse();
		}
	}

	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "handleInputEvents",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/option/KeyBinding;wasPressed()Z"))
	private boolean preserveQueuedInventoryKey(net.minecraft.client.option.KeyBinding key,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> original) {
		MinecraftClient client = (MinecraftClient) (Object) this;
		if (LowPriorityCoordinator.isBlockingManualInput()) {
			boolean drain = key == client.options.swapHandsKey || key == client.options.dropKey
					|| key == client.options.inventoryKey || key == client.options.attackKey
					|| key == client.options.useKey || key == client.options.pickItemKey
					|| key == client.options.chatKey || key == client.options.commandKey
					|| key == client.options.quickActionsKey
					|| key == client.options.advancementsKey
					|| key == client.options.socialInteractionsKey;
			if (!drain) {
				for (KeyBinding hotbarKey : client.options.hotbarKeys) {
					if (key == hotbarKey) {
						drain = true;
						break;
					}
				}
			}
			if (drain) {
				while (original.call(key)) {
				}
				return false;
			}
		}
		if (client.player != null && !client.player.isSpectator()) {
			if (key == client.options.swapHandsKey && !AntibanbyDaduncs.canSwapHandsNow()) return false;
			if (key == client.options.dropKey && !AntibanbyDaduncs.canDropNow()) return false;
		}
		return original.call(key);
	}

	@Redirect(method = "handleInputEvents", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MinecraftClient;doAttack()Z"))
	private boolean handleQueuedAttack(MinecraftClient client) {
		boolean result = InputContext.vanillaAttack(() -> ((MinecraftClientAccessor) client).invokeDoAttack());
		if (client.player != null && client.player.getMainHandStack().getItem() == net.minecraft.item.Items.EXPERIENCE_BOTTLE) {
			var xp = AutoXP.active();
			if (xp != null) xp.tryThrow(client.options.hotbarKeys.length);
		}
		return result;
	}

	@Inject(method = "doAttack", at = @At("HEAD"), cancellable = true)
	private void onAttack(CallbackInfoReturnable<Boolean> cir) {
		MinecraftClient client = (MinecraftClient) (Object) this;
		var screen = client.currentScreen;
		if (screen != null && !AntibanbyDaduncs.queuedScreenAttack(screen)) {
			cir.setReturnValue(false);
			return;
		}
		boolean holdingSpear = client.player != null
				&& client.player.getMainHandStack().contains(net.minecraft.component.DataComponentTypes.PIERCING_WEAPON);
		net.minecraft.util.hit.HitResult.Type targetType = client.crosshairTarget != null
				? client.crosshairTarget.getType()
				: net.minecraft.util.hit.HitResult.Type.MISS;

		boolean allowed;
		if (holdingSpear || targetType == net.minecraft.util.hit.HitResult.Type.ENTITY) {
			allowed = dlindustries.uk.daduncs.managers.AntibanbyDaduncs.canAttackPacketNow();
		} else if (targetType == net.minecraft.util.hit.HitResult.Type.BLOCK) {
			allowed = AntibanbyDaduncs.canHandleBlockInput(((BlockHitResult) client.crosshairTarget).getBlockPos());
		} else {
			allowed = dlindustries.uk.daduncs.managers.AntibanbyDaduncs.canSwingAirNow();
		}

		if (!allowed) {
			cir.setReturnValue(false);
			return;
		}

		if (LowPriorityCoordinator.isBlockingManualInput()) {
			cir.setReturnValue(false);
			return;
		}

		if (dlindustries.uk.daduncs.utils.rotation.SilentRot.on()) {
			if (System.INSTANCE != null && System.INSTANCE.getModuleManager() != null) {
				var silentHitbox = System.INSTANCE.getModuleManager()
						.getModule(dlindustries.uk.daduncs.module.modules.sword.SilentHitbox.class);
				if (silentHitbox != null && silentHitbox.isEnabled()
						&& dlindustries.uk.daduncs.utils.rotation.SilentRot.isOwnedBy(silentHitbox)) {
					silentHitbox.onAttack(new AttackListener.AttackEvent());
				}
			}
			cir.setReturnValue(false);
			return;
		}

		AttackListener.AttackEvent event = new AttackListener.AttackEvent();

		if (screen == null) EventManager.fire(event);
		if (event.isCancelled() || dlindustries.uk.daduncs.utils.rotation.SilentRot.on() || client.currentScreen != screen) {
			cir.setReturnValue(false);
			return;
		}

		boolean holdingSpearAfter = client.player != null
				&& client.player.getMainHandStack().contains(net.minecraft.component.DataComponentTypes.PIERCING_WEAPON);
		net.minecraft.util.hit.HitResult.Type targetTypeAfter = client.crosshairTarget != null
				? client.crosshairTarget.getType()
				: net.minecraft.util.hit.HitResult.Type.MISS;
		if (holdingSpearAfter && !InputContext.isVanillaAttack() && client.interactionManager != null && client.interactionManager.isFlyingLocked()
				&& targetTypeAfter == net.minecraft.util.hit.HitResult.Type.ENTITY) {
			cir.setReturnValue(false);
			return;
		}
		boolean allowedAfter;
		if (holdingSpearAfter || targetTypeAfter == net.minecraft.util.hit.HitResult.Type.ENTITY) {
			allowedAfter = dlindustries.uk.daduncs.managers.AntibanbyDaduncs.canAttackPacketNow();
		} else if (targetTypeAfter == net.minecraft.util.hit.HitResult.Type.BLOCK) {
			allowedAfter = AntibanbyDaduncs.canHandleBlockInput(((BlockHitResult) client.crosshairTarget).getBlockPos());
		} else {
			allowedAfter = dlindustries.uk.daduncs.managers.AntibanbyDaduncs.canSwingAirNow();
		}
		if (!allowedAfter) {
			cir.setReturnValue(false);
		}
	}

	@Unique
	private static boolean system$canCancelBlockBreaking(MinecraftClient client) {
		return client.player != null
				&& client.interactionManager != null
				&& client.interactionManager.isBreakingBlock()
				&& ((MinecraftClientAccessor) client).getAttackCooldown() <= 0
				&& !client.player.isUsingItem()
				&& !client.player.getMainHandStack().contains(net.minecraft.component.DataComponentTypes.PIERCING_WEAPON)
				&& !AntibanbyDaduncs.isDiggingSent();
	}

	@Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
	private void onBlockBreaking(boolean breaking, CallbackInfo ci) {
		if (!breaking) {
			return;
		}
		MinecraftClient client = (MinecraftClient) (Object) this;
		if (dlindustries.uk.daduncs.utils.rotation.SilentRot.on() || LowPriorityCoordinator.isBlockingManualInput()) {
			if (system$canCancelBlockBreaking(client)) {
				client.interactionManager.cancelBlockBreaking();
			}
			ci.cancel();
			return;
		}
		var target = client.crosshairTarget;
		if (!AntibanbyDaduncs.canHandleBlockInput(target instanceof BlockHitResult block ? block.getBlockPos() : null)) {
			// With no block under the cursor, vanilla only stops the previous
			// break. Cancelling here can leave mining active after an entity hit.
			if (target != null && target.getType() == net.minecraft.util.hit.HitResult.Type.BLOCK)
				ci.cancel();
			return;
		}

		BlockBreakingListener.BlockBreakingEvent event = new BlockBreakingListener.BlockBreakingEvent();

		EventManager.fire(event);
		if (event.isCancelled()) {
			if (system$canCancelBlockBreaking(client)) {
				client.interactionManager.cancelBlockBreaking();
			}
			ci.cancel();
		}
	}

	@Inject(method = "stop", at = @At("HEAD"))
	private void onClose(CallbackInfo ci) {
		if (System.INSTANCE != null && System.INSTANCE.getProfileManager() != null) {
			System.INSTANCE.getProfileManager().saveProfile();
		}
	}
}
