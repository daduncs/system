package dlindustries.uk.daduncs.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dlindustries.uk.daduncs.managers.InputContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ScreenHandler.class)
public abstract class InventoryDropMixin {
	// In 1.21.11 the local drop swings before Minecraft sends the slot click.
	// Scope the hand to each actual drop, including cursor stacks dropped outside.
	@WrapOperation(method = "internalOnSlotClick", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/entity/player/PlayerEntity;dropItem(Lnet/minecraft/item/ItemStack;Z)Lnet/minecraft/entity/ItemEntity;"))
	private ItemEntity applyInventoryDrop(PlayerEntity player, ItemStack stack, boolean retainOwnership,
			Operation<ItemEntity> original) {
		if (player != MinecraftClient.getInstance().player) {
			return original.call(player, stack, retainOwnership);
		}
		return InputContext.expectedSwing(Hand.MAIN_HAND, () -> original.call(player, stack, retainOwnership));
	}
}
