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

package dlindustries.uk.daduncs.module.modules.misc;

import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.managers.InputContext;
import dlindustries.uk.daduncs.mixin.KeyBindingAccessor;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.modules.client.ClickGUI;
import dlindustries.uk.daduncs.module.setting.bind;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.InventoryUtils;
import dlindustries.uk.daduncs.utils.KeyUtils;
import dlindustries.uk.daduncs.utils.TimerUtils;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;

import net.minecraft.item.Items;
import net.minecraft.util.Hand;

public final class FireworkMacro extends Module implements TickListener {

    private final bind activateKey = new bind(EncryptedString.of("Activate Key"), 32, false);
    private final number switchDelay = new number(EncryptedString.of("Switch Delay"), 0, 20, 1, 1);
    private final number fireworkSlot = new number(EncryptedString.of("Firework Slot"), 1, 9, 3, 1)
            .setDescription(EncryptedString.of("Slot 1-9 for fireworks"));
    private final bool switchBack = new bool(
            EncryptedString.of("Switch Back"),
            true
    ).setDescription(EncryptedString.of("Switch back to original hotbar slot after using firework"));

    private enum SequenceState {
        IDLE,
        SWITCHING,
        USING,
        SWITCHING_BACK
    }

    private SequenceState state = SequenceState.IDLE;
    private final TimerUtils delayTimer = new TimerUtils();
    private long currentStepDelayMs = 0;
    private boolean wasKeyPressed;
    private boolean pendingSharedUse;
    private int originalSlot = -1;

    public FireworkMacro() {
        super(
                EncryptedString.of("Firework Macro"),
                EncryptedString.of("Press a key while flying to use fireworks with randomized timing"),
                -1,
                Category.MISC
        );
        addSettings(activateKey, switchDelay, fireworkSlot, switchBack);
    }

    @Override
    public void onEnable() {
        eventManager.add(TickListener.class, this);
        wasKeyPressed = false;
        reset();
        super.onEnable();
    }

    @Override
    public void onDisable() {
        eventManager.remove(TickListener.class, this);
        wasKeyPressed = false;
        reset();
        super.onDisable();
    }

    public boolean isBusy() {
        return state != SequenceState.IDLE;
    }

    @Override
    public void onPlayerChanged() {
        wasKeyPressed = false;
        reset();
    }

    private long randomDelay() {
        long baseMs = switchDelay.getValueLong() * 50L;
        if (ClickGUI.randomisedTiming.getValue()) {
            long variance = ClickGUI.variance.getValueLong();
            long offset = (long) (Math.random() * variance);
            baseMs += offset;
        } else {
            long randomOffset = (long) (Math.random() * 50);
            baseMs += randomOffset;
        }
        return baseMs;
    }

    @Override
    public void onTick() {
        pendingSharedUse = false;
        if (mc.currentScreen != null || mc.player == null || !mc.player.isAlive() || mc.player.isSpectator()
                || mc.getOverlay() != null || !mc.isWindowFocused()) {
            // Closing a screen while holding the bind is not a new press.
            wasKeyPressed = mc.currentScreen != null && KeyUtils.isKeyPressed(activateKey.getKey());
            reset();
            return;
        }

        if (SilentRot.on()) {
            return;
        }

        handleKeyDetection();
        if (state == SequenceState.IDLE) return;

        // A wheel change is already visible here. A number key selecting
        // another slot arrives later in the tick and should also cancel.
        int expected = state == SequenceState.SWITCHING ? originalSlot : fireworkSlot.getValueInt() - 1;
        int queued = InputContext.queuedHotbarSlot();
        // A number also bound to activation isn't a separate slot choice.
        if (queued >= 0 && ((KeyBindingAccessor) mc.options.hotbarKeys[queued]).getBoundKey().getCode() == activateKey.getKey())
            queued = -1;
        if (!mc.player.isGliding() || mc.player.getInventory().getSelectedSlot() != expected
                || (queued >= 0 && queued != expected)) {
            reset();
            return;
        }

        // Give a shared click first use of a rocket already in either hand.
        if (pendingSharedUse && (mc.player.getMainHandStack().isOf(Items.FIREWORK_ROCKET)
                || mc.player.getOffHandStack().isOf(Items.FIREWORK_ROCKET))) return;

        if (delayTimer.hasReached(currentStepDelayMs)) {
            processSequence(queued);
        }
        // Otherwise only an immediate switch can supply a rocket this tick.
        if (state != SequenceState.USING) pendingSharedUse = false;
    }

    private void handleKeyDetection() {
        boolean keyPressed = KeyUtils.isKeyPressed(activateKey.getKey());

        if (keyPressed && !wasKeyPressed) {
            if (mc.player != null && mc.player.isGliding() && state == SequenceState.IDLE) {
                startSequence();
            }
        }
        wasKeyPressed = keyPressed;
    }

    private void startSequence() {
        if (mc.player != null) {
            originalSlot = mc.player.getInventory().getSelectedSlot();
            var use = (KeyBindingAccessor) mc.options.useKey;
            pendingSharedUse = use.getTimesPressed() > 0 && use.getBoundKey().getCode() == activateKey.getKey();
        }
        state = SequenceState.SWITCHING;
        currentStepDelayMs = randomDelay();
        delayTimer.reset();
    }

    // A rocket or the targeted block/entity consumed this shared press.
    public static void onSharedUseResult(net.minecraft.util.ActionResult result) {
        if (!result.isAccepted() || !InputContext.isVanillaUse()) return;
        var system = dlindustries.uk.daduncs.System.INSTANCE;
        if (system == null || system.getModuleManager() == null) return;
        var macro = system.getModuleManager().getModule(FireworkMacro.class);
        if (macro == null || !macro.isEnabled() || !macro.pendingSharedUse) return;
        var player = macro.mc.player;
        if (player == null || !player.isGliding()) return;
        int selected = player.getInventory().getSelectedSlot();
        if (selected == macro.originalSlot) macro.reset();
        else if (macro.state == SequenceState.USING && selected == macro.fireworkSlot.getValueInt() - 1)
            macro.finishUse();
    }

    private void processSequence(int queued) {
        if (mc.player == null) {
            reset();
            return;
        }

        switch (state) {
            case SWITCHING:
                if (mc.player.isUsingItem() || !AntibanbyDaduncs.canSwapSlotNow() || AntibanbyDaduncs.isSlotPending()) {
                    return;
                }
                int slot = fireworkSlot.getValueInt() - 1;
                if (!mc.player.getInventory().getStack(slot).isOf(Items.FIREWORK_ROCKET)) {
                    reset();
                    return;
                }
                // Vanilla will reselect the player's slot before Use.
                if (queued >= 0 && queued != slot) {
                    reset();
                    return;
                }
                if (!InventoryUtils.setInvSlot(slot)) return;
                state = SequenceState.USING;
                currentStepDelayMs = Math.max(50L, randomDelay());
                delayTimer.reset();
                break;

            case USING:
                if (mc.getOverlay() != null || !mc.isWindowFocused()
                        || mc.player.isUsingItem() || !AntibanbyDaduncs.canUseItemNow(Hand.MAIN_HAND) || AntibanbyDaduncs.isSlotPending()) {
                    return;
                }
                if (!mc.player.getMainHandStack().isOf(Items.FIREWORK_ROCKET)) {
                    reset();
                    return;
                }
                if (!dlindustries.uk.daduncs.utils.WorldUtils.useItem(mc.player, Hand.MAIN_HAND)) {
                    currentStepDelayMs = Math.max(50L, randomDelay());
                    delayTimer.reset();
                    return;
                }
                finishUse();
                break;

            case SWITCHING_BACK:
                if (mc.player.isUsingItem() || !AntibanbyDaduncs.canSwapSlotNow() || AntibanbyDaduncs.isSlotPending()) {
                    return;
                }
                if (switchBack.getValue() && originalSlot != -1 && (queued < 0 || queued == originalSlot)) {
                    if (!InventoryUtils.setInvSlot(originalSlot)) return;
                }
                reset();
                break;

            case IDLE:
                break;
        }
    }

    private void finishUse() {
        pendingSharedUse = false;
        if (switchBack.getValue()) {
            state = SequenceState.SWITCHING_BACK;
            currentStepDelayMs = Math.max(50L, randomDelay());
            delayTimer.reset();
        } else {
            reset();
        }
    }

    private void reset() {
        pendingSharedUse = false;
        state = SequenceState.IDLE;
        originalSlot = -1;
        currentStepDelayMs = 0;
        delayTimer.reset();
    }
}
