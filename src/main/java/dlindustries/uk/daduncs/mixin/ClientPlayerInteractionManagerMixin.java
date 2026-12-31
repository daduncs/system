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

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.managers.InputContext;
import dlindustries.uk.daduncs.module.modules.misc.AutoXP;
import net.minecraft.entity.Entity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.type.PiercingWeaponComponent;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientPlayerInteractionManager.class)
public class ClientPlayerInteractionManagerMixin {
	@WrapOperation(method = "tick", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/network/ClientPlayerInteractionManager;syncSelectedSlot()V"))
	private void syncSelectedSlotOnTick(ClientPlayerInteractionManager manager, Operation<Void> original) {
		InputContext.vanillaSlotSync(() -> original.call(manager));
	}

	@Unique
	private int sr$interactDepth;
	@Unique
	private boolean sr$use;

	@WrapMethod(method = "interactItem")
	private ActionResult wrapInteractItem(PlayerEntity player, Hand hand, Operation<ActionResult> original) {
		if (player == null) {
			return original.call(player, hand);
		}

		net.minecraft.item.Item usedItem = player.getStackInHand(hand).getItem();
		if (!AntibanbyDaduncs.canUseItemNow(hand)) {
			ActionResult blocked = ActionResult.PASS;
			AntibanbyDaduncs.onInteractionResult(hand, blocked, true);
			InputContext.recordItemResult(hand, usedItem.getRegistryEntry().registryKey(), blocked);
			return blocked;
		}

		boolean swapped = false;
		float prevY = 0.0f;
		float prevP = 0.0f;
		float prevLY = 0.0f;
		float prevLP = 0.0f;
		this.sr$interactDepth++;
		try {
			if (this.sr$interactDepth == 1 && !this.sr$use && dlindustries.uk.daduncs.utils.rotation.SilentRot.on()) {
				float wy = dlindustries.uk.daduncs.utils.rotation.SilentRot.yaw();
				float wp = MathHelper.clamp(dlindustries.uk.daduncs.utils.rotation.SilentRot.pitch(), -90.0f, 90.0f);

				prevY = player.getYaw();
				prevP = player.getPitch();
				prevLY = player.lastYaw;
				prevLP = player.lastPitch;
				this.sr$use = true;
				swapped = true;

				player.setYaw(wy);
				player.setPitch(wp);
				player.lastYaw = wy;
				player.lastPitch = wp;
			}

			ActionResult result = original.call(player, hand);
			AntibanbyDaduncs.onInteractionResult(hand, result, true, usedItem);
			InputContext.recordItemResult(hand, usedItem.getRegistryEntry().registryKey(), result);
			if (InputContext.isVanillaUse() && result.isAccepted()) {
				var fast = dlindustries.uk.daduncs.module.modules.misc.FastPlace.active();
				if (fast != null) fast.onItemUseAccepted();
			}
			if (usedItem == net.minecraft.item.Items.FIREWORK_ROCKET)
				dlindustries.uk.daduncs.module.modules.misc.FireworkMacro.onSharedUseResult(result);
			if (hand == Hand.MAIN_HAND && usedItem == net.minecraft.item.Items.EXPERIENCE_BOTTLE
					&& result.isAccepted() && !InputContext.isModuleUse()) {
				var xp = AutoXP.active();
				if (xp != null) xp.onBottleUsed();
			} else if (InputContext.isVanillaUse()) {
				// An accepted item in either hand also owns the next held
				// retry if the player selects bottles without releasing Use.
				AutoXP.onTargetUsed(hand, result);
			}
			return result;
		} finally {
			this.sr$interactDepth--;
			if (swapped) {
				player.setYaw(prevY);
				player.setPitch(prevP);
				player.lastYaw = prevLY;
				player.lastPitch = prevLP;
				this.sr$use = false;
			}
		}
	}

	@Inject(method = "attackBlock", at = @At("HEAD"), cancellable = true)
	private void beforeAttackBlock(net.minecraft.util.math.BlockPos pos, net.minecraft.util.math.Direction direction,
			CallbackInfoReturnable<Boolean> cir) {
		if (!AntibanbyDaduncs.canHandleBlockInput(pos)) cir.setReturnValue(false);
	}

	@Inject(method = "attackBlock", at = @At("RETURN"))
	private void afterAttackBlock(net.minecraft.util.math.BlockPos pos, net.minecraft.util.math.Direction direction,
			CallbackInfoReturnable<Boolean> cir) {
		if (Boolean.TRUE.equals(cir.getReturnValue())) {
			AntibanbyDaduncs.onAttackBlockAccepted();
		}
	}

	@Inject(method = "updateBlockBreakingProgress", at = @At("HEAD"), cancellable = true)
	private void beforeUpdateDigProgress(net.minecraft.util.math.BlockPos pos, net.minecraft.util.math.Direction direction,
			CallbackInfoReturnable<Boolean> cir) {
		if (!AntibanbyDaduncs.canHandleBlockInput(pos)) cir.setReturnValue(false);
	}

	@Inject(method = "updateBlockBreakingProgress", at = @At("RETURN"))
	private void afterUpdateDigProgress(net.minecraft.util.math.BlockPos pos, net.minecraft.util.math.Direction direction,
			CallbackInfoReturnable<Boolean> cir) {
		if (Boolean.TRUE.equals(cir.getReturnValue())) {
			AntibanbyDaduncs.onDigProgressAccepted();
		}
	}

	@Inject(method = "clickSlot", at = @At("HEAD"), cancellable = true)
	private void beforeSlotClick(int syncId, int slot, int button, SlotActionType type,
			PlayerEntity player, CallbackInfo ci) {
		if (!AntibanbyDaduncs.canClickSlotNow()) ci.cancel();
	}

	@Inject(method = "attackEntity", at = @At("HEAD"), cancellable = true)
	private void beforeEntityAttack(PlayerEntity player, Entity target, CallbackInfo ci) {
		var screen = net.minecraft.client.MinecraftClient.getInstance().currentScreen;
		if (screen != null && !AntibanbyDaduncs.queuedScreenAttack(screen)) {
			if (InputContext.isVanillaAttack()) AntibanbyDaduncs.onSuppressedAction();
			ci.cancel();
			return;
		}
		if (player != null && player.getMainHandStack().contains(net.minecraft.component.DataComponentTypes.PIERCING_WEAPON)
				&& !InputContext.isSpectatorSelection()) {
			if (InputContext.isVanillaAttack()) AntibanbyDaduncs.onSuppressedAction();
			ci.cancel();
			return;
		}
		if (!AntibanbyDaduncs.canAttackPacketNow()) {
			if (InputContext.isVanillaAttack()) AntibanbyDaduncs.onSuppressedAction();
			ci.cancel();
		}
	}

	@Inject(method = "attackWithPiercingWeapon", at = @At("HEAD"), cancellable = true)
	private void beforeSpearAttack(PiercingWeaponComponent piercing, CallbackInfo ci) {
		var screen = net.minecraft.client.MinecraftClient.getInstance().currentScreen;
		if (screen != null && !AntibanbyDaduncs.queuedScreenAttack(screen)) {
			if (InputContext.isVanillaAttack()) AntibanbyDaduncs.onSuppressedAction();
			ci.cancel();
			return;
		}
		if (!AntibanbyDaduncs.canAttackPacketNow()) {
			if (InputContext.isVanillaAttack()) AntibanbyDaduncs.onSuppressedAction();
			ci.cancel();
		}
	}

	@Inject(method = "interactBlock", at = @At("HEAD"), cancellable = true)
	private void beforeBlockInteraction(ClientPlayerEntity player, Hand hand, BlockHitResult hit,
			CallbackInfoReturnable<ActionResult> cir) {

		if (((ClientPlayerInteractionManager) (Object) this).isBreakingBlock()) {
			cir.setReturnValue(ActionResult.FAIL);
			return;
		}
		if (!AntibanbyDaduncs.canInteractBlockNow(hand, hit)) cir.setReturnValue(ActionResult.FAIL);
	}

	@Inject(method = "interactEntity", at = @At("HEAD"), cancellable = true)
	private void beforeEntityInteraction(PlayerEntity player, Entity target, Hand hand,
			CallbackInfoReturnable<ActionResult> cir) {
		if (!AntibanbyDaduncs.canInteractEntityNow(hand, target)) {
			cir.setReturnValue(hand == Hand.MAIN_HAND && AntibanbyDaduncs.canInteractEntityNow(Hand.OFF_HAND, target)
					? ActionResult.PASS
					: ActionResult.FAIL);
		}
	}

	@Inject(method = "interactEntityAtLocation", at = @At("HEAD"), cancellable = true)
	private void beforeEntityInteractionAt(PlayerEntity player, Entity target, EntityHitResult hit, Hand hand,
			CallbackInfoReturnable<ActionResult> cir) {
		if (!AntibanbyDaduncs.canInteractEntityNow(hand, target)) {
			cir.setReturnValue(hand == Hand.MAIN_HAND && AntibanbyDaduncs.canInteractEntityNow(Hand.OFF_HAND, target)
					? ActionResult.PASS
					: ActionResult.FAIL);
		}
	}

	@Inject(method = "interactBlock", at = @At("RETURN"))
	private void afterBlockInteraction(ClientPlayerEntity player, Hand hand, BlockHitResult hit, CallbackInfoReturnable<ActionResult> cir) {
		dlindustries.uk.daduncs.managers.InputContext.recordBlockResult(hand, cir.getReturnValue());
		if (hand == Hand.OFF_HAND && InputContext.isVanillaUse() && cir.getReturnValue().isAccepted()) {
			var fast = dlindustries.uk.daduncs.module.modules.misc.FastPlace.active();
			if (fast != null) fast.onOffhandBlockAccepted();
		}
		AntibanbyDaduncs.onInteractionResult(hand, cir.getReturnValue(), false);
		dlindustries.uk.daduncs.module.modules.misc.FireworkMacro.onSharedUseResult(cir.getReturnValue());
		AutoXP.onTargetUsed(hand, cir.getReturnValue());
		if (hand == Hand.MAIN_HAND && cir.getReturnValue().isAccepted()) {
			if (!InputContext.isVanillaUse()) return;
			var system = dlindustries.uk.daduncs.System.INSTANCE;
			if (system == null || system.getModuleManager() == null) return;
			var crystal = system.getModuleManager().getModule(dlindustries.uk.daduncs.module.modules.crystal.AutoCrystal.class);
			// DtapSetup may have reserved this click through a disabled AutoCrystal.
			if (crystal != null) crystal.onManualPlacement(hit);
		}
	}

	// This call is skipped when the block itself consumed Use (e.g. a note block).
	@Inject(method = "interactBlockInternal", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/item/ItemStack;useOnBlock(Lnet/minecraft/item/ItemUsageContext;)Lnet/minecraft/util/ActionResult;"))
	private void system$blockItemAttempt(ClientPlayerEntity player, Hand hand, BlockHitResult hit, CallbackInfoReturnable<ActionResult> cir) {
		var fast = dlindustries.uk.daduncs.module.modules.misc.FastPlace.active();
		if (fast != null) fast.onBlockItemAttempt(player.getStackInHand(hand).getItem(), hand == Hand.OFF_HAND);
	}

	@Inject(method = "interactEntity", at = @At("RETURN"))
	private void afterEntityInteraction(PlayerEntity player, Entity target, Hand hand, CallbackInfoReturnable<ActionResult> cir) {
		AntibanbyDaduncs.onInteractionResult(hand, cir.getReturnValue(), false);
		dlindustries.uk.daduncs.module.modules.misc.FireworkMacro.onSharedUseResult(cir.getReturnValue());
		AutoXP.onTargetUsed(hand, cir.getReturnValue());
	}

	@Inject(method = "interactEntityAtLocation", at = @At("RETURN"))
	private void afterEntityInteractionAt(PlayerEntity player, Entity target, EntityHitResult hit, Hand hand, CallbackInfoReturnable<ActionResult> cir) {
		AntibanbyDaduncs.onInteractionResult(hand, cir.getReturnValue(), false);
		dlindustries.uk.daduncs.module.modules.misc.FireworkMacro.onSharedUseResult(cir.getReturnValue());
		AutoXP.onTargetUsed(hand, cir.getReturnValue());
	}
}
