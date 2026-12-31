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

package dlindustries.uk.daduncs.module.modules.sword;

import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.event.events.AttackListener;
import dlindustries.uk.daduncs.event.events.GameRenderListener;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.gui.Notice;
import dlindustries.uk.daduncs.imixin.IKeyBinding;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.mixin.MinecraftClientAccessor;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.modules.crystal.HitManager;
import dlindustries.uk.daduncs.module.modules.mace.MaceSwap;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.render.MarlowTargetCircleRenderer;
import dlindustries.uk.daduncs.utils.*;
import dlindustries.uk.daduncs.utils.rotation.Rotation;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class MarlowTBot extends Module implements TickListener, AttackListener {

    public enum ExchangeStatus { UNKNOWN, EVEN, WINNING, LOSING }

    public enum CombatState {
        NEUTRAL_OPENING("Neutral Opening"),
        BAIT_AND_SPACE("Bait & Space"),
        CRIT_DEFLECTION("Crit Deflection"),
        HIT_SELECT("Hit Select"),
        PUNISH_CRIT("Punish Crit"),
        NO_KB_CRIT("No-KB Crit"),
        DOUBLE_CRIT_FOLLOWUP("Double Crit Followup"),
        COMBO_HOLD("Combo Hold"),
        COMBO_ESCAPE("Combo Escape"),
        HIGH_PING_CROWDING("High-Ping Crowding");

        private final String name;

        CombatState(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    public enum MicroRoutine {
        NONE,
        W_TAP,
        PAUSING_W_TAP,
        S_TAP,
        STRAFE_W_TAP,
        CRIT_HIT,
        FALLING_SPRINT_HIT,
        SWORD_STUN_HIT,
        CROUCH_DODGE
    }

    private static final int STYLE_MOMENTUM_PRESSURE = 0;
    private static final int STYLE_WHIFF_PUNISHER = 1;
    private static final int STYLE_CRIT_PUNISHER = 2;

    private static final double TARGET_RANGE = 6.5;
    private static final double KEEP_TARGET_RANGE = 9.0;
    private static final double SAFE_ATTACK_REACH = 2.968;
    private static final double COUNTER_ATTACK_REACH = 2.982;
    private static final float MAX_TURN_SPEED = 86.0f;
    private static final int HIGH_PING_THRESHOLD = 95;
    private static final int JUMP_RESET_COOLDOWN_TICKS = 5;
    private static final double SNEAK_AIM_Y_OFFSET = 1.32;

    private static final double COMBO_TOO_CLOSE_DIST = 2.42;
    private static final double COMBO_SWEET_SPOT_MIN = 2.52;
    private static final double COMBO_SWEET_SPOT_MAX = 2.86;
    private static final float PRE_ATTACK_SPRINT_REENGAGE_COOLDOWN = 0.76f;

    private static final class KinematicState {
        double x, y, z;
        double vx, vy, vz;
        boolean onGround;
        boolean sprinting;
        float fallDistance;
        float cooldown;
        int hurtTime;
        float yaw;
        double groundY;

        void stepPhysics(int forward, int strafe, boolean jump, boolean sprintInput) {
            this.sprinting = sprintInput && forward > 0;
            if (this.onGround && jump) {
                this.vy = 0.42;
                this.onGround = false;
                if (this.sprinting) {
                    float rad = this.yaw * ((float) Math.PI / 180.0f);
                    this.vx -= MathHelper.sin(rad) * 0.2;
                    this.vz += MathHelper.cos(rad) * 0.2;
                }
            }

            double slipperiness = this.onGround ? 0.6 : 1.0;
            double accel = this.onGround
                    ? (0.1 * (this.sprinting ? 1.3 : 1.0) * (0.21600002 / (slipperiness * slipperiness * slipperiness)))
                    : (this.sprinting ? 0.025999999 : 0.02);

            double inputMagSq = forward * forward + strafe * strafe;
            if (inputMagSq >= 1.0E-4) {
                double norm = accel / Math.max(1.0, Math.sqrt(inputMagSq));
                double f = forward * norm;
                double s = strafe * norm;
                float rad = this.yaw * ((float) Math.PI / 180.0f);
                double sin = MathHelper.sin(rad);
                double cos = MathHelper.cos(rad);
                this.vx += s * cos - f * sin;
                this.vz += f * cos + s * sin;
            }

            this.x += this.vx;
            this.y += this.vy;
            this.z += this.vz;

            if (this.y <= this.groundY) {
                this.y = this.groundY;
                this.vy = 0.0;
                this.onGround = true;
                this.fallDistance = 0.0f;
            } else {
                this.onGround = false;
                if (this.vy < 0.0) {
                    this.fallDistance += (float) (-this.vy);
                } else {
                    this.fallDistance = 0.0f;
                }
            }

            double drag = (this.onGround ? 0.6 : 1.0) * 0.91;
            this.vx *= drag;
            this.vz *= drag;
            if (!this.onGround) {
                this.vy = (this.vy - 0.08) * 0.9800000190734863;
            }

            this.cooldown = Math.min(1.0f, this.cooldown + 0.08f);
            if (this.hurtTime > 0) {
                this.hurtTime--;
            }
        }

        void stepTargetVelocity(double obsVx, double obsVz) {
            this.x += obsVx;
            this.y += this.vy;
            this.z += obsVz;

            if (this.y <= this.groundY) {
                this.y = this.groundY;
                this.vy = 0.0;
                this.onGround = true;
                this.fallDistance = 0.0f;
            } else {
                this.onGround = false;
                if (this.vy < 0.0) {
                    this.fallDistance += (float) (-this.vy);
                } else {
                    this.fallDistance = 0.0f;
                }
                this.vy = (this.vy - 0.08) * 0.9800000190734863;
            }

            this.cooldown = Math.min(1.0f, this.cooldown + 0.08f);
            if (this.hurtTime > 0) {
                this.hurtTime--;
            }
        }

        double eyeToBoxDist(KinematicState other) {
            double eyeX = this.x;
            double eyeY = this.y + 1.62;
            double eyeZ = this.z;
            double halfW = 0.3;
            double clampedX = MathHelper.clamp(eyeX, other.x - halfW, other.x + halfW);
            double clampedY = MathHelper.clamp(eyeY, other.y, other.y + 1.8);
            double clampedZ = MathHelper.clamp(eyeZ, other.z - halfW, other.z + halfW);
            double dx = eyeX - clampedX;
            double dy = eyeY - clampedY;
            double dz = eyeZ - clampedZ;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }
    }

    private final SwordHitTracker hitTracker = new SwordHitTracker();
    private final SwordTradeTracker tradeTracker = new SwordTradeTracker();
    private final SwordEntryTiming entryTiming = new SwordEntryTiming();

    private static boolean lockingUserInputs = false;

    private final bool antiBot = new bool(EncryptedString.of("AntiBot"), true)
            .setDescription(EncryptedString.of("Filters suspected bots and NPCs. Disable to target practice bots."));
    private final bool silentAim = new bool(EncryptedString.of("Silent Aim"), false)
            .setDescription(EncryptedString.of("Silently aims and attacks without taking over your visual camera"));
    private final bool hitCircle = new bool(EncryptedString.of("Hit Circle"), true)
            .setDescription(EncryptedString.of("Shows an animated theme-colored circle around MarlowTBot's current target"));
    private final MarlowTargetCircleRenderer targetCircle = new MarlowTargetCircleRenderer(this::getHitCircleTarget);
    private boolean savedToggleSprint = false;
    private boolean savedToggleSneak = false;
    private boolean pendingToggleRestore = false;
    private float currentSilentYaw = 0.0f;
    private float currentSilentPitch = 0.0f;
    private boolean silentAimActive = false;

    private CombatState currentState = CombatState.NEUTRAL_OPENING;
    private MicroRoutine activeMicro = MicroRoutine.NONE;
    private CombatState pendingPostCritState = null;
    private int tacticalStyle = STYLE_MOMENTUM_PRESSURE;
    private int styleHitDiff = 0;
    private int ticksSinceStyleSwitch = 0;
    private int microTick = 0;
    private int currentWTapReleaseDuration = 1;
    private boolean shieldMomentumDuringWTap = false;
    private int ticksInState = 0;
    private int ticksSinceLastJumpReset = 50;
    private int ticksWaitingForLanding = 0;
    private int ticksSinceLastConfirmedHit = 100;
    private int ticksSinceLastHitTaken = 100;
    private int ticksSinceOurLastCrit = 100;
    private int baitHoldTicks = 0;
    private int approachJumpCount = 0;
    private int ticksSinceApproachJump = 100;
    private int consecutiveCritsInTrade = 0;

    private boolean jumpResetPending = false;
    private boolean mandatoryCounterPending = false;
    private boolean jumpResetSkippedForHitSelect = false;
    private boolean autoWhiffEligibleThisExchange = false;
    private int ticksSinceIntentionalWhiff = 100;
    private int offScreenReactionDelayTicks = 0;
    private float nextDynamicCooldownThreshold = 0.90f;

    private float angularVelYaw = 0.0f;
    private float angularVelPitch = 0.0f;
    private float serverSyncedYaw = 0.0f;
    private float serverSyncedPitch = 0.0f;
    private float ouStiffnessOffset = 0.0f;
    private float ouDampingOffset = 0.0f;
    private float crossAxisArcFactor = 0.018f;
    private double ouAimOffsetX = 0.0;
    private double ouAimOffsetY = 0.0;
    private double ouAimOffsetZ = 0.0;

    private final Box[] botHitboxHistory = new Box[12];
    private int hitboxHistoryIdx = 0;
    private double enemyToGhostDist = 4.0;

    private PlayerEntity target = null;
    private Vec3d prevTargetPos = Vec3d.ZERO;
    private Vec3d targetVel = Vec3d.ZERO;
    private double targetHorizontalSpeed = 0.0;
    private int targetStationaryTicks = 0;
    private int targetAirborneTicks = 0;
    private float targetEstCooldown = 1.0f;
    private float prevTargetSwing = 0.0f;
    private float targetFallDistance = 0.0f;
    private boolean prevTargetOnGround = true;
    private boolean targetWasOnGroundAtHit = true;
    private double estimatedGroundY = 96.0;
    private int comboHitCounter = 0;
    private int takenHitCounter = 0;

    private int enemyTotalHitsTaken = 0;
    private int enemyCritCount = 0;
    private int enemyJumpResetCount = 0;
    private int consecutiveEnemyJumpResets = 0;
    private boolean enemyJumpResetLastHit = false;
    private boolean enemyJumpResetEvaluatedThisHit = false;
    private boolean enemyNoKbCritDetected = false;
    private int enemyHitSelectCount = 0;
    private boolean enemyJustCritUs = false;
    private boolean enemyDelayedAirSwing = false;

    private boolean prevLocalSprinting = false;
    private boolean executingBotAttack = false;
    private int ticksSinceAttackAttempt = 100;
    private boolean pendingAttackConfirmation = false;
    private boolean latchedAttackWasCrit = false;
    private boolean latchedAttackWasSprintKb = false;

    private final boolean[] sneakHistory = new boolean[20];
    private int sneakHistoryIdx = 0;

    private double prevDistanceToTarget = 0.0;
    private double closingSpeed = 0.0;
    private final double[] gcdRemainder = new double[2];

    public MarlowTBot() {
        super(EncryptedString.of("MarlowTBot"),
                EncryptedString.of("100% WR in HvH in sword pvp"),
                -1,
                Category.SWORD);
        setTag(EncryptedString.of("Bannable"));
        addSetting(silentAim);
        addSetting(hitCircle);
        addSetting(antiBot);
    }

    private PlayerEntity getHitCircleTarget() {
        if (!isEnabled() || !hitCircle.getValue() || mc.player == null || mc.world == null
                || !mc.player.isAlive() || target == null || target.getEntityWorld() != mc.world
                || !isValidCombatTarget(target)) {
            return null;
        }
        return target;
    }

    public float getEffectiveYaw() {
        return (silentAim.getValue() && silentAimActive) ? currentSilentYaw : (mc.player != null ? mc.player.getYaw() : 0.0f);
    }

    public float getEffectivePitch() {
        return (silentAim.getValue() && silentAimActive) ? currentSilentPitch : (mc.player != null ? mc.player.getPitch() : 0.0f);
    }

    public static boolean isLockingInputs() {
        return lockingUserInputs;
    }

    @Override
    public void onEnable() {
        List<String> disabled = new ArrayList<>();
        for (Class<? extends Module> type : List.of(
                TriggerBot.class,
                AutoJumpReset.class,
                AutoWTap.class,
                AimAssist.class,
                SilentHitbox.class,
                HitManager.class,
                MaceSwap.class
        )) {
            Module module = System.INSTANCE.getModuleManager().getModule(type);
            if (module != null && module.isEnabled()) {
                module.setEnabled(false);
                disabled.add(module.getName().toString());
            }
        }

        if (!disabled.isEmpty()) {
            Notice.show(join(disabled) + (disabled.size() == 1 ? " was" : " were") + " turned off to not interfere with MarlowTBot");
        }

        Sprint sprint = System.INSTANCE.getModuleManager().getModule(Sprint.class);
        if (sprint != null && !sprint.isEnabled()) {
            sprint.setEnabled(true);
        }

        eventManager.add(TickListener.class, this);
        eventManager.add(AttackListener.class, this);
        targetCircle.reset();
        eventManager.add(GameRenderListener.class, targetCircle);

        resetInternalState();
        super.onEnable();
    }

    @Override
    public void onDisable() {
        eventManager.remove(TickListener.class, this);
        eventManager.remove(AttackListener.class, this);
        eventManager.remove(GameRenderListener.class, targetCircle);
        targetCircle.reset();

        if (SilentRot.isOwnedBy(this) && mc.player != null && mc.world != null
                && mc.player.isAlive() && !mc.player.isDead()
                && !mc.player.isSpectator() && !mc.player.hasVehicle()) {
            silentAimActive = false;
            SilentRot.releaseGracefully(this);
        } else if (silentAimActive || SilentRot.isOwnedBy(this)) {
            silentAimActive = false;
            SilentRot.stop(this);
        }

        releaseControlToUser();
        if (pendingToggleRestore && mc.options != null) {
            restoreSavedToggles();
            pendingToggleRestore = false;
        }
        resetInternalState();
        super.onDisable();
    }

    @Override
    public void onPlayerChanged() {
        silentAimActive = false;
        SilentRot.stop(this);
        releaseControlToUser();
        resetInternalState();
    }

    private void resetInternalState() {
        lockingUserInputs = false;
        pendingToggleRestore = false;
        currentState = CombatState.NEUTRAL_OPENING;
        activeMicro = MicroRoutine.NONE;
        pendingPostCritState = null;
        tacticalStyle = STYLE_MOMENTUM_PRESSURE;
        styleHitDiff = 0;
        ticksSinceStyleSwitch = 0;
        microTick = 0;
        currentWTapReleaseDuration = 1;
        shieldMomentumDuringWTap = false;
        ticksInState = 0;
        ticksSinceLastJumpReset = 50;
        ticksWaitingForLanding = 0;
        ticksSinceLastConfirmedHit = 100;
        ticksSinceLastHitTaken = 100;
        ticksSinceOurLastCrit = 100;
        baitHoldTicks = 0;
        approachJumpCount = 0;
        ticksSinceApproachJump = 100;
        consecutiveCritsInTrade = 0;

        jumpResetPending = false;
        mandatoryCounterPending = false;
        jumpResetSkippedForHitSelect = false;
        autoWhiffEligibleThisExchange = false;
        ticksSinceIntentionalWhiff = 100;
        offScreenReactionDelayTicks = 0;
        nextDynamicCooldownThreshold = 0.90f;

        angularVelYaw = 0.0f;
        angularVelPitch = 0.0f;
        ouStiffnessOffset = 0.0f;
        ouDampingOffset = 0.0f;
        crossAxisArcFactor = 0.018f;
        ouAimOffsetX = 0.0;
        ouAimOffsetY = 0.0;
        ouAimOffsetZ = 0.0;
        if (silentAimActive) {
            silentAimActive = false;
            SilentRot.stop(this);
        }
        currentSilentYaw = (mc != null && mc.player != null)
                ? (AntibanbyDaduncs.hasSentRotation() ? AntibanbyDaduncs.getLastSentYaw() : mc.player.getYaw())
                : 0.0f;
        currentSilentPitch = (mc != null && mc.player != null)
                ? MathHelper.clamp(AntibanbyDaduncs.hasSentRotation() ? AntibanbyDaduncs.getLastSentPitch() : mc.player.getPitch(), -90.0f, 90.0f)
                : 0.0f;
        if (mc != null && mc.player != null) {
            serverSyncedYaw = AntibanbyDaduncs.hasSentRotation() ? AntibanbyDaduncs.getLastSentYaw() : mc.player.getYaw();
            serverSyncedPitch = MathHelper.clamp(
                    AntibanbyDaduncs.hasSentRotation() ? AntibanbyDaduncs.getLastSentPitch() : mc.player.getPitch(),
                    -90.0f, 90.0f);
        }

        for (int i = 0; i < botHitboxHistory.length; i++) botHitboxHistory[i] = null;
        hitboxHistoryIdx = 0;
        enemyToGhostDist = 4.0;

        target = null;
        prevTargetPos = Vec3d.ZERO;
        targetVel = Vec3d.ZERO;
        targetHorizontalSpeed = 0.0;
        targetStationaryTicks = 0;
        targetAirborneTicks = 0;
        targetEstCooldown = 1.0f;
        prevTargetSwing = 0.0f;
        targetFallDistance = 0.0f;
        prevTargetOnGround = true;
        targetWasOnGroundAtHit = true;
        hitTracker.reset(0, 0);
        tradeTracker.reset();
        entryTiming.reset();
        comboHitCounter = 0;
        takenHitCounter = 0;

        enemyTotalHitsTaken = 0;
        enemyCritCount = 0;
        enemyJumpResetCount = 0;
        consecutiveEnemyJumpResets = 0;
        enemyJumpResetLastHit = false;
        enemyJumpResetEvaluatedThisHit = false;
        enemyNoKbCritDetected = false;
        enemyHitSelectCount = 0;
        enemyJustCritUs = false;
        enemyDelayedAirSwing = false;

        prevLocalSprinting = false;
        executingBotAttack = false;
        ticksSinceAttackAttempt = 100;
        pendingAttackConfirmation = false;
        latchedAttackWasCrit = false;
        latchedAttackWasSprintKb = false;

        for (int i = 0; i < sneakHistory.length; i++) sneakHistory[i] = false;
        sneakHistoryIdx = 0;

        prevDistanceToTarget = 0.0;
        closingSpeed = 0.0;
        gcdRemainder[0] = 0;
        gcdRemainder[1] = 0;
    }

    @Override
    public void onTick() {
        if (mc.player == null || mc.world == null) {
            releaseControlToUser();
            return;
        }

        serverSyncedYaw = AntibanbyDaduncs.hasSentRotation() ? AntibanbyDaduncs.getLastSentYaw() : getEffectiveYaw();
        serverSyncedPitch = AntibanbyDaduncs.hasSentRotation()
                ? MathHelper.clamp(AntibanbyDaduncs.getLastSentPitch(), -90.0f, 90.0f)
                : getEffectivePitch();

        boolean targetDefeated = target != null && isTargetDefeated(target);
        boolean localDefeated = hasDeathCorpseEntitySpawned(mc.player) || mc.player.isDead()
                || mc.player.getHealth() <= 0.0f || mc.currentScreen instanceof DeathScreen;

        if (localDefeated) {
            pendingAttackConfirmation = false;
            target = null;
            if (silentAimActive) {
                silentAimActive = false;
                if (mc.player.isAlive() && !mc.player.isDead() && !mc.player.isSpectator() && !mc.player.hasVehicle()) {
                    SilentRot.releaseGracefully(this);
                } else {
                    SilentRot.stop(this);
                }
            }
        } else if (targetDefeated) {
            pendingAttackConfirmation = false;
            target = null;
        }

        if (mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused()) {
            unpressAllForScreen();
            return;
        }

        if (pendingToggleRestore && mc.options != null) {
            restoreSavedToggles();
            pendingToggleRestore = false;
        }

        if (mc.player.isSpectator() || mc.player.hasVehicle()) {
            releaseControlToUser();
            if (silentAimActive) {
                silentAimActive = false;
                SilentRot.stop(this);
            }
            return;
        }

        if (localDefeated) {
            releaseControlToUser();
            return;
        }

        if (!WorldUtils.isSword(mc.player.getMainHandStack())) {
            releaseControlToUser();
            if (silentAimActive) {
                stepSilentAimToCamera();
            }
            return;
        }

        PlayerEntity newTarget = findTarget();
        if (newTarget == null) {
            releaseControlToUser();
            currentState = CombatState.NEUTRAL_OPENING;
            activeMicro = MicroRoutine.NONE;
            pendingPostCritState = null;
            microTick = 0;
            target = null;
            if (silentAimActive) {
                stepSilentAimToCamera();
            }
            return;
        }

        if (!lockingUserInputs && mc.options != null) {
            savedToggleSprint = mc.options.sprintKey.isPressed();
            savedToggleSneak = mc.options.sneakKey.isPressed();
        }
        lockingUserInputs = true;
        drainPhysicalClickQueues();

        if (newTarget != target) {
            target = newTarget;
            if (!silentAimActive || !SilentRot.on()) {
                currentSilentYaw = AntibanbyDaduncs.hasSentRotation() ? AntibanbyDaduncs.getLastSentYaw() : mc.player.getYaw();
                currentSilentPitch = MathHelper.clamp(
                        AntibanbyDaduncs.hasSentRotation() ? AntibanbyDaduncs.getLastSentPitch() : mc.player.getPitch(),
                        -90.0f, 90.0f);
            }
            prevTargetPos = target.getEntityPos();
            prevTargetOnGround = target.isOnGround();
            targetWasOnGroundAtHit = target.isOnGround();
            hitTracker.reset(mc.player.hurtTime, target.hurtTime);
            tradeTracker.reset();
            entryTiming.reset();
            targetEstCooldown = 1.0f;
            prevTargetSwing = target.handSwingProgress;
            targetFallDistance = 0.0f;
            ticksSinceLastConfirmedHit = 100;
            activeMicro = MicroRoutine.NONE;
            pendingPostCritState = null;
            microTick = 0;
            currentState = CombatState.NEUTRAL_OPENING;
            ticksInState = 0;
            jumpResetPending = false;
            prevDistanceToTarget = mc.player.getEyePos().distanceTo(target.getEntityPos());
            closingSpeed = 0.0;
            targetHorizontalSpeed = 0.0;
            targetStationaryTicks = 0;
            targetAirborneTicks = 0;
            enemyTotalHitsTaken = 0;
            enemyCritCount = 0;
            enemyJumpResetCount = 0;
            consecutiveEnemyJumpResets = 0;
            enemyJumpResetLastHit = false;
            enemyJumpResetEvaluatedThisHit = false;
            enemyNoKbCritDetected = false;
            enemyHitSelectCount = 0;
            enemyJustCritUs = false;
            enemyDelayedAirSwing = false;
            pendingAttackConfirmation = false;
            ticksSinceAttackAttempt = 100;
            ticksSinceOurLastCrit = 100;
            ticksSinceLastHitTaken = 100;
            baitHoldTicks = 0;
            approachJumpCount = 0;
            ticksSinceApproachJump = 100;
            consecutiveCritsInTrade = 0;
            takenHitCounter = 0;
            comboHitCounter = 0;
            tacticalStyle = STYLE_MOMENTUM_PRESSURE;
            styleHitDiff = 0;
            ticksSinceStyleSwitch = 0;
            mandatoryCounterPending = false;
            jumpResetSkippedForHitSelect = false;
            autoWhiffEligibleThisExchange = false;
            ticksSinceIntentionalWhiff = 100;
            rollNextDynamicCooldownThreshold();
            angularVelYaw = 0.0f;
            angularVelPitch = 0.0f;

            Rotation initialRot = RotationUtils.getDirection(mc.player.getEyePos(), target.getBoundingBox().getCenter());
            float initialYawDiff = Math.abs(MathHelper.wrapDegrees((float) initialRot.yaw() - getEffectiveYaw()));
            double initialDist = WorldUtils.getEyeToBoxDistance(mc.player, target);
            offScreenReactionDelayTicks = (initialYawDiff > 68.0f && initialDist > 3.30) ? 2 : 0;
        }

        ticksInState++;
        ticksSinceLastJumpReset++;
        ticksSinceAttackAttempt++;
        ticksSinceIntentionalWhiff++;
        ticksSinceLastConfirmedHit++;
        ticksSinceLastHitTaken++;
        ticksSinceOurLastCrit++;
        ticksSinceApproachJump++;
        ticksSinceStyleSwitch++;

        if (ticksSinceLastConfirmedHit > 24) {
            comboHitCounter = 0;
            consecutiveCritsInTrade = 0;
            enemyJumpResetLastHit = false;
        }
        if (ticksSinceLastHitTaken > 45) {
            takenHitCounter = 0;
        }

        double eyeToBoxDist = WorldUtils.getEyeToBoxDistance(mc.player, target);
        if (comboHitCounter > 0 || takenHitCounter > 0
                || (mc.player.isOnGround() && (eyeToBoxDist > 4.20 || ticksSinceApproachJump >= 16))) {
            approachJumpCount = 0;
        }
        sampleSensors(eyeToBoxDist);

        if (offScreenReactionDelayTicks > 0 && eyeToBoxDist > 3.25 && mc.player.hurtTime == 0) {
            offScreenReactionDelayTicks--;
        } else {
            offScreenReactionDelayTicks = 0;
            updateEsportsAim(target, eyeToBoxDist);
        }

        boolean inCrosshairRange = isCrosshairInRange(target);
        float rawClientCooldown = mc.player.getAttackCooldownProgress(0.5f);
        float whiffSimulatedCooldown = Math.min(1.0f, ticksSinceIntentionalWhiff * 0.08f);
        float attackCooldown = Math.min(rawClientCooldown, whiffSimulatedCooldown);
        boolean highPingMode = isHighPing(target);

        boolean jumpResetThisTick = false;
        if (jumpResetPending && SwordCounterTiming.inJumpResetWindow(mc.player.hurtTime)
                && mc.player.isOnGround() && ticksSinceLastJumpReset >= JUMP_RESET_COOLDOWN_TICKS) {
            if (activeMicro == MicroRoutine.S_TAP || activeMicro == MicroRoutine.W_TAP
                    || activeMicro == MicroRoutine.PAUSING_W_TAP || activeMicro == MicroRoutine.STRAFE_W_TAP) {
                activeMicro = MicroRoutine.NONE;
                microTick = 0;
            }
            ticksSinceLastJumpReset = 0;
            jumpResetPending = false;
            jumpResetThisTick = true;
            if (eyeToBoxDist <= 3.10) {
                transitionTo(CombatState.PUNISH_CRIT);
            }
        }

        if (!mc.player.isOnGround() && microTick == 0
                && (activeMicro == MicroRoutine.W_TAP || activeMicro == MicroRoutine.PAUSING_W_TAP
                || activeMicro == MicroRoutine.S_TAP || activeMicro == MicroRoutine.STRAFE_W_TAP)) {

            activeMicro = MicroRoutine.NONE;
            shieldMomentumDuringWTap = false;
        }

        considerTradePriorityInterrupt(inCrosshairRange, attackCooldown, highPingMode);

        if (activeMicro != MicroRoutine.NONE) {
            tickMicroRoutine(eyeToBoxDist, inCrosshairRange, attackCooldown, highPingMode);
        } else {
            stepFSM(eyeToBoxDist, inCrosshairRange, attackCooldown, highPingMode);

            if (activeMicro != MicroRoutine.NONE) {
                tickMicroRoutine(eyeToBoxDist, inCrosshairRange, attackCooldown, highPingMode);
            }
        }

        if (jumpResetThisTick && mc.options != null && activeMicro != MicroRoutine.CRIT_HIT) {
            applyInputs(1, 0, 0, 0, 1, 1, 0);
        }
    }

    private boolean hasDeathCorpseEntitySpawned(PlayerEntity player) {
        if (mc.world == null || player == null) return false;
        String corpseName = "death" + player.getName().getString().toLowerCase();
        for (PlayerEntity entity : mc.world.getPlayers()) {
            if (entity != player && entity.getName().getString().toLowerCase().equals(corpseName)) {
                return true;
            }
        }
        return false;
    }

    private void updateEsportsAim(PlayerEntity enemy, double eyeToBoxDist) {
        Vec3d aimPoint = computeAimPoint(enemy, eyeToBoxDist);
        Rotation targetRot = RotationUtils.getDirection(mc.player.getEyePos(), aimPoint);

        boolean alreadyOnTarget = isCrosshairInRange(enemy);
        boolean urgentStrikeWindow = !alreadyOnTarget && eyeToBoxDist <= 3.35
                && mc.player.getAttackCooldownProgress(0.5f) >= 0.72f;

        float distanceRamp = (eyeToBoxDist > 3.60)
                ? MathHelper.clamp((float) ((6.80 - eyeToBoxDist) / 3.20), 0.38f, 1.0f)
                : 1.0f;

        stepEsportsAim(targetRot, alreadyOnTarget, urgentStrikeWindow, distanceRamp, false);
    }

    private void stepSilentAimToCamera() {
        if (!SilentRot.isOwnedBy(this)) {
            silentAimActive = false;
            angularVelYaw = 0.0f;
            angularVelPitch = 0.0f;
            return;
        }
        if (!silentAim.getValue() || mc.player == null) {
            silentAimActive = false;
            if (mc.player != null && mc.world != null && mc.player.isAlive() && !mc.player.isDead()
                    && !mc.player.isSpectator() && !mc.player.hasVehicle()) {
                SilentRot.releaseGracefully(this);
            } else {
                SilentRot.stop(this);
            }
            angularVelYaw = 0.0f;
            angularVelPitch = 0.0f;
            return;
        }

        if (AntibanbyDaduncs.hasSentRotation()
                && (Math.abs(MathHelper.wrapDegrees(currentSilentYaw - serverSyncedYaw)) > 1e-3f
                || Math.abs(currentSilentPitch - serverSyncedPitch) > 1e-3f)) {
            currentSilentYaw = serverSyncedYaw;
            currentSilentPitch = serverSyncedPitch;
            gcdRemainder[0] = 0.0;
            gcdRemainder[1] = 0.0;
        }

        Rotation cameraRot = new Rotation(mc.player.getYaw(), mc.player.getPitch());
        float errorYaw = MathHelper.wrapDegrees((float) cameraRot.yaw() - currentSilentYaw);
        float errorPitch = (float) cameraRot.pitch() - currentSilentPitch;
        double gcd = Math.max(1e-4, RotationUtils.getGCD());

        if (Math.abs(errorYaw) < gcd * 0.5 && Math.abs(errorPitch) < gcd * 0.5) {
            silentAimActive = false;
            SilentRot.stop(this);
            angularVelYaw = 0.0f;
            angularVelPitch = 0.0f;
            return;
        }

        stepEsportsAim(cameraRot, false, false, 1.0f, true);
    }

    private void stepEsportsAim(Rotation targetRot, boolean alreadyOnTarget, boolean urgentStrikeWindow, float distanceRamp, boolean returningToCamera) {
        if (silentAim.getValue()) {
            if (!SilentRot.isAvailableTo(this)) {
                return;
            }
            if (!silentAimActive || !SilentRot.on()
                    || (AntibanbyDaduncs.hasSentRotation()
                    && (Math.abs(MathHelper.wrapDegrees(currentSilentYaw - serverSyncedYaw)) > 1e-3f
                    || Math.abs(currentSilentPitch - serverSyncedPitch) > 1e-3f))) {
                currentSilentYaw = AntibanbyDaduncs.hasSentRotation() ? serverSyncedYaw : mc.player.getYaw();
                currentSilentPitch = MathHelper.clamp(
                        AntibanbyDaduncs.hasSentRotation() ? serverSyncedPitch : mc.player.getPitch(),
                        -90.0f, 90.0f);
                gcdRemainder[0] = 0.0;
                gcdRemainder[1] = 0.0;
            }
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();

        ouStiffnessOffset = MathHelper.clamp(ouStiffnessOffset * 0.88f + (float) rng.nextGaussian() * 0.022f, -0.09f, 0.09f);
        ouDampingOffset = MathHelper.clamp(ouDampingOffset * 0.88f + (float) rng.nextGaussian() * 0.018f, -0.07f, 0.07f);
        if (rng.nextInt(16) == 0) {
            crossAxisArcFactor = (float) rng.nextDouble(-0.032, 0.032);
        }

        float currentYaw = silentAim.getValue() ? currentSilentYaw
                : (silentAimActive && AntibanbyDaduncs.hasSentRotation() ? serverSyncedYaw : getEffectiveYaw());
        float currentPitch = silentAim.getValue() ? currentSilentPitch
                : (silentAimActive && AntibanbyDaduncs.hasSentRotation() ? serverSyncedPitch : getEffectivePitch());

        float errorYaw = MathHelper.wrapDegrees((float) targetRot.yaw() - currentYaw);
        float errorPitch = (float) targetRot.pitch() - currentPitch;

        float baseStiffnessYaw = urgentStrikeWindow ? 0.66f : (alreadyOnTarget && Math.abs(errorYaw) < 6.0f ? 0.32f : 0.52f);
        float baseDampingYaw = urgentStrikeWindow ? 0.27f : 0.41f;

        float baseStiffnessPitch = urgentStrikeWindow ? 0.60f : (alreadyOnTarget && Math.abs(errorPitch) < 5.0f ? 0.30f : 0.46f);
        float baseDampingPitch = urgentStrikeWindow ? 0.29f : 0.44f;

        float stiffnessYaw = MathHelper.clamp((baseStiffnessYaw + ouStiffnessOffset) * distanceRamp, 0.22f, 0.76f);
        float dampingYaw = MathHelper.clamp(baseDampingYaw + ouDampingOffset, 0.20f, 0.54f);
        float stiffnessPitch = MathHelper.clamp((baseStiffnessPitch + ouStiffnessOffset * 0.8f) * distanceRamp, 0.20f, 0.72f);
        float dampingPitch = MathHelper.clamp(baseDampingPitch + ouDampingOffset, 0.22f, 0.56f);

        float nonLinearGain = 0.84f + 0.16f * MathHelper.clamp(Math.abs(errorYaw) / 32.0f, 0.0f, 1.0f);

        angularVelYaw = angularVelYaw * dampingYaw + (errorYaw * stiffnessYaw * nonLinearGain);
        float crossAxisPitchImpulse = angularVelYaw * crossAxisArcFactor;
        angularVelPitch = angularVelPitch * dampingPitch + (errorPitch * stiffnessPitch) + crossAxisPitchImpulse;

        float motionMagnitude = Math.abs(angularVelYaw) + Math.abs(angularVelPitch);
        if (!returningToCamera) {
            if (motionMagnitude > 0.25f) {
                float tremorScale = Math.min(0.19f, motionMagnitude * 0.016f);
                angularVelYaw += (float) rng.nextGaussian() * tremorScale;
                angularVelPitch += (float) rng.nextGaussian() * (tremorScale * 0.72f);
            }

            if (Math.abs(angularVelYaw) > 0.45f && Math.abs(angularVelPitch) < 0.035f) {
                angularVelPitch += (float) (rng.nextGaussian() * 0.065);
            }
        }

        float stepYaw = MathHelper.clamp(angularVelYaw, -MAX_TURN_SPEED, MAX_TURN_SPEED);
        float stepPitch = MathHelper.clamp(angularVelPitch, -MAX_TURN_SPEED * 0.72f, MAX_TURN_SPEED * 0.72f);

        float nextYaw = currentYaw + stepYaw;
        float pitchBound = returningToCamera ? 90.0f : 89.7f;
        float nextPitch = MathHelper.clamp(currentPitch + stepPitch, -pitchBound, pitchBound);

        Rotation smoothRot = RotationUtils.applyGCD(currentYaw, currentPitch, nextYaw, nextPitch, gcdRemainder, !returningToCamera);
        if (silentAim.getValue()) {
            if (!SilentRot.isAvailableTo(this)) {
                return;
            }
            currentSilentYaw = (float) smoothRot.yaw();
            currentSilentPitch = MathHelper.clamp((float) smoothRot.pitch(), -90.0f, 90.0f);
            silentAimActive = true;
            SilentRot.set(currentSilentYaw, currentSilentPitch, this, returningToCamera);
        } else {
            if (silentAimActive) {
                silentAimActive = false;
                SilentRot.stop(this);
            }
            mc.player.setYaw((float) smoothRot.yaw());
            mc.player.setPitch(MathHelper.clamp((float) smoothRot.pitch(), -90.0f, 90.0f));
        }
    }

    private Vec3d computeAimPoint(PlayerEntity enemy, double eyeToBoxDist) {
        Vec3d eyePos = mc.player.getEyePos();
        Box box = enemy.getBoundingBox();
        ThreadLocalRandom rng = ThreadLocalRandom.current();

        ouAimOffsetX = MathHelper.clamp(ouAimOffsetX * 0.84 + rng.nextGaussian() * 0.014, -0.055, 0.055);
        ouAimOffsetY = MathHelper.clamp(ouAimOffsetY * 0.86 + rng.nextGaussian() * 0.018, -0.085, 0.085);
        ouAimOffsetZ = MathHelper.clamp(ouAimOffsetZ * 0.84 + rng.nextGaussian() * 0.014, -0.055, 0.055);

        double inset = eyeToBoxDist > 2.72 ? 0.048 : 0.105;
        double centerBlend = eyeToBoxDist > 2.80 ? 0.14 : MathHelper.clamp((2.80 - eyeToBoxDist) * 0.45, 0.16, 0.52);

        double minX = box.minX + inset;
        double maxX = box.maxX - inset;
        double minZ = box.minZ + inset;
        double maxZ = box.maxZ - inset;

        double minY = box.minY + 0.14;
        double maxY = (enemy.isInSneakingPose() || getSneakSpamRate() >= 2)
                ? Math.min(box.maxY - 0.08, enemy.getY() + SNEAK_AIM_Y_OFFSET)
                : box.maxY - 0.11;

        double closestX = MathHelper.clamp(eyePos.x, minX, Math.max(minX, maxX));
        double closestY = MathHelper.clamp(eyePos.y, minY, Math.max(minY, maxY));
        double closestZ = MathHelper.clamp(eyePos.z, minZ, Math.max(minZ, maxZ));

        double centerX = (box.minX + box.maxX) * 0.5;
        double centerY = box.minY + (box.maxY - box.minY) * 0.72;
        double centerZ = (box.minZ + box.maxZ) * 0.5;

        double aimX = MathHelper.lerp(centerBlend, closestX, centerX) + ouAimOffsetX;
        double aimY = MathHelper.lerp(Math.max(0.28, centerBlend * 0.85), closestY, centerY) + ouAimOffsetY;
        double aimZ = MathHelper.lerp(centerBlend, closestZ, centerZ) + ouAimOffsetZ;

        return new Vec3d(
                MathHelper.clamp(aimX, minX, Math.max(minX, maxX)),
                MathHelper.clamp(aimY, minY, Math.max(minY, maxY)),
                MathHelper.clamp(aimZ, minZ, Math.max(minZ, maxZ))
        );
    }

    private boolean isCrosshairInRange(PlayerEntity enemy) {
        double reachLimit = mandatoryCounterPending ? COUNTER_ATTACK_REACH : SAFE_ATTACK_REACH;
        Vec3d eyePos = mc.player.getEyePos();
        float lookYaw = getEffectiveYaw();
        float lookPitch = getEffectivePitch();
        Vec3d currentLookVec = WorldUtils.getPlayerLookVec(lookYaw, lookPitch);
        Box targetBox = enemy.getBoundingBox().expand(enemy.getTargetingMargin());
        if (targetBox.contains(eyePos)) {
            return true;
        }
        Optional<Vec3d> rayHit = targetBox.raycast(eyePos, eyePos.add(currentLookVec.multiply(reachLimit)));
        if (rayHit.isEmpty()) {
            return false;
        }

        Vec3d hitPos = rayHit.get();
        double hitDistSq = eyePos.squaredDistanceTo(hitPos);
        if (mc.world != null) {
            BlockHitResult blockHit = mc.world.raycast(new RaycastContext(
                    eyePos,
                    hitPos,
                    RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.NONE,
                    mc.player
            ));
            if (blockHit.getType() == HitResult.Type.BLOCK
                    && blockHit.getPos().squaredDistanceTo(eyePos) < hitDistSq) {
                return false;
            }
        }

        EntityHitResult entHit = ProjectileUtil.raycast(
                mc.player,
                eyePos,
                hitPos,
                mc.player.getBoundingBox().stretch(currentLookVec.multiply(reachLimit)).expand(1.0),
                e -> !e.isSpectator() && e.canHit(),
                hitDistSq
        );
        if (entHit != null && entHit.getEntity() != enemy) {
            return false;
        }

        float tickYawDelta = Math.abs(MathHelper.wrapDegrees(lookYaw - serverSyncedYaw));
        float tickPitchDelta = Math.abs(lookPitch - serverSyncedPitch);
        if (tickYawDelta > 16.5f || tickPitchDelta > 16.5f) {
            Vec3d syncedLookVec = WorldUtils.getPlayerLookVec(serverSyncedYaw, serverSyncedPitch);
            Optional<Vec3d> syncedHit = targetBox.expand(0.12).raycast(eyePos, eyePos.add(syncedLookVec.multiply(reachLimit + 0.15)));
            return syncedHit.isPresent();
        }
        return true;
    }

    private boolean isCrosshairAimedAtTargetCone(PlayerEntity enemy) {
        Vec3d eyePos = mc.player.getEyePos();
        Vec3d currentLookVec = WorldUtils.getPlayerLookVec(getEffectiveYaw(), getEffectivePitch());
        Box expandedBox = enemy.getBoundingBox().expand(0.25);
        return expandedBox.raycast(eyePos, eyePos.add(currentLookVec.multiply(4.5))).isPresent();
    }

    private boolean canLandCounterOrReenterWithinRechargeWindow(float attackCooldown) {
        KinematicState botSim = snapshotBot(attackCooldown);
        KinematicState tgtSim = snapshotTarget();
        double obsVx = targetVel.x;
        double obsVz = targetVel.z;

        for (int t = 1; t <= 10; t++) {
            botSim.stepPhysics(1, 0, false, true);
            tgtSim.stepTargetVelocity(obsVx, obsVz);
            double simDist = botSim.eyeToBoxDist(tgtSim);
            if (simDist <= 2.99) {
                return true;
            }
        }
        return false;
    }

    private boolean tryExecuteLostInteractionAutoWhiff(double eyeToBoxDist, boolean inCrosshairRange, float attackCooldown) {
        if (!AntibanbyDaduncs.canSwingAirNow() || mc.player.isSpectator() || !mc.player.isAlive() || mc.player.isDead()
                || mc.player.isUsingItem() || mc.player.isBlocking()
                || mc.player.isRiding() || mc.getOverlay() != null
                || !mc.isWindowFocused()
                || (mc.interactionManager != null && mc.interactionManager.isBreakingBlock())
                || ((MinecraftClientAccessor) mc).getAttackCooldown() > 0) {
            return false;
        }
        if (!autoWhiffEligibleThisExchange || inCrosshairRange) {
            return false;
        }
        if (ticksSinceIntentionalWhiff < 18 || ticksSinceAttackAttempt < 10) {
            return false;
        }
        if (eyeToBoxDist < 3.04 || eyeToBoxDist > 3.95 || attackCooldown < 0.86f) {
            return false;
        }
        if (mc.player.hurtTime >= 9) {
            return false;
        }
        if (!isCrosshairAimedAtTargetCone(target)) {
            return false;
        }
        if (canLandCounterOrReenterWithinRechargeWindow(attackCooldown)) {
            return false;
        }
        if (mc.world != null) {
            Vec3d eyePos = mc.player.getEyePos();
            Vec3d lookVec = WorldUtils.getPlayerLookVec(getEffectiveYaw(), getEffectivePitch());
            Vec3d blockEnd = eyePos.add(lookVec.multiply(mc.player.getBlockInteractionRange()));
            BlockHitResult blockHit = mc.world.raycast(new RaycastContext(
                    eyePos,
                    blockEnd,
                    RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.NONE,
                    mc.player
            ));
            if (blockHit.getType() == HitResult.Type.BLOCK) {
                return false;
            }
            double entityReach = mc.player.getEntityInteractionRange();
            Vec3d entityEnd = eyePos.add(lookVec.multiply(entityReach));
            Box entitySearch = mc.player.getBoundingBox().stretch(lookVec.multiply(entityReach)).expand(1.0);
            EntityHitResult entityHit = ProjectileUtil.raycast(
                    mc.player,
                    eyePos,
                    entityEnd,
                    entitySearch,
                    e -> !e.isSpectator() && e.canHit(),
                    entityReach * entityReach
            );
            if (entityHit != null) {
                return false;
            }
        }

        if (mc.interactionManager != null && mc.interactionManager.hasLimitedAttackSpeed()) {
            ((MinecraftClientAccessor) mc).setAttackCooldown(10);
        }
        mc.player.resetTicksSince();
        mc.player.swingHand(Hand.MAIN_HAND);
        ticksSinceIntentionalWhiff = 0;
        ticksSinceAttackAttempt = 0;
        autoWhiffEligibleThisExchange = false;
        mandatoryCounterPending = false;
        rollNextDynamicCooldownThreshold();

        transitionTo(CombatState.NEUTRAL_OPENING);
        return true;
    }

    private void rollNextDynamicCooldownThreshold() {
        int roll = ThreadLocalRandom.current().nextInt(100);
        if (roll < 42) {
            nextDynamicCooldownThreshold = 0.89f;
        } else if (roll < 84) {
            nextDynamicCooldownThreshold = 0.95f;
        } else {
            nextDynamicCooldownThreshold = 1.00f;
        }
    }

    private boolean shouldSkipJumpReset(double eyeToBoxDist) {
        float cooldown = mc.player.getAttackCooldownProgress(0.5f);

        return cooldown >= 0.82f && ticksSinceAttackAttempt >= 8
                && eyeToBoxDist <= 2.42 && closingSpeed > -0.02 && takenHitCounter == 1
                && !enemyJustCritUs
                && ThreadLocalRandom.current().nextInt(100) < 28;
    }

    private void evaluateOpponentJumpReset(double eyeToBoxDist) {
        if (enemyJumpResetEvaluatedThisHit || target == null) {
            return;
        }

        int targetHurt = target.hurtTime;
        if (targetHurt < 8 || targetHurt > 10) {
            return;
        }

        boolean validObservationWindow = ticksSinceLastConfirmedHit <= 3
                && targetWasOnGroundAtHit
                && !target.isOnGround();
        if (!validObservationWindow) {
            if (targetHurt == 8) {
                enemyJumpResetLastHit = false;
                enemyJumpResetEvaluatedThisHit = true;
                consecutiveEnemyJumpResets = 0;
            }
            return;
        }

        double dx = target.getX() - mc.player.getX();
        double dz = target.getZ() - mc.player.getZ();
        double distXZ = Math.hypot(dx, dz);
        if (distXZ < 1.0E-4) distXZ = 1.0E-4;
        double awayDirX = dx / distXZ;
        double awayDirZ = dz / distXZ;

        double awaySpeed = targetVel.x * awayDirX + targetVel.z * awayDirZ;
        boolean upwardJumpImpulse = targetVel.y >= 0.35 && targetVel.y <= 0.46;
        boolean cancelledHorizontalKb = latchedAttackWasSprintKb ? (awaySpeed < 0.13) : (awaySpeed < 0.06);

        if (upwardJumpImpulse && (cancelledHorizontalKb || closingSpeed >= -0.03)) {
            enemyJumpResetLastHit = true;
            enemyJumpResetEvaluatedThisHit = true;
            enemyJumpResetCount++;
            consecutiveEnemyJumpResets++;
        } else if (targetHurt == 8) {
            enemyJumpResetLastHit = false;
            enemyJumpResetEvaluatedThisHit = true;
            consecutiveEnemyJumpResets = 0;
        }
    }

    public boolean didOpponentJumpReset() {
        return enemyJumpResetLastHit && ticksSinceLastConfirmedHit <= 12;
    }

    private void sampleSensors(double eyeToBoxDist) {
        prevLocalSprinting = mc.player.isSprinting();

        if (mc.player.isOnGround()) {
            estimatedGroundY = mc.player.getY();
        } else if (target.isOnGround()) {
            estimatedGroundY = target.getY();
        }

        botHitboxHistory[hitboxHistoryIdx] = mc.player.getBoundingBox();
        int lagTicks = MathHelper.clamp(Math.round(Utils.getPing(target) / 50.0f) + 1, 1, botHitboxHistory.length - 1);
        int ghostIdx = (hitboxHistoryIdx - lagTicks + botHitboxHistory.length) % botHitboxHistory.length;
        Box ghostBox = botHitboxHistory[ghostIdx] != null ? botHitboxHistory[ghostIdx] : mc.player.getBoundingBox();
        hitboxHistoryIdx = (hitboxHistoryIdx + 1) % botHitboxHistory.length;

        Vec3d targetEye = target.getEyePos();
        double gx = MathHelper.clamp(targetEye.x, ghostBox.minX, ghostBox.maxX);
        double gy = MathHelper.clamp(targetEye.y, ghostBox.minY, ghostBox.maxY);
        double gz = MathHelper.clamp(targetEye.z, ghostBox.minZ, ghostBox.maxZ);
        enemyToGhostDist = targetEye.distanceTo(new Vec3d(gx, gy, gz));

        double currentDist = mc.player.getEyePos().distanceTo(target.getEntityPos());
        closingSpeed = prevDistanceToTarget - currentDist;
        prevDistanceToTarget = currentDist;
        entryTiming.observe(mc.player.age, closingSpeed);

        targetVel = target.getEntityPos().subtract(prevTargetPos);
        targetHorizontalSpeed = Math.hypot(targetVel.x, targetVel.z);
        if (targetHorizontalSpeed < 0.035 && target.isOnGround() && target.hurtTime == 0) {
            targetStationaryTicks++;
        } else if (targetHorizontalSpeed > 0.06) {
            targetStationaryTicks = 0;
        }

        if (!target.isOnGround()) {
            targetAirborneTicks++;
            if (targetVel.y < 0) {
                targetFallDistance += (float) Math.abs(targetVel.y);
            }
            if (targetAirborneTicks >= 3 && target.handSwingProgress == 0.0f && targetEstCooldown >= 0.70f) {
                enemyDelayedAirSwing = true;
            }
        } else {
            targetAirborneTicks = 0;
            targetFallDistance = 0.0f;
            enemyDelayedAirSwing = false;
        }

        sneakHistory[sneakHistoryIdx] = target.isInSneakingPose();
        sneakHistoryIdx = (sneakHistoryIdx + 1) % sneakHistory.length;

        if (target.handSwingProgress > 0.0f && prevTargetSwing == 0.0f) {
            targetEstCooldown = SwordCounterTiming.cooldownOnSwing(ticksSinceLastHitTaken);
            enemyDelayedAirSwing = false;
            baitHoldTicks = 0;
        } else {
            targetEstCooldown = Math.min(1.0f, targetEstCooldown + 0.08f);
        }
        prevTargetSwing = target.handSwingProgress;

        int localHurt = mc.player.hurtTime;
        int targetHurt = target.hurtTime;
        int confirmWindowTicks = Math.max(5, (Math.max(Utils.getPing(mc.player), Utils.getPing(target)) / 50) + 4);
        boolean enemyAirborneCrit = !target.isOnGround() && (targetFallDistance > 0.03f || target.getY() - mc.player.getY() > 0.20);
        int hitEvents = hitTracker.observe(localHurt, targetHurt, pendingAttackConfirmation,
                ticksSinceAttackAttempt, confirmWindowTicks, latchedAttackWasCrit, enemyAirborneCrit);
        if (hitEvents != 0) {
            entryTiming.clearGroundedDecision();
            entryTiming.clearReentryProtection();
        }

        if ((hitEvents & SwordHitTracker.HIT_RECEIVED) != 0) {
            takenHitCounter++;
            ticksSinceLastHitTaken = 0;
            enemyTotalHitsTaken++;
            comboHitCounter = 0;
            consecutiveCritsInTrade = 0;
            approachJumpCount = 0;
            styleHitDiff--;
            baitHoldTicks = 0;

            targetEstCooldown = 0.0f;
            enemyDelayedAirSwing = false;

            mandatoryCounterPending = true;
            autoWhiffEligibleThisExchange = (eyeToBoxDist >= 2.55 || target.isSprinting() || targetHorizontalSpeed > 0.14);
            jumpResetSkippedForHitSelect = shouldSkipJumpReset(eyeToBoxDist);
            jumpResetPending = !jumpResetSkippedForHitSelect;

            if (ticksSinceLastConfirmedHit <= 3) {
                enemyHitSelectCount++;
            }

            enemyJustCritUs = enemyAirborneCrit;
            if (enemyAirborneCrit) {
                enemyCritCount++;
                enemyNoKbCritDetected = (eyeToBoxDist <= 2.45 && closingSpeed >= -0.02);
            } else {
                enemyNoKbCritDetected = false;
            }

            if (takenHitCounter >= 3 || (styleHitDiff <= -2 && ticksSinceStyleSwitch >= 25)) {
                rotateTacticalStyle();
            }
        }

        if ((hitEvents & SwordHitTracker.HIT_DEALT) != 0) {
            comboHitCounter++;
            takenHitCounter = 0;
            baitHoldTicks = 0;
            approachJumpCount = 0;
            ticksSinceLastConfirmedHit = 0;
            targetWasOnGroundAtHit = prevTargetOnGround;
            enemyJumpResetLastHit = false;
            enemyJumpResetEvaluatedThisHit = false;
            mandatoryCounterPending = false;
            jumpResetSkippedForHitSelect = false;
            autoWhiffEligibleThisExchange = false;
            styleHitDiff++;
            if (latchedAttackWasCrit) {
                ticksSinceOurLastCrit = 0;
                consecutiveCritsInTrade++;
            } else {
                consecutiveCritsInTrade = 0;
            }
            pendingAttackConfirmation = false;
        }

        tradeTracker.observe(mc.player.age, (hitEvents & SwordHitTracker.HIT_DEALT) != 0,
                (hitEvents & SwordHitTracker.HIT_RECEIVED) != 0, latchedAttackWasCrit, latchedAttackWasSprintKb);
        tradeTracker.advance(mc.player.age, eyeToBoxDist);

        evaluateOpponentJumpReset(eyeToBoxDist);

        if (pendingAttackConfirmation && ticksSinceAttackAttempt >= confirmWindowTicks) {
            pendingAttackConfirmation = false;
        }

        prevTargetPos = target.getEntityPos();
        prevTargetOnGround = target.isOnGround();
    }

    private void rotateTacticalStyle() {
        tacticalStyle = (tacticalStyle + 1) % 3;
        styleHitDiff = 0;
        ticksSinceStyleSwitch = 0;
    }

    private KinematicState snapshotBot(float attackCooldown) {
        KinematicState k = new KinematicState();
        k.x = mc.player.getX();
        k.y = mc.player.getY();
        k.z = mc.player.getZ();
        Vec3d v = mc.player.getVelocity();
        k.vx = v.x;
        k.vy = v.y;
        k.vz = v.z;
        k.onGround = mc.player.isOnGround();
        k.sprinting = mc.player.isSprinting();
        k.fallDistance = (float) mc.player.fallDistance;
        k.cooldown = attackCooldown;
        k.hurtTime = mc.player.hurtTime;
        k.yaw = getEffectiveYaw();
        k.groundY = estimatedGroundY;
        return k;
    }

    private KinematicState snapshotTarget() {
        KinematicState k = new KinematicState();
        k.x = target.getX();
        k.y = target.getY();
        k.z = target.getZ();
        k.vx = targetVel.x;
        k.vy = targetVel.y;
        k.vz = targetVel.z;
        k.onGround = target.isOnGround();
        k.sprinting = target.isSprinting();
        k.fallDistance = targetFallDistance;
        k.cooldown = targetEstCooldown;
        k.hurtTime = target.hurtTime;
        k.yaw = target.getYaw();
        k.groundY = estimatedGroundY;
        return k;
    }

    private int predictTicksUntilBotLands(float attackCooldown) {
        if (mc.player.isOnGround()) return 0;
        KinematicState sim = snapshotBot(attackCooldown);
        for (int t = 1; t <= 8; t++) {
            sim.stepPhysics(1, 0, false, true);
            if (sim.onGround) {
                return t;
            }
        }
        return 9;
    }

    private double predictDistanceAfterSprintRelease() {

        Vec3d eye = mc.player.getEyePos().add(mc.player.getVelocity());
        Box box = target.getBoundingBox().offset(targetVel);
        return eye.distanceTo(new Vec3d(
                MathHelper.clamp(eye.x, box.minX, box.maxX),
                MathHelper.clamp(eye.y, box.minY, box.maxY),
                MathHelper.clamp(eye.z, box.minZ, box.maxZ)));
    }

    private int predictTicksUntilCritLanding(float attackCooldown) {
        int predictedTicks = predictTicksUntilBotLands(attackCooldown);
        if (mc.player.isOnGround()) return 0;
        if (mc.player.getVelocity().y >= 0.0) return predictedTicks;

        Box afterRelease = mc.player.getBoundingBox().offset(mc.player.getVelocity());
        return mc.world.isBlockSpaceEmpty(mc.player, afterRelease) ? Math.max(2, predictedTicks) : 1;
    }

    private boolean canPrepareAirborneCrit(int ticksUntilLand, float attackCooldown) {
        return SwordCounterTiming.canPrepareCrit(ticksUntilLand, attackCooldown,
                predictDistanceAfterSprintRelease(), SAFE_ATTACK_REACH);
    }

    private boolean shouldInitiateDescendingEntryJump(double eyeToBoxDist, float attackCooldown) {
        if (!mc.player.isOnGround() || mc.player.hurtTime > 0 || takenHitCounter > 0) {
            entryTiming.clearGroundedDecision();
            return false;
        }
        if (approachJumpCount >= 1 || ticksSinceApproachJump < 10 || attackCooldown < 0.70f) {
            entryTiming.clearGroundedDecision();
            return false;
        }

        boolean targetJumpingAtUs = (!target.isOnGround() || target.getY() - mc.player.getY() > 0.18)
                && target.hurtTime == 0
                && closingSpeed > 0.12
                && eyeToBoxDist >= 2.92 && eyeToBoxDist <= 4.45;
        if (targetJumpingAtUs) {

            return !shouldKeepGroundedForOpening(eyeToBoxDist, attackCooldown);
        }

        if (hitTracker.hasSignificantLead()) {
            return false;
        }

        if (eyeToBoxDist < 3.25 || eyeToBoxDist > 5.50 || closingSpeed < 0.08) {
            return false;
        }

        KinematicState botSim = snapshotBot(attackCooldown);
        KinematicState tgtSim = snapshotTarget();
        double obsVx = targetVel.x;
        double obsVz = targetVel.z;

        for (int t = 1; t <= 10; t++) {
            botSim.stepPhysics(1, 0, t == 1, true);
            tgtSim.stepTargetVelocity(obsVx, obsVz);
            double simDist = botSim.eyeToBoxDist(tgtSim);

            if (!botSim.onGround && botSim.fallDistance > 0.0f && simDist >= 1.95 && simDist <= 2.95 && botSim.cooldown >= 0.88f) {

                return !shouldKeepGroundedForOpening(eyeToBoxDist, attackCooldown);
            }

            if (botSim.onGround && t > 1) {
                break;
            }
        }

        return false;
    }

    private boolean shouldKeepGroundedForOpening(double eyeToBoxDist, float attackCooldown) {

        if (currentState != CombatState.NEUTRAL_OPENING
                || !isProtectedApproach()
                || mc.player.horizontalCollision || mc.player.isTouchingWater() || mc.player.isClimbing()
                || mc.player.isInSneakingPose() || target.isInSneakingPose()) {
            entryTiming.clearGroundedDecision();
            return false;
        }

        if (Math.max(Utils.getPing(mc.player), Utils.getPing(target)) >= HIGH_PING_THRESHOLD) {
            entryTiming.clearGroundedDecision();

            return canUseObservedGroundedApproach(attackCooldown);
        }

        int remainingTicks = entryTiming.groundedDecisionTicksRemaining();
        if (remainingTicks > 0) {
            return true;
        }
        if (!entryTiming.hasStableClosingSpeed()) {

            return canUseObservedGroundedApproach(attackCooldown);
        }

        KinematicState botSim = snapshotBot(attackCooldown);
        KinematicState tgtSim = snapshotTarget();
        int firstContactTick = -1;
        int firstCritTick = -1;
        for (int t = 1; t <= SwordEntryTiming.HORIZON_TICKS; t++) {

            boolean prepareCrit = !botSim.onGround && botSim.vy < 0.0 && botSim.cooldown >= 0.78f;
            int forward = prepareCrit && botSim.sprinting ? 0 : 1;
            botSim.stepPhysics(forward, 0, t == 1, !prepareCrit);
            tgtSim.stepTargetVelocity(targetVel.x, targetVel.z);

            if (firstContactTick < 0 && tgtSim.eyeToBoxDist(botSim) <= 3.0) firstContactTick = t;
            if (!botSim.onGround && !botSim.sprinting && botSim.fallDistance > 0.0f && botSim.vy < 0.0
                    && botSim.cooldown >= 0.86f && botSim.eyeToBoxDist(tgtSim) <= SAFE_ATTACK_REACH) {
                firstCritTick = t;
                break;
            }
            if (botSim.onGround && t > 1) break;
        }

        boolean keepGrounded = entryTiming.shouldKeepGrounded(firstContactTick, firstCritTick);
        if (keepGrounded) entryTiming.rememberGroundedDecision();
        return keepGrounded;
    }

    private boolean hasHitPriority() {
        return !tradeTracker.hasUnfavorableTrade(mc.player.age)
                && (target.hurtTime >= 4 || targetEstCooldown < 0.55f)
                && mc.player.hurtTime <= 2
                && ticksSinceLastConfirmedHit <= 6;
    }

    private boolean isAttackReady(double eyeToBoxDist, float attackCooldown) {
        if (mandatoryCounterPending && attackCooldown >= 0.86f) {
            return true;
        }
        if (didOpponentJumpReset() && mc.player.isOnGround() && mc.player.hurtTime == 0 && eyeToBoxDist > 2.30) {
            return attackCooldown >= 0.96f;
        }
        if (comboHitCounter == 0 && takenHitCounter == 0 && mc.player.isOnGround() && mc.player.hurtTime == 0
                && target.hurtTime == 0 && targetEstCooldown >= 0.85f
                && closingSpeed > 0.22 && eyeToBoxDist > 2.74) {
            return false;
        }
        if (comboHitCounter >= 1 && mc.player.isOnGround() && mc.player.hurtTime == 0) {
            if (eyeToBoxDist <= 2.36 && target.isOnGround()) {
                return attackCooldown >= 0.88f;
            }
            if (eyeToBoxDist >= 2.66 && closingSpeed < 0.02) {
                return attackCooldown >= Math.max(0.95f, nextDynamicCooldownThreshold);
            }
        }
        if (attackCooldown >= 1.00f) {
            return true;
        }
        if ((mc.player.hurtTime >= 6 || takenHitCounter >= 1 || targetEstCooldown >= 0.72f) && attackCooldown >= 0.88f) {
            return true;
        }
        return attackCooldown >= nextDynamicCooldownThreshold;
    }

    private double getEnemyCritRate() {
        return (enemyCritCount + 1.0) / (enemyTotalHitsTaken + 3.0);
    }

    private int getSneakSpamRate() {
        int toggles = 0;
        for (int i = 0; i < sneakHistory.length; i++) {
            int next = (i + 1) % sneakHistory.length;
            if (sneakHistory[i] != sneakHistory[next]) {
                toggles++;
            }
        }
        return toggles;
    }

    private boolean isHighPing(PlayerEntity enemy) {
        return Utils.getPing(enemy) >= HIGH_PING_THRESHOLD;
    }

    private boolean shouldHoldRisingSwingForPunishCrit(double eyeToBoxDist, float attackCooldown) {
        if (mc.player.isOnGround() || enemyDelayedAirSwing || shouldInterruptTradeNow()) {
            return false;
        }
        double vy = mc.player.getVelocity().y;
        float fallDist = (float) mc.player.fallDistance;

        if (vy < 0.0) {
            return false;
        }

        int latencyTicks = (int) Math.ceil(Math.max(Utils.getPing(mc.player), Utils.getPing(target)) / 50.0);
        int waitBudget = SwordCounterTiming.counterWaitBudget(mandatoryCounterPending,
                ticksSinceLastHitTaken, targetEstCooldown, latencyTicks);
        if (waitBudget >= 2 && fallDist == 0.0f && vy >= -0.08 && vy <= 0.42 && attackCooldown >= 0.78f) {
            KinematicState botSim = snapshotBot(attackCooldown);
            KinematicState tgtSim = snapshotTarget();
            for (int t = 1; t <= waitBudget; t++) {

                boolean prepareCrit = !botSim.onGround && botSim.vy < 0.0 && botSim.cooldown >= 0.78f;
                if (prepareCrit && botSim.eyeToBoxDist(tgtSim) > 3.05) break;
                int forward = prepareCrit && botSim.sprinting ? 0 : 1;
                botSim.stepPhysics(forward, 0, false, !prepareCrit);
                tgtSim.stepTargetVelocity(targetVel.x, targetVel.z);
                if (botSim.onGround) break;
                if (prepareCrit) {

                    double projectedDistance = botSim.eyeToBoxDist(tgtSim);
                    if (!botSim.sprinting && botSim.fallDistance > 0.0f && botSim.vy < 0.0
                            && botSim.cooldown >= 0.86f && projectedDistance <= 2.90) {
                        return true;
                    }
                    break;
                }
            }
        }

        if (mandatoryCounterPending) {
            return false;
        }

        if (fallDist == 0.0f && vy >= -0.08 && vy <= 0.17 && attackCooldown >= 0.78f) {
            KinematicState botSim = snapshotBot(attackCooldown);
            KinematicState tgtSim = snapshotTarget();
            for (int t = 1; t <= 4; t++) {
                botSim.stepPhysics(1, 0, false, true);
                tgtSim.stepTargetVelocity(targetVel.x, targetVel.z);
                if (botSim.fallDistance > 0.0f && !botSim.onGround) {
                    return botSim.eyeToBoxDist(tgtSim) <= 2.95;
                }
            }
        }
        return false;
    }

    private boolean shouldPreUnsprintForAirborneCrit(double eyeToBoxDist, float attackCooldown, boolean useFallingSprint, int ticksUntilLand) {
        if (mc.player.isOnGround() || useFallingSprint || shouldInterruptTradeNow()
                || !canPrepareAirborneCrit(ticksUntilLand, attackCooldown)) {
            return false;
        }
        double projectedDistNextTick = eyeToBoxDist - Math.max(-0.15, closingSpeed);
        if (projectedDistNextTick > 2.95 && currentState != CombatState.NO_KB_CRIT && currentState != CombatState.PUNISH_CRIT) {
            return false;
        }

        double vy = mc.player.getVelocity().y;
        float fallDist = (float) mc.player.fallDistance;
        boolean descendingOrPastApex = (fallDist > 0.0f) || (vy < 0.0);

        return descendingOrPastApex && mc.player.isSprinting();
    }

    private boolean canInitiateCrit(boolean inCrosshairRange, float attackCooldown, boolean simultaneousCritRace) {
        if (mc.player.isOnGround() || !inCrosshairRange) {
            return false;
        }
        boolean serverVerifiedFalling = (float) mc.player.fallDistance > 0.0f && mc.player.getVelocity().y < 0.0;
        float requiredCd = simultaneousCritRace ? 0.86f : 0.88f;
        return serverVerifiedFalling && attackCooldown >= requiredCd;
    }

    private boolean shouldWaitForEnemyLanding(double eyeToBoxDist) {
        if (target.isOnGround() || takenHitCounter >= 1 || mandatoryCounterPending) {
            ticksWaitingForLanding = 0;
            return false;
        }
        double heightAboveGround = target.getY() - estimatedGroundY;
        if ((comboHitCounter >= 1 || target.hurtTime > 0) && targetEstCooldown < 0.68f
                && targetVel.y < -0.04 && heightAboveGround > 0.22
                && eyeToBoxDist >= 2.15 && eyeToBoxDist <= 2.88
                && ticksWaitingForLanding < 3) {
            ticksWaitingForLanding++;
            return true;
        }
        if (currentState == CombatState.NEUTRAL_OPENING && mc.player.isOnGround()
                && targetVel.y < -0.05 && targetEstCooldown >= 0.70f
                && heightAboveGround <= 0.75
                && ticksWaitingForLanding < 2) {
            ticksWaitingForLanding++;
            return true;
        }
        return false;
    }

    private boolean handleStationaryTarget(double eyeToBoxDist, boolean inCrosshairRange, float attackCooldown) {
        if (targetStationaryTicks < 20 || eyeToBoxDist >= 2.95 || mc.player.hurtTime > 0 || takenHitCounter >= 1) {
            return false;
        }

        if (inCrosshairRange && attackCooldown >= nextDynamicCooldownThreshold) {
            triggerOptimalGroundedAttack(eyeToBoxDist);
            return true;
        }

        applyMovementWithSpacing(eyeToBoxDist, attackCooldown, new int[]{0, 0});
        return true;
    }

    private void applyMovementWithSpacing(double eyeToBoxDist, float attackCooldown, int[] strafe) {
        boolean inPostHitOrComboWindow = (comboHitCounter >= 1
                || currentState == CombatState.COMBO_HOLD
                || currentState == CombatState.DOUBLE_CRIT_FOLLOWUP
                || currentState == CombatState.HIGH_PING_CROWDING
                || ticksSinceLastConfirmedHit <= 10
                || target.hurtTime >= 2)
                && takenHitCounter == 0 && mc.player.hurtTime == 0;

        if (inPostHitOrComboWindow && attackCooldown < PRE_ATTACK_SPRINT_REENGAGE_COOLDOWN) {
            KinematicState botNext = snapshotBot(attackCooldown);
            KinematicState tgtNext = snapshotTarget();
            botNext.stepPhysics(1, 0, false, true);
            tgtNext.stepTargetVelocity(targetVel.x, targetVel.z);
            double nextDistIfSprinting = botNext.eyeToBoxDist(tgtNext);

            boolean crowdingOpponentFace = eyeToBoxDist < COMBO_TOO_CLOSE_DIST
                    || (nextDistIfSprinting < 2.34 && closingSpeed > 0.02)
                    || (eyeToBoxDist < COMBO_SWEET_SPOT_MIN && closingSpeed > 0.10);

            boolean movingApart = mc.player.isOnGround()
                    && Double.isFinite(closingSpeed) && closingSpeed < 0.0
                    && Double.isFinite(nextDistIfSprinting) && nextDistIfSprinting > eyeToBoxDist;
            if (crowdingOpponentFace && !movingApart) {
                applyInputs(0, 0, 0, 0, 0, 0, 0);
                return;
            }
        }

        applyInputs(1, 0, 0, 0, 0, 1, 0);
    }

    private void triggerOptimalGroundedAttack(double eyeToBoxDist) {
        if (!mc.player.isOnGround()) {
            applyInputs(1, 0, 0, 0, 0, 1, 0);
            return;
        }
        shieldMomentumDuringWTap = (comboHitCounter == 0 && target.hurtTime == 0
                && targetEstCooldown >= 0.68f && (closingSpeed > 0.05 || eyeToBoxDist <= 2.75));

        if (comboHitCounter >= 1 && eyeToBoxDist <= 2.32 && !mandatoryCounterPending) {
            currentWTapReleaseDuration = 3;
            startMicro(MicroRoutine.PAUSING_W_TAP);
        } else if ((comboHitCounter >= 1 && eyeToBoxDist <= 2.52 && !mandatoryCounterPending)
                || (eyeToBoxDist <= 2.44 && !mandatoryCounterPending && !shieldMomentumDuringWTap)) {
            currentWTapReleaseDuration = 2;
            startMicro(MicroRoutine.PAUSING_W_TAP);
        } else {
            currentWTapReleaseDuration = 1;
            startMicro(MicroRoutine.W_TAP);
        }
    }

    private boolean executeMandatoryCounterResponse(double eyeToBoxDist, boolean inCrosshairRange, float attackCooldown, boolean highPingMode) {
        if (!mandatoryCounterPending) {
            return false;
        }
        if (ticksSinceLastHitTaken > 12) {
            mandatoryCounterPending = false;
            autoWhiffEligibleThisExchange = false;
            return false;
        }

        if (!inCrosshairRange && tryExecuteLostInteractionAutoWhiff(eyeToBoxDist, false, attackCooldown)) {
            applyInputs(1, 0, 0, 0, 0, 1, 0);
            return true;
        }

        if (!mc.player.isOnGround()) {
            boolean isTrueFalling = (float) mc.player.fallDistance > 0.0f && mc.player.getVelocity().y < 0.0;

            if (mc.player.getVelocity().y < 0.0 && mc.player.isSprinting() && attackCooldown >= 0.78f && eyeToBoxDist <= 3.05
                    && !shouldInterruptTradeNow()) {
                int ticksUntilLand = predictTicksUntilCritLanding(attackCooldown);
                if (canPrepareAirborneCrit(ticksUntilLand, attackCooldown)) {

                    CombatState followUpState = (enemyNoKbCritDetected && eyeToBoxDist <= 2.55)
                            ? CombatState.DOUBLE_CRIT_FOLLOWUP
                            : CombatState.COMBO_HOLD;
                    startCritMicro(followUpState);
                    return true;
                }
            }
            if (inCrosshairRange && attackCooldown >= 0.86f) {
                if (!isTrueFalling && shouldHoldRisingSwingForPunishCrit(eyeToBoxDist, attackCooldown)) {
                    applyInputs(1, 0, 0, 0, 0, 1, 0);
                    return true;
                }
                mandatoryCounterPending = false;
                autoWhiffEligibleThisExchange = false;
                if (isTrueFalling) {
                    CombatState followUpState = (enemyNoKbCritDetected && eyeToBoxDist <= 2.55)
                            ? CombatState.DOUBLE_CRIT_FOLLOWUP
                            : CombatState.COMBO_HOLD;
                    startReadyAirborneAttack(followUpState, attackCooldown, highPingMode);
                } else {
                    startMicro(MicroRoutine.FALLING_SPRINT_HIT);
                    transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
                }
                return true;
            }
            return false;
        }

        if (inCrosshairRange && attackCooldown >= 0.86f) {
            mandatoryCounterPending = false;
            autoWhiffEligibleThisExchange = false;
            jumpResetSkippedForHitSelect = false;
            triggerOptimalGroundedAttack(eyeToBoxDist);
            transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
            return true;
        }

        if (jumpResetSkippedForHitSelect && currentState != CombatState.HIT_SELECT) {
            transitionTo(CombatState.HIT_SELECT);
        }
        return false;
    }

    private boolean isProtectedApproach() {
        return (hitTracker.getHitsDealt() == 0 && hitTracker.getHitsReceived() == 0)
                || entryTiming.hasReentryProtection();
    }

    private boolean canUseObservedGroundedApproach(float attackCooldown) {

        return attackCooldown >= 0.86f && target.hurtTime == 0 && Double.isFinite(closingSpeed)
                && closingSpeed > 0.12 && hasObservedAirborneOpeningTarget();
    }

    private void updateReentryProtection(double eyeToBoxDist) {
        if ((currentState != CombatState.NEUTRAL_OPENING && currentState != CombatState.NO_KB_CRIT)
                || mandatoryCounterPending || mc.player.hurtTime != 0 || target.hurtTime != 0
                || !Double.isFinite(eyeToBoxDist) || eyeToBoxDist < 0.0
                || !Double.isFinite(closingSpeed) || closingSpeed <= 0.0
                || !hasObservedAirborneOpeningTarget()
                || mc.player.horizontalCollision || mc.player.isTouchingWater() || mc.player.isClimbing()
                || mc.player.isInSneakingPose() || target.isInSneakingPose()) {
            entryTiming.clearReentryProtection();
            return;
        }
        if ((hitTracker.getHitsDealt() != 0 || hitTracker.getHitsReceived() != 0)
                && currentState == CombatState.NEUTRAL_OPENING && mc.player.isOnGround()
                && eyeToBoxDist >= 3.65 && eyeToBoxDist <= 5.50 && closingSpeed > 0.12) {
            entryTiming.protectReentry();
        }
    }

    private boolean hasObservedAirborneOpeningTarget() {

        return !target.isOnGround() && Double.isFinite(targetVel.y)
                && (targetVel.y > 0.05 || targetFallDistance > 0.03f
                || target.getY() - mc.player.getY() > 0.18);
    }

    private boolean tryOpeningContactDeflection(double eyeToBoxDist, boolean inCrosshairRange,
                                                float attackCooldown, boolean highPingMode) {
        if ((currentState != CombatState.NEUTRAL_OPENING && currentState != CombatState.NO_KB_CRIT)
                || !isProtectedApproach()
                || mandatoryCounterPending || mc.player.hurtTime != 0 || target.hurtTime != 0
                || !(attackCooldown >= 1.0f) || !inCrosshairRange || !mc.player.isSprinting()
                || !(eyeToBoxDist >= 0.0 && eyeToBoxDist <= SAFE_ATTACK_REACH)
                || mc.player.horizontalCollision || mc.player.isTouchingWater() || mc.player.isClimbing()
                || mc.player.isInSneakingPose() || target.isInSneakingPose()
                || !hasObservedAirborneOpeningTarget()) {
            return false;
        }

        if (mc.player.isOnGround()) {

            triggerOptimalGroundedAttack(eyeToBoxDist);
        } else if (mc.player.getVelocity().y >= 0.0 && mc.player.fallDistance == 0.0
                && targetVel.y < 0.0 && targetFallDistance > 0.03f) {

            startMicro(MicroRoutine.FALLING_SPRINT_HIT);
        } else {
            return false;
        }
        entryTiming.clearGroundedDecision();
        entryTiming.clearReentryProtection();
        transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
        return true;
    }

    private double targetApproachSpeed() {
        double dx = target.getX() - mc.player.getX();
        double dz = target.getZ() - mc.player.getZ();
        double distance = Math.max(0.001, Math.hypot(dx, dz));
        return -(targetVel.x * (dx / distance) + targetVel.z * (dz / distance));
    }

    private void stepFSM(double eyeToBoxDist, boolean inCrosshairRange, float attackCooldown, boolean highPingMode) {
        updateReentryProtection(eyeToBoxDist);
        if (tryOpeningContactDeflection(eyeToBoxDist, inCrosshairRange, attackCooldown, highPingMode)) {
            return;
        }

        if (executeMandatoryCounterResponse(eyeToBoxDist, inCrosshairRange, attackCooldown, highPingMode)) {
            return;
        }

        if (highPingMode && currentState == CombatState.COMBO_HOLD && !hasHitPriority()) {
            transitionTo(CombatState.HIGH_PING_CROWDING);
            return;
        }

        if (takenHitCounter >= 2 && currentState != CombatState.COMBO_ESCAPE) {
            transitionTo(CombatState.COMBO_ESCAPE);
        }

        if (currentState != CombatState.COMBO_ESCAPE && handleStationaryTarget(eyeToBoxDist, inCrosshairRange, attackCooldown)) {
            return;
        }

        if (!mc.player.isOnGround()) {
            if (shouldHoldRisingSwingForPunishCrit(eyeToBoxDist, attackCooldown)) {
                applyMovementWithSpacing(eyeToBoxDist, attackCooldown, new int[]{0, 0});
                return;
            }

            int ticksUntilLand = predictTicksUntilCritLanding(attackCooldown);

            boolean bothCrittingSimultaneously = !target.isOnGround()
                    && (targetFallDistance > 0.0f || target.getY() - mc.player.getY() > 0.18 || targetVel.y > 0.05)
                    && targetEstCooldown >= 0.65f;

            boolean isOpeningPeakCrit = (currentState == CombatState.NO_KB_CRIT && consecutiveCritsInTrade == 0);

            double targetApproachSpeedAir = targetApproachSpeed();

            boolean simultaneousMidTradeSprintCounter = bothCrittingSimultaneously
                    && consecutiveCritsInTrade >= 1
                    && mc.player.hurtTime > 0
                    && eyeToBoxDist <= 2.75;

            boolean resetInteractionToNeutral = ((comboHitCounter >= 3 || (hitTracker.hasDeficit() && eyeToBoxDist >= 2.65))
                    && !bothCrittingSimultaneously && !isOpeningPeakCrit && currentState != CombatState.PUNISH_CRIT)
                    || simultaneousMidTradeSprintCounter;

            boolean useFallingSprint = resetInteractionToNeutral;

            if (eyeToBoxDist > 2.96 && (closingSpeed <= 0.02 || targetApproachSpeedAir < 0.04)) {
                applyInputs(1, 0, 0, 0, 0, 1, 0);
            } else if (shouldPreUnsprintForAirborneCrit(eyeToBoxDist, attackCooldown, useFallingSprint, ticksUntilLand)) {
                startCritMicro(selectPostCritState(eyeToBoxDist));
                return;
            }

            if (canInitiateCrit(inCrosshairRange, attackCooldown, bothCrittingSimultaneously || isOpeningPeakCrit)) {
                if (useFallingSprint) {
                    startMicro(MicroRoutine.FALLING_SPRINT_HIT);
                    transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
                } else {
                    startReadyAirborneAttack(selectPostCritState(eyeToBoxDist), attackCooldown, highPingMode);
                }
                return;
            }

            if (inCrosshairRange && isAttackReady(eyeToBoxDist, attackCooldown)) {
                boolean isTrueFalling = (float) mc.player.fallDistance > 0.0f && mc.player.getVelocity().y < 0.0;
                if (isTrueFalling && !mc.player.isSprinting()) {
                    startCritMicro(didOpponentJumpReset() ? CombatState.CRIT_DEFLECTION : CombatState.COMBO_HOLD);
                    return;
                } else if (mc.player.isSprinting() && (isTrueFalling || ticksUntilLand <= 2)) {
                    startMicro(MicroRoutine.FALLING_SPRINT_HIT);
                    transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
                    return;
                }
            }
        }

        switch (currentState) {
            case NEUTRAL_OPENING -> {
                int[] strafe = new int[]{0, 0};

                if (shouldInitiateDescendingEntryJump(eyeToBoxDist, attackCooldown)) {
                    approachJumpCount++;
                    ticksSinceApproachJump = 0;
                    applyInputs(1, 0, 0, 0, 1, 1, 0);
                    transitionTo(CombatState.NO_KB_CRIT);
                    return;
                }

                if (inCrosshairRange && isAttackReady(eyeToBoxDist, attackCooldown)) {
                    if (shouldWaitForEnemyLanding(eyeToBoxDist)) {
                        applyMovementWithSpacing(eyeToBoxDist, attackCooldown, strafe);
                        return;
                    }
                    triggerOptimalGroundedAttack(eyeToBoxDist);
                    transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
                    return;
                }

                applyMovementWithSpacing(eyeToBoxDist, attackCooldown, strafe);

                if (mc.player.hurtTime >= 8) {
                    if (!mc.player.isOnGround() && eyeToBoxDist <= 2.95) {
                        transitionTo(CombatState.PUNISH_CRIT);
                    } else if (jumpResetSkippedForHitSelect && attackCooldown >= 0.78f) {
                        transitionTo(CombatState.HIT_SELECT);
                    } else if (enemyJustCritUs) {
                        transitionTo(enemyNoKbCritDetected ? CombatState.DOUBLE_CRIT_FOLLOWUP : CombatState.CRIT_DEFLECTION);
                    }
                }
            }

            case BAIT_AND_SPACE -> {
                transitionTo(CombatState.COMBO_HOLD);
            }

            case DOUBLE_CRIT_FOLLOWUP -> {
                double dxTgt = target.getX() - mc.player.getX();
                double dzTgt = target.getZ() - mc.player.getZ();
                double distTgt = Math.hypot(dxTgt, dzTgt);
                if (distTgt < 0.001) distTgt = 0.001;
                double tgtApproachSpeed = -(targetVel.x * (dxTgt / distTgt) + targetVel.z * (dzTgt / distTgt));

                if (enemyDelayedAirSwing && inCrosshairRange && attackCooldown >= 0.86f) {
                    triggerOptimalGroundedAttack(eyeToBoxDist);
                    transitionTo(CombatState.CRIT_DEFLECTION);
                    return;
                }

                boolean safeFromFallingSprintHit = target.isOnGround()
                        && targetVel.y >= -0.05
                        && target.hurtTime >= 4
                        && targetEstCooldown < 0.45f
                        && (!target.isSprinting() || tgtApproachSpeed <= 0.05);

                if (mc.player.isOnGround() && takenHitCounter == 0 && consecutiveCritsInTrade <= 1
                        && (safeFromFallingSprintHit || enemyNoKbCritDetected)
                        && attackCooldown >= 0.52f && attackCooldown <= 0.82f
                        && eyeToBoxDist >= 2.30 && eyeToBoxDist <= 2.85) {
                    enemyNoKbCritDetected = false;
                    applyInputs(1, 0, 0, 0, 1, 1, 0);
                    transitionTo(CombatState.PUNISH_CRIT);
                    return;
                }

                if (mc.player.isOnGround() && inCrosshairRange && isAttackReady(eyeToBoxDist, attackCooldown)) {
                    triggerOptimalGroundedAttack(eyeToBoxDist);
                    transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
                    return;
                }

                applyMovementWithSpacing(eyeToBoxDist, attackCooldown, new int[]{0, 0});
                if (ticksInState > 5 || eyeToBoxDist > 3.10 || eyeToBoxDist < 1.95) {
                    transitionTo(CombatState.COMBO_HOLD);
                }
            }

            case CRIT_DEFLECTION -> {
                applyMovementWithSpacing(eyeToBoxDist, attackCooldown, new int[]{0, 0});

                if (inCrosshairRange && isAttackReady(eyeToBoxDist, attackCooldown)) {
                    if (shouldWaitForEnemyLanding(eyeToBoxDist)) {
                        applyMovementWithSpacing(eyeToBoxDist, attackCooldown, new int[]{0, 0});
                        return;
                    }
                    triggerOptimalGroundedAttack(eyeToBoxDist);
                    transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
                    return;
                }

                if (ticksInState > 6 || eyeToBoxDist > 3.20) {
                    transitionTo(CombatState.COMBO_HOLD);
                }
            }

            case HIT_SELECT -> {
                if (eyeToBoxDist > 3.05 || attackCooldown < 0.65f) {
                    jumpResetSkippedForHitSelect = false;
                    transitionTo(eyeToBoxDist > 3.30 ? CombatState.NEUTRAL_OPENING : CombatState.COMBO_HOLD);
                    applyMovementWithSpacing(eyeToBoxDist, attackCooldown, new int[]{0, 0});
                    return;
                }

                applyMovementWithSpacing(eyeToBoxDist, attackCooldown, new int[]{0, 0});

                if (inCrosshairRange && isAttackReady(eyeToBoxDist, attackCooldown)) {
                    mandatoryCounterPending = false;
                    jumpResetSkippedForHitSelect = false;
                    triggerOptimalGroundedAttack(eyeToBoxDist);
                    transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
                    return;
                }

                if (mc.player.hurtTime >= 8 && !jumpResetSkippedForHitSelect) {
                    transitionTo(CombatState.PUNISH_CRIT);
                    return;
                }

                if (ticksInState > 4) {
                    transitionTo(CombatState.COMBO_HOLD);
                }
            }

            case PUNISH_CRIT -> {
                applyMovementWithSpacing(eyeToBoxDist, attackCooldown, new int[]{0, 0});

                if (!mc.player.isOnGround() && (float) mc.player.fallDistance > 0.0f && mc.player.getVelocity().y < 0.0) {
                    if (inCrosshairRange && attackCooldown >= 0.86f) {
                        CombatState postPunishState = didOpponentJumpReset()
                                ? CombatState.CRIT_DEFLECTION
                                : CombatState.COMBO_HOLD;
                        startReadyAirborneAttack(postPunishState, attackCooldown, highPingMode);
                        return;
                    }
                    if (!inCrosshairRange && tryExecuteLostInteractionAutoWhiff(eyeToBoxDist, false, attackCooldown)) {
                        return;
                    }
                }

                if (mc.player.isOnGround() && inCrosshairRange && isAttackReady(eyeToBoxDist, attackCooldown)) {
                    triggerOptimalGroundedAttack(eyeToBoxDist);
                    transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
                    return;
                }

                if (mc.player.isOnGround() && ticksInState > 2) {
                    transitionTo(eyeToBoxDist > 3.20 ? CombatState.NEUTRAL_OPENING : CombatState.COMBO_HOLD);
                }
            }

            case NO_KB_CRIT -> {
                applyMovementWithSpacing(eyeToBoxDist, attackCooldown, new int[]{0, 0});

                if (!mc.player.isOnGround() && mc.player.hurtTime >= 8) {
                    if (eyeToBoxDist <= 2.95) {
                        transitionTo(CombatState.PUNISH_CRIT);
                    } else {
                        if (!tryExecuteLostInteractionAutoWhiff(eyeToBoxDist, false, attackCooldown)) {
                            transitionTo(CombatState.NEUTRAL_OPENING);
                        }
                    }
                    return;
                }

                if (mc.player.isOnGround() && inCrosshairRange && isAttackReady(eyeToBoxDist, attackCooldown)) {
                    triggerOptimalGroundedAttack(eyeToBoxDist);
                    transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
                    return;
                }

                if (mc.player.isOnGround() && (ticksInState > 6 || eyeToBoxDist > 3.40)) {
                    transitionTo(CombatState.NEUTRAL_OPENING);
                }
            }

            case COMBO_HOLD, HIGH_PING_CROWDING -> {
                if (inCrosshairRange && isAttackReady(eyeToBoxDist, attackCooldown)) {
                    if (shouldWaitForEnemyLanding(eyeToBoxDist)) {
                        applyMovementWithSpacing(eyeToBoxDist, attackCooldown, new int[]{0, 0});
                        return;
                    }
                    triggerOptimalGroundedAttack(eyeToBoxDist);
                    return;
                }

                if (mc.player.hurtTime >= 8) {
                    transitionTo((jumpResetSkippedForHitSelect && attackCooldown >= 0.78f)
                            ? CombatState.HIT_SELECT
                            : CombatState.PUNISH_CRIT);
                    return;
                }

                if (shouldInitiateDescendingEntryJump(eyeToBoxDist, attackCooldown)) {
                    approachJumpCount++;
                    ticksSinceApproachJump = 0;
                    applyInputs(1, 0, 0, 0, 1, 1, 0);
                    transitionTo(CombatState.PUNISH_CRIT);
                    return;
                }

                if (mc.player.isOnGround() && takenHitCounter == 0
                        && (didOpponentJumpReset() || hasHitPriority() || tacticalStyle == STYLE_CRIT_PUNISHER || getEnemyCritRate() >= 0.15 || hitTracker.hasDeficit())
                        && (target.hurtTime >= 2 || targetEstCooldown < 0.60f)
                        && attackCooldown >= 0.56f && attackCooldown <= 0.78f
                        && eyeToBoxDist >= 2.48 && eyeToBoxDist <= 2.86) {
                    applyInputs(1, 0, 0, 0, 1, 1, 0);
                    transitionTo(CombatState.PUNISH_CRIT);
                    return;
                }

                KinematicState botNext = snapshotBot(attackCooldown);
                KinematicState tgtNext = snapshotTarget();
                botNext.stepPhysics(1, 0, false, true);
                tgtNext.stepPhysics(1, 0, false, target.isSprinting());
                double simulatedNextDist = botNext.eyeToBoxDist(tgtNext);

                if (ENABLE_SWORD_STUNS_CHECK(eyeToBoxDist, attackCooldown, inCrosshairRange, simulatedNextDist)) {
                    startMicro(MicroRoutine.SWORD_STUN_HIT);
                    return;
                }

                applyMovementWithSpacing(eyeToBoxDist, attackCooldown, new int[]{0, 0});

                if (eyeToBoxDist > 3.65) {
                    transitionTo(CombatState.NEUTRAL_OPENING);
                }
            }

            case COMBO_ESCAPE -> {
                applyInputs(1, 0, 0, 0, 0, 1, 0);

                if (inCrosshairRange && attackCooldown >= 0.86f) {
                    mandatoryCounterPending = false;
                    triggerOptimalGroundedAttack(eyeToBoxDist);
                    transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
                    return;
                }

                if (mc.player.hurtTime == 0 && attackCooldown >= 0.88f) {
                    takenHitCounter = 0;
                    transitionTo(CombatState.COMBO_HOLD);
                }
            }
        }
    }

    private boolean shouldInterruptTradeNow() {
        return tradeTracker.shouldInterrupt(mc.player.age, target.isOnGround(), targetVel.y);
    }

    private void considerTradePriorityInterrupt(boolean inCrosshairRange, float attackCooldown, boolean highPingMode) {
        if (!tradeTracker.shouldInterrupt(mc.player.age) || !inCrosshairRange || attackCooldown < 0.86f
                || (activeMicro != MicroRoutine.NONE && activeMicro != MicroRoutine.CRIT_HIT)) {
            return;
        }
        if (!shouldInterruptTradeNow()) {
            return;
        }
        pendingPostCritState = null;
        startMicro(MicroRoutine.FALLING_SPRINT_HIT);
        transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
    }

    private boolean ENABLE_SWORD_STUNS_CHECK(double eyeToBoxDist, float attackCooldown, boolean inCrosshairRange, double simulatedNextDist) {
        if (!inCrosshairRange || !prevLocalSprinting || attackCooldown < 0.78f || attackCooldown >= 0.89f) {
            return false;
        }
        boolean escapingComboRange = comboHitCounter >= 1 && eyeToBoxDist >= 2.82 && closingSpeed < -0.06 && simulatedNextDist > 2.95;
        boolean midTradeMomentumInterrupt = comboHitCounter >= 1 && didOpponentJumpReset() && eyeToBoxDist <= 2.65 && targetEstCooldown >= 0.65f;
        return escapingComboRange || midTradeMomentumInterrupt;
    }

    private void tickMicroRoutine(double eyeToBoxDist, boolean inCrosshairRange, float attackCooldown, boolean highPingMode) {
        switch (activeMicro) {
            case W_TAP, PAUSING_W_TAP, S_TAP, STRAFE_W_TAP, SWORD_STUN_HIT -> {
                if (microTick == 0) {
                    applyInputs(1, 0, 0, 0, 0, 1, 0);
                    if (!inCrosshairRange) {
                        activeMicro = MicroRoutine.NONE;
                        return;
                    }
                    if (executeAttack(false, true)) {
                        microTick = 1;
                    }
                } else if (microTick == 1) {
                    if (shieldMomentumDuringWTap && mc.player.hurtTime == 0 && target.hurtTime < 8
                            && targetEstCooldown >= 0.68f && eyeToBoxDist <= 2.65) {
                        applyInputs(1, 0, 0, 0, 0, 1, 0);
                        microTick = 2;
                        return;
                    }
                    shieldMomentumDuringWTap = false;
                    applyInputs(0, 0, 0, 0, 0, 0, 0);
                    boolean shouldPauseLonger = (activeMicro == MicroRoutine.PAUSING_W_TAP || currentWTapReleaseDuration > 1)
                            && mc.player.hurtTime < 8
                            && eyeToBoxDist <= 2.58;
                    microTick = shouldPauseLonger ? 2 : 4;
                } else if (microTick == 2) {
                    if (shieldMomentumDuringWTap) {
                        shieldMomentumDuringWTap = false;
                        applyInputs(0, 0, 0, 0, 0, 0, 0);
                        microTick = 4;
                        return;
                    }
                    applyInputs(0, 0, 0, 0, 0, 0, 0);
                    if (currentWTapReleaseDuration >= 3 && mc.player.hurtTime == 0 && eyeToBoxDist <= 2.32) {
                        microTick = 3;
                    } else {
                        microTick = 4;
                    }
                } else if (microTick == 3) {
                    applyInputs(0, 0, 0, 0, 0, 0, 0);
                    microTick = 4;
                } else {
                    applyInputs(1, 0, 0, 0, 0, 1, 0);
                    activeMicro = MicroRoutine.NONE;
                    microTick = 0;
                }
            }

            case CRIT_HIT -> {
                if (mc.player.isOnGround()) {
                    applyInputs(1, 0, 0, 0, 0, 1, 0);
                    if (inCrosshairRange && attackCooldown >= 0.88f) {
                        executeAttack(false, true);
                    }
                    activeMicro = MicroRoutine.NONE;
                    pendingPostCritState = null;
                    microTick = 0;
                    return;
                }

                boolean wasSprinting = mc.player.isSprinting();
                boolean isTrueFalling = (float) mc.player.fallDistance > 0.0f && mc.player.getVelocity().y < 0.0;

                applyInputs(1, 0, 0, 0, 0, 0, 0);

                if (isTrueFalling && !wasSprinting && inCrosshairRange && attackCooldown >= 0.86f) {
                    if (executeAttack(true, false)) {
                        completeCritTransition(eyeToBoxDist);
                        applyMovementWithSpacing(eyeToBoxDist, 0.08f, new int[]{0, 0});
                        activeMicro = MicroRoutine.NONE;
                        pendingPostCritState = null;
                        microTick = 0;
                        return;
                    }
                }

                microTick++;
                if (microTick > 3) {
                    applyMovementWithSpacing(eyeToBoxDist, attackCooldown, new int[]{0, 0});
                    activeMicro = MicroRoutine.NONE;
                    pendingPostCritState = null;
                    microTick = 0;
                }
            }

            case FALLING_SPRINT_HIT -> {
                if (microTick == 0) {
                    applyInputs(1, 0, 0, 0, 0, 1, 0);
                    if (!inCrosshairRange) {
                        activeMicro = MicroRoutine.NONE;
                        return;
                    }
                    if (executeAttack(false, true)) {
                        microTick = 1;
                    }
                } else if (microTick == 1) {
                    applyInputs(0, 0, 0, 0, 0, 0, 0);
                    microTick = 2;
                } else {
                    applyMovementWithSpacing(eyeToBoxDist, attackCooldown, new int[]{0, 0});
                    activeMicro = MicroRoutine.NONE;
                    microTick = 0;
                }
            }

            case CROUCH_DODGE -> {
                applyInputs(1, 0, 0, 0, 0, 1, 0);
                activeMicro = MicroRoutine.NONE;
                microTick = 0;
            }

            default -> {
                activeMicro = MicroRoutine.NONE;
                microTick = 0;
            }
        }
    }

    private void startMicro(MicroRoutine routine) {
        this.activeMicro = routine;
        this.microTick = 0;
    }

    private void startCritMicro(CombatState postCritState) {
        this.activeMicro = MicroRoutine.CRIT_HIT;
        this.pendingPostCritState = postCritState;
        this.microTick = 0;
    }

    private void startReadyAirborneAttack(CombatState postCritState, float attackCooldown, boolean highPingMode) {

        int ticksUntilLand = predictTicksUntilCritLanding(attackCooldown);
        double distanceAfterRelease = predictDistanceAfterSprintRelease();
        if (mc.player.isSprinting() && !SwordCounterTiming.canPrepareCrit(
                ticksUntilLand, attackCooldown, distanceAfterRelease, SAFE_ATTACK_REACH)) {
            pendingPostCritState = null;
            startMicro(MicroRoutine.FALLING_SPRINT_HIT);
            transitionTo(highPingMode ? CombatState.HIGH_PING_CROWDING : CombatState.COMBO_HOLD);
            return;
        }
        startCritMicro(postCritState);
    }

    private CombatState selectPostCritState(double eyeToBoxDist) {
        if (didOpponentJumpReset() || consecutiveEnemyJumpResets >= 2) {
            return CombatState.CRIT_DEFLECTION;
        }
        if (consecutiveCritsInTrade == 0 && (hasHitPriority() || enemyNoKbCritDetected)
                && eyeToBoxDist >= 2.45 && eyeToBoxDist <= 2.85) {
            return CombatState.DOUBLE_CRIT_FOLLOWUP;
        }
        return CombatState.COMBO_HOLD;
    }

    private void completeCritTransition(double eyeToBoxDist) {
        if (pendingPostCritState != null) {
            transitionTo(pendingPostCritState);
            pendingPostCritState = null;
        } else {
            transitionTo(CombatState.COMBO_HOLD);
        }
    }

    private void transitionTo(CombatState newState) {
        this.currentState = newState;
        this.ticksInState = 0;
        this.ticksWaitingForLanding = 0;
    }

    private boolean executeAttack(boolean isCritAttempt, boolean isSprintKbAttempt) {
        if (mc.player == null || mc.interactionManager == null || target == null
                || mc.currentScreen != null || mc.getOverlay() != null
                || !mc.isWindowFocused()) return false;
        if (!mc.player.isAlive() || mc.player.isSpectator() || mc.player.isRiding() || mc.player.hasVehicle()
                || mc.player.isUsingItem() || mc.player.isBlocking() || mc.interactionManager.isBreakingBlock()
                || ((MinecraftClientAccessor) mc).getAttackCooldown() > 0) return false;
        if (silentAim.getValue() && silentAimActive && !SilentRot.isAvailableTo(this)) return false;
        if (!isCrosshairInRange(target)) return false;
        if (!AntibanbyDaduncs.canAttackNow() || AntibanbyDaduncs.isAttackSent() || AntibanbyDaduncs.isMovementSent() || AntibanbyDaduncs.isSlotPending()) {
            return false;
        }

        boolean isLocallySprinting = mc.player.isSprinting();

        boolean canCritNow = !mc.player.isOnGround()
                && (float) mc.player.fallDistance > 0.0f
                && mc.player.getVelocity().y < 0.0 && !isLocallySprinting;
        if ((isCritAttempt && !canCritNow) || (isSprintKbAttempt && !isLocallySprinting)) {
            return false;
        }

        executingBotAttack = true;
        float prevYaw = mc.player.getYaw();
        float prevPitch = mc.player.getPitch();
        boolean isSilent = silentAim.getValue() && silentAimActive;
        if (isSilent) {
            mc.player.setYaw(currentSilentYaw);
            mc.player.setPitch(currentSilentPitch);
        }
        boolean attackSent;
        try {
            mc.interactionManager.attackEntity(mc.player, target);
            attackSent = AntibanbyDaduncs.isAttackSent();
            if (attackSent) {
                mc.player.swingHand(Hand.MAIN_HAND);
            }
        } finally {
            if (isSilent) {
                mc.player.setYaw(prevYaw);
                mc.player.setPitch(prevPitch);
            }
            executingBotAttack = false;
        }
        if (!attackSent) {
            return false;
        }

        latchedAttackWasCrit = canCritNow;
        latchedAttackWasSprintKb = isLocallySprinting && !latchedAttackWasCrit;
        pendingAttackConfirmation = true;
        mandatoryCounterPending = false;
        autoWhiffEligibleThisExchange = false;
        rollNextDynamicCooldownThreshold();

        ticksSinceAttackAttempt = 0;
        if (latchedAttackWasSprintKb && tradeTracker.shouldInterrupt(mc.player.age)) {
            tradeTracker.recordInterruptAttempt(mc.player.age, target.isOnGround(), targetVel.y);
        }
        return true;
    }

    private void applyInputs(int w, int s, int a, int d, int jump, int sprint, int sneak) {
        if (mc.options == null || mc.player == null) return;
        if (mc.currentScreen != null || mc.getOverlay() != null
                || !mc.isWindowFocused()) {
            unpressAllForScreen();
            return;
        }

        boolean canVanillaSprint = (w == 1 && s == 0 && sneak == 0 && !mc.player.isUsingItem() && !mc.player.isBlocking());
        int effectiveSprint = (sprint == 1 && canVanillaSprint) ? 1 : 0;
        int effectiveW = (effectiveSprint == 0 && mc.player.isSprinting() && w == 1) ? 0 : w;

        mc.options.forwardKey.setPressed(effectiveW == 1);
        mc.options.backKey.setPressed(s == 1);
        mc.options.leftKey.setPressed(a == 1);
        mc.options.rightKey.setPressed(d == 1);
        mc.options.jumpKey.setPressed(jump == 1);
        ((IKeyBinding) mc.options.sneakKey).setRawPressed(sneak == 1);

        ((IKeyBinding) mc.options.attackKey).setRawPressed(false);
        ((IKeyBinding) mc.options.useKey).setRawPressed(false);

        if (effectiveSprint == 1) {
            Sprint.suppressed = false;
            ((IKeyBinding) mc.options.sprintKey).setRawPressed(true);
        } else {
            Sprint.suppressed = true;
            ((IKeyBinding) mc.options.sprintKey).setRawPressed(false);
        }
    }

    private void drainPhysicalClickQueues() {
        if (mc.options == null) return;
        while (mc.options.attackKey.wasPressed()) {
        }
        while (mc.options.useKey.wasPressed()) {
        }
        while (mc.options.pickItemKey.wasPressed()) {
        }
    }

    private void unpressAllForScreen() {
        boolean wasLocking = lockingUserInputs;
        lockingUserInputs = false;

        Sprint.suppressed = false;
        if (silentAimActive) {
            boolean canFreezeSilent = mc.player != null && mc.world != null
                    && mc.player.isAlive() && !mc.player.isDead()
                    && !mc.player.isSpectator() && !mc.player.hasVehicle();
            if (canFreezeSilent && SilentRot.isOwnedBy(this)) {
                SilentRot.set(currentSilentYaw, currentSilentPitch, this);
            } else {
                silentAimActive = false;
                SilentRot.stop(this);
            }
        }
        if (!wasLocking || mc.options == null) return;

        pendingToggleRestore = true;
        mc.options.forwardKey.setPressed(false);
        mc.options.backKey.setPressed(false);
        mc.options.leftKey.setPressed(false);
        mc.options.rightKey.setPressed(false);
        mc.options.jumpKey.setPressed(false);
        ((IKeyBinding) mc.options.sprintKey).setRawPressed(false);
        ((IKeyBinding) mc.options.sneakKey).setRawPressed(false);
        ((IKeyBinding) mc.options.attackKey).setRawPressed(false);
        ((IKeyBinding) mc.options.useKey).setRawPressed(false);
    }

    private void restoreSavedToggles() {
        if (mc.options == null) return;
        if (mc.options.getSprintToggled().getValue()) {
            ((IKeyBinding) mc.options.sprintKey).setRawPressed(savedToggleSprint);
        } else {
            ((IKeyBinding) mc.options.sprintKey).resetPressed();
        }
        if (mc.options.getSneakToggled().getValue()) {
            ((IKeyBinding) mc.options.sneakKey).setRawPressed(savedToggleSneak);
        } else {
            ((IKeyBinding) mc.options.sneakKey).resetPressed();
        }
    }

    private void releaseControlToUser() {
        Sprint.suppressed = false;
        if (!lockingUserInputs) {
            if (pendingToggleRestore && mc.currentScreen == null && mc.getOverlay() == null && mc.options != null) {
                restoreSavedToggles();
                pendingToggleRestore = false;
            }
            return;
        }
        if (mc.currentScreen != null || mc.getOverlay() != null) {
            unpressAllForScreen();
            return;
        }
        lockingUserInputs = false;
        pendingToggleRestore = false;

        if (mc.options == null) return;

        ((IKeyBinding) mc.options.forwardKey).resetPressed();
        ((IKeyBinding) mc.options.backKey).resetPressed();
        ((IKeyBinding) mc.options.leftKey).resetPressed();
        ((IKeyBinding) mc.options.rightKey).resetPressed();
        ((IKeyBinding) mc.options.jumpKey).resetPressed();
        restoreSavedToggles();
        ((IKeyBinding) mc.options.attackKey).resetPressed();
        ((IKeyBinding) mc.options.useKey).resetPressed();
    }

    private boolean isTargetDefeated(PlayerEntity player) {
        if (player == null) return true;
        if (!player.isAlive() || player.isDead() || player.getHealth() <= 0.0f || player.isSpectator() || player.isRemoved()) {
            return true;
        }
        if (mc.world != null && !mc.world.getPlayers().contains(player)) {
            return true;
        }
        if (hasDeathCorpseEntitySpawned(player)) {
            return true;
        }
        return false;
    }

    private boolean isDeathCorpse(PlayerEntity entity) {
        if (entity == null || mc.world == null) return false;
        String nameLower = entity.getName().getString().toLowerCase(Locale.ROOT);
        if (!nameLower.startsWith("death") || nameLower.length() <= 5) {
            return false;
        }
        String potentialVictim = nameLower.substring(5);
        if (mc.player != null && mc.player.getName().getString().toLowerCase(Locale.ROOT).equals(potentialVictim)) {
            return true;
        }
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (p != entity && p.getName().getString().toLowerCase(Locale.ROOT).equals(potentialVictim)) {
                return true;
            }
        }
        return false;
    }

    private boolean isBot(PlayerEntity player) {
        if (player == null || player == mc.player) return true;

        if (mc.getNetworkHandler() != null) {
            PlayerListEntry entry = mc.getNetworkHandler().getPlayerListEntry(player.getUuid());
            if (entry == null) {
                return true;
            }
        }

        UUID uuid = player.getUuid();
        if (uuid != null && uuid.version() == 2) {
            return true;
        }

        String name = player.getName().getString();
        String nameLower = name.toLowerCase(Locale.ROOT);
        if (nameLower.contains("cit-") || nameLower.startsWith("npc-")) {
            return true;
        }

        if (isDeathCorpse(player)) {
            return true;
        }

        try {
            if (player.getAttributes() != null && player.getAttributes().hasAttribute(EntityAttributes.SCALE)) {
                if (player.getAttributeValue(EntityAttributes.SCALE) <= 0.4) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }

        return false;
    }

    private boolean isValidCombatTarget(PlayerEntity player) {
        if (player == null || player == mc.player) return false;
        if (isTargetDefeated(player)) return false;
        if (player.isCreative()) return false;
        if (System.INSTANCE.getFriendManager().isFriend(player)) return false;

        return !antiBot.getValue() || !isBot(player);
    }

    private PlayerEntity findTarget() {
        if (mc.world == null || mc.player == null) return null;

        if (target != null && !isTargetDefeated(target) && isValidCombatTarget(target)) {
            double currentDist = mc.player.distanceTo(target);
            if (currentDist <= KEEP_TARGET_RANGE) {
                return target;
            }
        }

        PlayerEntity closest = null;
        double minDist = TARGET_RANGE;

        for (PlayerEntity player : mc.world.getPlayers()) {
            if (!isValidCombatTarget(player)) continue;

            double dist = mc.player.distanceTo(player);
            if (dist < minDist) {
                minDist = dist;
                closest = player;
            }
        }

        return closest;
    }

    @Override
    public void onAttack(AttackEvent event) {
        if ((lockingUserInputs && !executingBotAttack) || AntibanbyDaduncs.isAttackSent()) {
            event.cancel();
        }
    }

    private static String join(List<String> names) {
        if (names.size() == 1) return names.get(0);
        return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
    }

    public CombatState getCurrentState() {
        return currentState;
    }

    public MicroRoutine getActiveMicro() {
        return activeMicro;
    }

    public ExchangeStatus getExchangeStatus(UUID opponentUuid) {
        if (!isEnabled() || mc.player == null || mc.world == null || mc.player.isDead()
                || target == null || target.isRemoved() || target.isDead()
                || !target.getUuid().equals(opponentUuid) || hitTracker.getRecentHitCount() == 0) {
            return ExchangeStatus.UNKNOWN;
        }
        int scoreBalance = hitTracker.getScoreBalance();
        if (scoreBalance < 0) return ExchangeStatus.LOSING;
        if (scoreBalance > 0) return ExchangeStatus.WINNING;
        return ExchangeStatus.EVEN;
    }
}
