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

package dlindustries.uk.daduncs.module.modules.spear;

import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.event.events.AttackListener;
import dlindustries.uk.daduncs.event.events.PacketSendListener;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.managers.SlotManager;
import dlindustries.uk.daduncs.mixin.MinecraftClientAccessor;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.modules.crystal.HitManager;
import dlindustries.uk.daduncs.module.modules.mace.MaceSwap;
import dlindustries.uk.daduncs.module.modules.misc.ElytraSwap;
import dlindustries.uk.daduncs.module.setting.bind;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.mode;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.KeyUtils;
import dlindustries.uk.daduncs.utils.WorldUtils;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PiercingWeaponComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.ClientTickEndC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Hand;

public final class SpearLunge extends Module implements AttackListener, TickListener, PacketSendListener {

    public enum LungeMode {
        ATTACK("Attack"),
        KEYPRESS("Keypress");

        private final String name;

        LungeMode(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    public enum CooldownMode {
        VANILLA("Vanilla"),
        PAPER("Paper");

        private final String name;

        CooldownMode(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private final mode<LungeMode> mode = new mode<>(
            EncryptedString.of("Mode"),
            LungeMode.ATTACK,
            LungeMode.class
    ).setDescription(EncryptedString.of("Trigger lunge on attack or via activate key"));

    private final bind activateKey = new bind(
            EncryptedString.of("Activate Key"),
            -1,
            false
    ).setDescription(EncryptedString.of("Key to trigger spear lunge in Keypress mode"));

    private final mode<CooldownMode> cooldown = new mode<>(
            EncryptedString.of("Cooldown"),
            CooldownMode.VANILLA,
            CooldownMode.class
    ).setDescription(EncryptedString.of("Cooldown check logic (Vanilla or Paper)"));

    private final number cooldownThreshold = new number(
            EncryptedString.of("Cooldown %"),
            0, 100, 85, 1
    ).setDescription(EncryptedString.of("Minimum attack strength progress required before lunging"));

    private final bool weaponsOnly = new bool(
            EncryptedString.of("Weapons Only"),
            true
    ).setDescription(EncryptedString.of("Only lunge when holding a sword, axe, or mace in Attack mode"));

    private final bool switchBack = new bool(
            EncryptedString.of("Switch Back"),
            true
    ).setDescription(EncryptedString.of("Switches back to original hotbar slot after lunging"));

    private int originalSlot = -1;
    private int selectedSpearSlot = -1;
    private boolean shouldSwitchBack = false;
    private boolean keyWasDown = false;
    private static SpearLunge instance;
    private boolean actionSentThisTick = false;
    private int swapTick = -1;

    public SpearLunge() {
        super(
                EncryptedString.of("Spear Lunge"),
                EncryptedString.of("Uses the spear's lunge ability to move quickly"),
                -1,
                Category.SPEAR
        );
        addSettings(mode, activateKey, cooldown, cooldownThreshold, weaponsOnly, switchBack);
        instance = this;
    }

    public static SpearLunge getInstance() {
        return instance;
    }

    public boolean isLunging() {
        return shouldSwitchBack || SlotManager.isOwnerActive(this);
    }

    @Override
    public void onEnable() {
        eventManager.add(AttackListener.class, this, -1);
        eventManager.add(TickListener.class, this);
        eventManager.add(PacketSendListener.class, this);
        resetState();
        super.onEnable();
    }

    @Override
    public void onDisable() {
        eventManager.remove(AttackListener.class, this);
        eventManager.remove(TickListener.class, this);
        eventManager.remove(PacketSendListener.class, this);

        if (switchBack.getValue() && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()) {
            SlotManager.cancel(this, true);
        } else {
            SlotManager.cancel(this, false);
        }
        resetState();
        super.onDisable();
    }

    @Override
    public void onPlayerChanged() {
        SlotManager.cancel(this, false);
        resetState();
    }

    private void resetState() {
        originalSlot = -1;
        selectedSpearSlot = -1;
        shouldSwitchBack = false;
        keyWasDown = false;
        actionSentThisTick = false;
        swapTick = -1;
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (mc.player == null) return;
        Packet<?> packet = event.packet;

        if (packet instanceof ClientTickEndC2SPacket) {
            actionSentThisTick = false;
        } else if (isActionPacket(packet)) {
            actionSentThisTick = true;
        }
    }

    private boolean isActionPacket(Packet<?> packet) {
        return packet instanceof PlayerInteractEntityC2SPacket ||
                packet instanceof PlayerInteractBlockC2SPacket ||
                packet instanceof PlayerInteractItemC2SPacket ||
                packet instanceof PlayerActionC2SPacket;
    }

    private boolean isOtherCombatSwapActive() {
        HitManager hitManager = HitManager.getInstance();
        if (hitManager != null && hitManager.isEnabled() && hitManager.isSlamActive()) return true;
        MaceSwap maceSwap = MaceSwap.getInstance();
        if (maceSwap != null && maceSwap.isEnabled() && maceSwap.isSlamActive()) return true;
        if (System.INSTANCE != null && System.INSTANCE.getModuleManager() != null) {
            ElytraSwap elytraSwap = System.INSTANCE.getModuleManager().getModule(ElytraSwap.class);
            if (elytraSwap != null && elytraSwap.isEnabled() && elytraSwap.isSwapping()) return true;
        }
        return SlotManager.hasActiveSwaps() && !SlotManager.isOwnerActive(this);
    }

    @Override
    public void onAttack(AttackEvent event) {
        if (event.isCancelled()) return;
        if (!mode.isMode(LungeMode.ATTACK)) return;
        if (mc.player == null || mc.world == null || mc.interactionManager == null || mc.currentScreen != null) return;
        if (!mc.player.isAlive() || mc.getOverlay() != null || !mc.isWindowFocused()) return;
        if (((MinecraftClientAccessor) mc).getAttackCooldown() > 0 || mc.crosshairTarget == null
                || mc.interactionManager.isBreakingBlock() || SilentRot.on()) return;
        if (mc.player.isSpectator() || mc.player.isUsingItem() || mc.player.isRiding() || mc.interactionManager.isFlyingLocked()) return;
        if (isHoldingSpearWithLunge()) return;
        if (!isHoldingAllowed()) return;
        if (shouldSwitchBack) return;

        if (actionSentThisTick || !AntibanbyDaduncs.canSwapSlotNow() || !AntibanbyDaduncs.canAttackNow() || AntibanbyDaduncs.isSlotPending()) return;

        if (isOtherCombatSwapActive()) return;

        int spearSlot = getSpearSlotWithLunge();
        if (spearSlot == -1) return;
        if (!isCooledDown(spearSlot)) return;

        int prevSlot = mc.player.getInventory().getSelectedSlot();
        if (spearSlot == prevSlot) {
            if (sendStabPacket()) {
                event.cancel();
            }
            return;
        }

        if (!SlotManager.swapTo(this, spearSlot, false, 1, switchBack.getValue(), null)) {
            return;
        }

        if (sendStabPacket()) {
            event.cancel();
            originalSlot = prevSlot;
            selectedSpearSlot = spearSlot;
            shouldSwitchBack = true;
            swapTick = mc.player.age;
        } else {
            SlotManager.cancel(this, switchBack.getValue());
        }
    }

    @Override
    public void onTick() {
        if (mc.player == null || mc.world == null) {
            SlotManager.cancel(this, false);
            resetState();
            return;
        }

        if (mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused()
                || !mc.player.isAlive() || mc.player.isSpectator()) {
            keyWasDown = false;
            shouldSwitchBack = false;
            selectedSpearSlot = -1;
            originalSlot = -1;
            if (!mc.player.isAlive() || mc.player.isSpectator()) {
                SlotManager.cancel(this, false);
            }
            return;
        }

        if (shouldSwitchBack) {
            if (mc.player.getInventory().getSelectedSlot() != selectedSpearSlot
                    || (mc.player.age > swapTick && !SlotManager.isOwnerActive(this))) {
                shouldSwitchBack = false;
                selectedSpearSlot = -1;
                originalSlot = -1;
            }
        }

        if (mode.isMode(LungeMode.KEYPRESS)) {
            boolean keyDown = KeyUtils.isKeyPressed(activateKey.getKey());
            if (mc.interactionManager == null || mc.player.isUsingItem() || mc.player.isRiding()
                    || mc.interactionManager.isFlyingLocked()) {
                keyWasDown = keyDown;
                return;
            }
            if (keyDown && !keyWasDown) {
                boolean blocked = ((MinecraftClientAccessor) mc).getAttackCooldown() > 0
                        || mc.interactionManager.isBreakingBlock()
                        || SilentRot.on()
                        || isOtherCombatSwapActive();
                if (!blocked && isHoldingSpearWithLunge()) {
                    int heldSlot = mc.player.getInventory().getSelectedSlot();
                    if (!actionSentThisTick && AntibanbyDaduncs.canAttackNow() && !AntibanbyDaduncs.isSlotPending() && isCooledDown(heldSlot)) {
                        sendStabPacket();
                    }
                    keyWasDown = true;
                    return;
                }

                if (!blocked && !shouldSwitchBack && !actionSentThisTick && AntibanbyDaduncs.canSwapSlotNow()
                        && AntibanbyDaduncs.canAttackNow() && !AntibanbyDaduncs.isSlotPending()) {
                    int spearSlot = getSpearSlotWithLunge();
                    if (spearSlot != -1 && isCooledDown(spearSlot)) {
                        int prevSlot = mc.player.getInventory().getSelectedSlot();
                        if (spearSlot == prevSlot) {
                            sendStabPacket();
                        } else if (SlotManager.swapTo(this, spearSlot, false, 1, switchBack.getValue(), null)) {
                            if (sendStabPacket()) {
                                originalSlot = prevSlot;
                                selectedSpearSlot = spearSlot;
                                shouldSwitchBack = true;
                                swapTick = mc.player.age;
                            } else {
                                SlotManager.cancel(this, switchBack.getValue());
                            }
                        }
                    }
                }
            }
            keyWasDown = keyDown;
        }
    }

    private boolean sendStabPacket() {
        if (mc.player == null || mc.world == null || mc.interactionManager == null || mc.getNetworkHandler() == null) return false;
        if (mc.currentScreen != null || !mc.player.isAlive() || mc.player.isSpectator()
                || mc.getOverlay() != null || !mc.isWindowFocused()
                || mc.player.isRiding() || mc.interactionManager.isFlyingLocked()
                || mc.interactionManager.isBreakingBlock()
                || ((MinecraftClientAccessor) mc).getAttackCooldown() > 0
                || SilentRot.on() || isOtherCombatSwapActive()) return false;
        ItemStack mainHand = mc.player.getMainHandStack();
        if (!mainHand.isItemEnabled(mc.world.getEnabledFeatures())) return false;
        if (mc.player.isBelowMinimumAttackCharge(mainHand, 0)) return false;
        PiercingWeaponComponent piercing = mainHand.get(DataComponentTypes.PIERCING_WEAPON);
        if (piercing == null || !AntibanbyDaduncs.canAttackNow() || AntibanbyDaduncs.isSlotPending()) return false;

        mc.interactionManager.attackWithPiercingWeapon(piercing);
        if (AntibanbyDaduncs.isAttackSent()) {
            mc.player.swingHand(Hand.MAIN_HAND);
            actionSentThisTick = true;
            return true;
        }
        return false;
    }

    private boolean isCooledDown(int spearSlot) {
        if (mc.player == null || mc.world == null) return false;
        if (spearSlot < 0 || spearSlot >= 9) return false;
        ItemStack spearStack = mc.player.getInventory().getStack(spearSlot);
        if (!spearStack.isItemEnabled(mc.world.getEnabledFeatures())) {
            return false;
        }
        if (mc.player.getItemCooldownManager().isCoolingDown(spearStack)) {
            return false;
        }

        ItemStack heldStack = mc.player.getMainHandStack();
        boolean sameSlot = spearSlot == mc.player.getInventory().getSelectedSlot();
        EntityAttributeInstance attackSpeedAttr = sameSlot ? null : mc.player.getAttributeInstance(EntityAttributes.ATTACK_SPEED);
        EntityAttributeInstance backupAttr = null;
        if (attackSpeedAttr != null) {
            backupAttr = new EntityAttributeInstance(EntityAttributes.ATTACK_SPEED, i -> {});
            backupAttr.setFrom(attackSpeedAttr);
            heldStack.applyAttributeModifiers(EquipmentSlot.MAINHAND, (attr, mod) -> {
                if (attr.equals(EntityAttributes.ATTACK_SPEED)) {
                    attackSpeedAttr.removeModifier(mod);
                }
            });
            spearStack.applyAttributeModifiers(EquipmentSlot.MAINHAND, (attr, mod) -> {
                if (attr.equals(EntityAttributes.ATTACK_SPEED)) {
                    attackSpeedAttr.removeModifier(mod.id());
                    attackSpeedAttr.addTemporaryModifier(mod);
                }
            });
        }
        try {

            if (mc.player.isBelowMinimumAttackCharge(spearStack, 0)) {
                return false;
            }
            if (cooldown.isMode(CooldownMode.VANILLA)) {
                float required = cooldownThreshold.getValueFloat() / 100.0F;
                return mc.player.getAttackCooldownProgress(0.0F) >= required;
            } else if (cooldown.isMode(CooldownMode.PAPER)) {
                return mc.player.getAttackCooldownProgress(0.0F) >= 1.0F;
            }
            return true;
        } finally {
            if (attackSpeedAttr != null && backupAttr != null) {
                attackSpeedAttr.setFrom(backupAttr);
            }
        }
    }

    private boolean isHoldingAllowed() {
        if (mc.player == null) return false;
        if (!weaponsOnly.getValue()) return true;

        ItemStack mainHand = mc.player.getMainHandStack();
        if (mainHand.isEmpty()) return false;

        return WorldUtils.isWeapon(mainHand) ||
                WorldUtils.isSword(mainHand) ||
                WorldUtils.isAxe(mainHand) ||
                mainHand.isOf(Items.MACE);
    }

    private int getSpearSlotWithLunge() {
        if (mc.player == null) return -1;
        int fallbackSpearSlot = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (isSpear(stack)) {
                if (hasLungeEnchantment(stack)) {
                    return i;
                }
                if (fallbackSpearSlot == -1) {
                    fallbackSpearSlot = i;
                }
            }
        }
        return fallbackSpearSlot;
    }

    private boolean isHoldingSpearWithLunge() {
        if (mc.player == null) return false;
        ItemStack mainHand = mc.player.getMainHandStack();
        return isSpear(mainHand) && hasLungeEnchantment(mainHand);
    }

    private boolean hasLungeEnchantment(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        for (RegistryEntry<Enchantment> enchant : stack.getEnchantments().getEnchantments()) {
            if (enchant.matchesKey(Enchantments.LUNGE)) return true;
        }
        return false;
    }

    private boolean isSpear(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return stack.contains(DataComponentTypes.PIERCING_WEAPON);
    }

    public ItemStack spearcd() {
        if (!isEnabled() || !cooldown.isMode(CooldownMode.PAPER) || mc.player == null) {
            return ItemStack.EMPTY;
        }

        int spearSlot = getSpearSlotWithLunge();
        return spearSlot == -1 ? ItemStack.EMPTY : mc.player.getInventory().getStack(spearSlot);
    }
}
