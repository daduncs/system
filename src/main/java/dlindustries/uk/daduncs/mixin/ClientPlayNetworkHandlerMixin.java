package dlindustries.uk.daduncs.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.managers.InputContext;
import dlindustries.uk.daduncs.module.modules.render.DrainHud;
import dlindustries.uk.daduncs.module.modules.render.DrainTracker;
import net.minecraft.network.packet.s2c.play.EntityAttributesS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityTrackerUpdateS2CPacket;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.entity.LivingEntity;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.network.packet.s2c.play.UpdateSelectedSlotS2CPacket;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayNetworkHandler.class)
public abstract class ClientPlayNetworkHandlerMixin {

    @Inject(method = "onEntityAttributes", at = @At("TAIL"))
    private void drain$attributes(EntityAttributesS2CPacket packet, CallbackInfo ci) {
        DrainTracker.attributes(packet);
    }

    @Inject(method = "onEntityTrackerUpdate", at = @At("TAIL"))
    private void drain$metadata(EntityTrackerUpdateS2CPacket packet, CallbackInfo ci) {
        DrainHud.metadata(packet.id());
    }

    @Inject(method = "onEntityDamage", at = @At("TAIL"))
    private void drain$damage(EntityDamageS2CPacket packet, CallbackInfo ci) {
        DrainHud.damage(packet.entityId(), packet.sourceCauseId(), packet.sourceDirectId());
    }

    @Inject(method = "onEntityStatus", at = @At("TAIL"))
    private void drain$status(EntityStatusS2CPacket packet, CallbackInfo ci) {
        int status = packet.getStatus();
        if (status != 9 && status != 3 && status != 35) return;
        var mc = MinecraftClient.getInstance();
        if (mc.world != null) DrainHud.status(packet.getEntity(mc.world), status);
    }

    @WrapOperation(method = "onEntityAnimation", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/LivingEntity;swingHand(Lnet/minecraft/util/Hand;)V"))
    private void applyServerSwing(LivingEntity entity, Hand hand, Operation<Void> original) {
        if (entity == MinecraftClient.getInstance().player)
            InputContext.serverSwing(hand, () -> original.call(entity, hand));
        else original.call(entity, hand);
    }

    @Inject(method = "onPlayerPositionLook", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/NetworkThreadUtils;forceMainThread(Lnet/minecraft/network/packet/Packet;Lnet/minecraft/network/listener/PacketListener;Lnet/minecraft/network/PacketApplyBatcher;)V",
            shift = At.Shift.AFTER))
    private void antiban$onPlayerPositionLook(PlayerPositionLookS2CPacket packet, CallbackInfo ci) {
        AntibanbyDaduncs.onServerPositionLook(packet);
    }

    @Inject(method = "onPlayerRespawn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/NetworkThreadUtils;forceMainThread(Lnet/minecraft/network/packet/Packet;Lnet/minecraft/network/listener/PacketListener;Lnet/minecraft/network/PacketApplyBatcher;)V",
            shift = At.Shift.AFTER))
    private void antiban$onPlayerRespawn(PlayerRespawnS2CPacket packet, CallbackInfo ci) {
        AntibanbyDaduncs.onServerRespawn();
    }

    @Inject(method = "onUpdateSelectedSlot", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/NetworkThreadUtils;forceMainThread(Lnet/minecraft/network/packet/Packet;Lnet/minecraft/network/listener/PacketListener;Lnet/minecraft/network/PacketApplyBatcher;)V",
            shift = At.Shift.AFTER))
    private void antiban$onUpdateSelectedSlot(UpdateSelectedSlotS2CPacket packet, CallbackInfo ci) {
        AntibanbyDaduncs.onServerSelectedSlot(packet.slot());
    }
}
