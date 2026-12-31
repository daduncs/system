package dlindustries.uk.daduncs.managers;

import java.util.EnumSet;
import java.util.function.BooleanSupplier;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.item.Item;
import net.minecraft.registry.RegistryKey;

public final class InputContext {
    private enum NativeAction { NONE, CLICK, RESTART, HELD, RELEASE, SLOT_SYNC }
    private static final ThreadLocal<NativeAction> nativeAction = ThreadLocal.withInitial(() -> NativeAction.NONE);
    private static final ThreadLocal<UseAttempt> moduleUse = new ThreadLocal<>();
    private static final ThreadLocal<NativeUse> vanillaUseHands = new ThreadLocal<>();
    private static final ThreadLocal<Hand> expectedHand = new ThreadLocal<>();
    private InputContext() {}

    public static boolean isVanillaAttack() {
        var action = nativeAction.get();
        return action == NativeAction.CLICK || action == NativeAction.RESTART;
    }

    // In 1.21.11 a spectator click selects a camera through attackEntity
    // even when the selected item would normally use a piercing attack.
    public static boolean isSpectatorSelection() {
        if (!isVanillaAttack()) return false;
        var client = net.minecraft.client.MinecraftClient.getInstance();
        return client != null && client.interactionManager != null && client.interactionManager.isFlyingLocked();
    }

    // This state ends when the current vanillaAttack callback returns.
    static void noteDigAbort() {
        if (nativeAction.get() == NativeAction.CLICK && !isModuleUse()) nativeAction.set(NativeAction.RESTART);
    }

    static boolean isDigRestart() { return nativeAction.get() == NativeAction.RESTART; }

    // Vanilla visits the slots in ascending order and consumes one press
    // per slot. Read the final selection without draining any presses.
    public static int queuedHotbarSlot() {
        var client = net.minecraft.client.MinecraftClient.getInstance();
        if (client == null || client.options == null || client.player == null || client.player.isSpectator()) return -1;
        var options = client.options;
        if (client.player.isInCreativeMode()
                && (options.saveToolbarActivatorKey.isPressed() || options.loadToolbarActivatorKey.isPressed())) return -1;
        var keys = options.hotbarKeys;
        for (int i = Math.min(9, keys.length) - 1; i >= 0; i--) {
            if (((dlindustries.uk.daduncs.mixin.KeyBindingAccessor) keys[i]).getTimesPressed() > 0) return i;
        }
        return -1;
    }

    public static boolean hasQueuedAttack() {
        var client = net.minecraft.client.MinecraftClient.getInstance();
        return client != null && client.options != null && client.options.attackKey != null
                && ((dlindustries.uk.daduncs.mixin.KeyBindingAccessor) client.options.attackKey).getTimesPressed() > 0;
    }

    static boolean isHeldMining() { return nativeAction.get() == NativeAction.HELD; }
    static boolean isVanillaMining() { return isVanillaAttack() || isHeldMining(); }
    static boolean isVanillaRelease() { return nativeAction.get() == NativeAction.RELEASE; }
    public static boolean isVanillaUse() { return vanillaUseHands.get() != null && !isModuleUse(); }
    static boolean isVanillaSlotSync() {
        return !isModuleUse() && (nativeAction.get() == NativeAction.SLOT_SYNC || isVanillaRelease());
    }

    static boolean isNativeInteraction() {
        return !isModuleUse() && (nativeAction.get() != NativeAction.NONE || vanillaUseHands.get() != null);
    }
    public static boolean isModuleUse() { return moduleUse.get() != null; }

    public static void serverSwing(Hand hand, Runnable action) {
        expectedSwing(hand, () -> { action.run(); return null; });
    }

    public static <T> T expectedSwing(Hand hand, java.util.function.Supplier<T> action) {
        var previous = expectedHand.get();
        expectedHand.set(hand);
        try { return action.get(); }
        finally {
            if (previous == null) expectedHand.remove();
            else expectedHand.set(previous);
        }
    }

    static boolean consumeExpectedSwing(Hand hand) {
        if (expectedHand.get() != hand) return false;
        expectedHand.remove();
        return true;
    }

    public static boolean vanillaAttack(BooleanSupplier action) {
        var previous = nativeAction.get();
        nativeAction.set(NativeAction.CLICK);
        try { return action.getAsBoolean(); }
        finally { nativeAction.set(previous); }
    }

    public static void vanillaMining(Runnable action) {
        runNative(NativeAction.HELD, action);
    }

    public static void vanillaRelease(Runnable action) {
        runNative(NativeAction.RELEASE, action);
    }

    public static void vanillaSlotSync(Runnable action) {
        runNative(NativeAction.SLOT_SYNC, action);
    }

    private static void runNative(NativeAction origin, Runnable action) {
        var previous = nativeAction.get();
        nativeAction.set(origin);
        try { action.run(); }
        finally { nativeAction.set(previous); }
    }

    public static boolean moduleUse(Runnable action) {
        return runUse(new UseAttempt(), action);
    }

    public static void vanillaUse(Runnable action) {
        var previous = vanillaUseHands.get();
        vanillaUseHands.set(new NativeUse());
        try {
            action.run();
        } finally {
            if (previous == null) vanillaUseHands.remove();
            else vanillaUseHands.set(previous);
        }
    }

    static boolean usedHand(Hand hand, boolean usedInTick) {
        return usedHand(hand, usedInTick, false);
    }

    static boolean usedHand(Hand hand, boolean usedInTick, boolean moduleUsedInTick) {
        var hands = vanillaUseHands.get();
        return hands == null || isModuleUse() ? usedInTick : (moduleUsedInTick || hands.items.contains(hand));
    }

    static void recordHandUse(Hand hand) {
        var hands = vanillaUseHands.get();
        if (hands != null && !isModuleUse()) hands.items.add(hand);
    }

    static void recordOffhandInteraction() {
        var hands = vanillaUseHands.get();
        if (hands != null && !isModuleUse()) hands.offhandInteraction = true;
    }

    static boolean offhandStarted(boolean startedInTick) {
        var hands = vanillaUseHands.get();
        return hands == null || isModuleUse() ? startedInTick : hands.offhandInteraction;
    }

    public static void dispatchListeners(Runnable dispatch) {
        var hands = vanillaUseHands.get();
        var origin = nativeAction.get();
        if (hands == null && origin == NativeAction.NONE) {
            dispatch.run();
            return;
        }
        if (hands != null) vanillaUseHands.remove();
        if (origin != NativeAction.NONE) nativeAction.set(NativeAction.NONE);
        try {
            dispatch.run();
        } finally {
            if (hands != null) vanillaUseHands.set(hands);
            if (origin != NativeAction.NONE) nativeAction.set(origin);
        }
    }

    public static boolean moduleBlockUse(Runnable action) {
        UseAttempt attempt = new UseAttempt();
        attempt.blockOnly = true;
        return runUse(attempt, action);
    }

    public static void recordBlockResult(Hand hand, ActionResult result) {
        UseAttempt attempt = moduleUse.get();
        if (attempt != null && attempt.blockOnly && hand == Hand.MAIN_HAND && result.isAccepted())
            attempt.accepted = true;
    }

    public static boolean moduleItemUse(Hand hand, RegistryKey<Item> item, Runnable action) {
        UseAttempt attempt = new UseAttempt();
        attempt.expectedHand = hand;
        attempt.expectedItem = item;
        attempt.itemOnly = true;
        return runUse(attempt, action);
    }

    private static boolean runUse(UseAttempt attempt, Runnable action) {

        if (isModuleUse()) return false;
        moduleUse.set(attempt);
        try {
            action.run();
            return attempt.accepted;
        } finally { moduleUse.remove(); }
    }

    public static void recordResult(ActionResult result) {
        UseAttempt attempt = moduleUse.get();
        if (attempt != null && !attempt.itemOnly && !attempt.blockOnly && result.isAccepted()) attempt.accepted = true;
    }

    public static void recordItemResult(Hand hand, RegistryKey<Item> item, ActionResult result) {
        UseAttempt attempt = moduleUse.get();
        if (attempt != null && attempt.itemOnly && hand == attempt.expectedHand
                && item == attempt.expectedItem && result.isAccepted()) attempt.accepted = true;
    }

    private static final class NativeUse {
        final EnumSet<Hand> items = EnumSet.noneOf(Hand.class);
        boolean offhandInteraction;
    }

    private static final class UseAttempt {
        boolean accepted;
        boolean itemOnly;
        boolean blockOnly;
        Hand expectedHand;
        RegistryKey<Item> expectedItem;
    }
}
