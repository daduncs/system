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
import dlindustries.uk.daduncs.event.events.PacketReceiveListener;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.managers.FriendManager;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.utils.DamageUtils;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.InventoryUtils;
import dlindustries.uk.daduncs.utils.Utils;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.network.packet.s2c.play.EntityDamageS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.HealthUpdateS2CPacket;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.attribute.EnvironmentAttributes;

import java.util.ArrayList;
import java.util.List;

public final class AutoDoubleHand extends Module implements TickListener, PacketReceiveListener {
	private static final long IFRAME_DURATION_MS = 500L;
	private static final long ONE_TICK_MS = 50L;
	private static final double CRYSTAL_REACH_SQ = 3.0 * 3.0;
	private static final double ANCHOR_REACH_SQ = 4.5 * 4.5;
	private static final int ANCHOR_SCAN_RADIUS = 7;
	private static final double CRYSTAL_SCAN_RADIUS = 12.0;
	private static final double MAX_ENEMY_TICK_STEP_SQ = 1.0 * 1.0;

	private final bool includeAnchors = new bool(EncryptedString.of("Include Anchors"), true)
			.setDescription(EncryptedString.of("Detect fatal charged respawn anchors when an enemy is in reach"));
	private final bool persistent = new bool(EncryptedString.of("Persistent"), false)
			.setDescription(EncryptedString.of("Keep switching back to totem while fatal danger remains"));
	private final bool stopOnCrystal = new bool(EncryptedString.of("Stop On Crystal"), true)
			.setDescription(EncryptedString.of("Pauses while Auto Crystal is running"));
	private final bool checkShield = new bool(EncryptedString.of("Check Shield"), true)
			.setDescription(EncryptedString.of("Pauses while blocking with a shield"));
	private final bool ignoreFlying = new bool(EncryptedString.of("Ignore Flying"), true)
			.setDescription(EncryptedString.of("Pauses while flying/gliding and for 0.5s after landing"));

	private boolean wasFlying;
	private int postFlyingDelayTicks;
	private boolean triggeredForCurrentDanger;

	private long iFrameStartMs;
	private float lastRawDamageTaken;
	private DamageSource lastDamageSource;
	private Vec3d lastDamageSourcePos;
	private int lastDamageDirectId = -1;
	private boolean pendingDamageEstimation;
	private float preHitEffectiveHp;
	private float lastTrackedEffectiveHp;
	private long lastPopMs;
	private int lastPlayerAge = -1;

	public AutoDoubleHand() {
		super(EncryptedString.of("Auto Double Hand"),
				EncryptedString.of("Switches to a hotbar totem as late as possible before a fatal explosion"),
				-1,
				Category.CRYSTAL);
		addSettings(includeAnchors, persistent, stopOnCrystal, checkShield, ignoreFlying);
	}

	@Override
	public void onEnable() {
		resetState();
		eventManager.add(TickListener.class, this);
		eventManager.add(PacketReceiveListener.class, this);
		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(TickListener.class, this);
		eventManager.remove(PacketReceiveListener.class, this);
		resetState();
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		resetState();
	}

	private void resetState() {
		wasFlying = false;
		postFlyingDelayTicks = 0;
		triggeredForCurrentDanger = false;
		clearIFrameState();
		lastTrackedEffectiveHp = 0f;
		preHitEffectiveHp = 0f;
		lastPopMs = 0L;
		lastPlayerAge = -1;
	}

	private void clearIFrameState() {
		iFrameStartMs = 0L;
		lastRawDamageTaken = 0f;
		lastDamageSource = null;
		lastDamageSourcePos = null;
		lastDamageDirectId = -1;
		pendingDamageEstimation = false;
	}

	@Override
	public void onPacketReceive(PacketReceiveEvent event) {
		if (event.packet instanceof EntityDamageS2CPacket packet) {
			final long packetMs = java.lang.System.currentTimeMillis();
			mc.execute(() -> handleEntityDamage(packet, packetMs));
		} else if (event.packet instanceof EntityStatusS2CPacket packet && packet.getStatus() == 35) {
			final long packetMs = java.lang.System.currentTimeMillis();
			mc.execute(() -> handleTotemPop(packet, packetMs));
		} else if (event.packet instanceof HealthUpdateS2CPacket) {
			mc.execute(this::finishPendingDamageEstimation);
		}
	}

	private void handleEntityDamage(EntityDamageS2CPacket packet, long packetMs) {
		if (mc.player == null || mc.world == null) return;
		if (packet.entityId() != mc.player.getId()) return;

		float currentHp = effectiveHp();
		preHitEffectiveHp = Math.max(lastTrackedEffectiveHp, currentHp);
		iFrameStartMs = packetMs;
		lastDamageSource = packet.createDamageSource(mc.world);
		lastDamageSourcePos = packet.sourcePosition().orElse(null);
		lastDamageDirectId = packet.sourceDirectId();
		lastRawDamageTaken = 0f;
		pendingDamageEstimation = true;
	}

	private void handleTotemPop(EntityStatusS2CPacket packet, long packetMs) {
		if (mc.player == null || mc.world == null) return;
		if (packet.getEntity(mc.world) != mc.player) return;

		triggeredForCurrentDanger = false;
		lastPopMs = packetMs;

		boolean pairedWithFreshDamageTick = iFrameStartMs > 0L && (packetMs - iFrameStartMs) <= 60L;
		if (pairedWithFreshDamageTick && lastDamageSource != null) {
			float minRaw = DamageUtils.estimateRawFromPostDamage(preHitEffectiveHp, mc.player, lastDamageSource);
			float estimatedRaw = minRaw;

			if (lastDamageSource.isIn(DamageTypeTags.IS_EXPLOSION) && lastDamageSourcePos != null) {
				if (lastDamageSource.isOf(DamageTypes.BAD_RESPAWN_POINT)) {
					float anchorRaw = DamageUtils.rawAnchorDamage(mc.player, mc.player.getEntityPos(),
							mc.player.getBoundingBox(), lastDamageSourcePos);
					estimatedRaw = Math.max(minRaw, anchorRaw);
				} else {
					Entity direct = lastDamageDirectId >= 0 ? mc.world.getEntityById(lastDamageDirectId) : null;
					if (direct == null || direct instanceof EndCrystalEntity) {
						float crystalRaw = DamageUtils.rawCrystalDamage(mc.player, mc.player.getEntityPos(),
								mc.player.getBoundingBox(), lastDamageSourcePos);
						estimatedRaw = Math.max(minRaw, crystalRaw);
					}
				}
			}

			lastRawDamageTaken = estimatedRaw;
			pendingDamageEstimation = false;
		} else if (iFrameStartMs > 0L && (packetMs - iFrameStartMs) < IFRAME_DURATION_MS) {

			DamageSource explosionSource = mc.world.getDamageSources().explosion(null);
			float hpBeforePop = Math.max(lastTrackedEffectiveHp, 1f);
			float minDeltaRaw = DamageUtils.estimateRawFromPostDamage(hpBeforePop, mc.player, explosionSource);
			lastRawDamageTaken += minDeltaRaw;
			pendingDamageEstimation = false;
		}

		lastTrackedEffectiveHp = Math.max(effectiveHp(), 9.0f);
	}

	private void finishPendingDamageEstimation() {
		if (!pendingDamageEstimation || mc.player == null || lastDamageSource == null) return;

		float currentHp = effectiveHp();
		float drop = preHitEffectiveHp - currentHp;
		if (drop > 0.01f) {
			lastRawDamageTaken = DamageUtils.estimateRawFromPostDamage(drop, mc.player, lastDamageSource);
			pendingDamageEstimation = false;
			lastTrackedEffectiveHp = currentHp;
		}
	}

	@Override
	public void onTick() {
		if (mc.player == null || mc.world == null) {
			resetState();
			return;
		}

		if (lastPlayerAge != -1 && mc.player.age < lastPlayerAge) {
			resetState();
		}
		lastPlayerAge = mc.player.age;

		finishPendingDamageEstimation();
		float currentHp = effectiveHp();
		lastTrackedEffectiveHp = currentHp;

		if (mc.player.isCreative() || mc.player.isSpectator() || !mc.player.isAlive() || mc.player.isDead()) {
			triggeredForCurrentDanger = false;
			return;
		}

		if (mc.interactionManager == null || mc.currentScreen != null || mc.getOverlay() != null || !mc.isWindowFocused()) {
			return;
		}

		if (UtilitySwapper.isSwapping) {
			return;
		}

		if (ignoreFlying.getValue()) {
			boolean isFlying = mc.player.getAbilities().flying || mc.player.isGliding();
			if (isFlying) {
				wasFlying = true;
				postFlyingDelayTicks = 10;
				triggeredForCurrentDanger = false;
				return;
			}
			if (wasFlying) {
				if (postFlyingDelayTicks > 0) {
					postFlyingDelayTicks--;
					triggeredForCurrentDanger = false;
					return;
				}
				wasFlying = false;
			}
		}

		if (checkShield.getValue() && mc.player.isBlocking()) {
			return;
		}

		if (stopOnCrystal.getValue() && System.INSTANCE != null && System.INSTANCE.getModuleManager() != null) {
			AutoCrystal autoCrystal = System.INSTANCE.getModuleManager().getModule(AutoCrystal.class);
			if (autoCrystal != null && autoCrystal.crystalling) {
				return;
			}
		}

		long now = java.lang.System.currentTimeMillis();
		float evalHp = (lastPopMs > 0L && (now - lastPopMs) <= 100L) ? Math.min(currentHp, 9.0f) : currentHp;
		long remainingIFrameMs = computeRemainingIFrameMs(now);
		long pingMs = Math.max(0L, Utils.getPing(mc.player));

		boolean iFrameExpiringOrInactive = isIFrameExpiringOrInactive(remainingIFrameMs, pingMs);

		boolean actionableFatal = hasActionableFatalThreat(evalHp, iFrameExpiringOrInactive);
		if (!actionableFatal) {
			triggeredForCurrentDanger = false;
			return;
		}

		if (mc.player.getMainHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
			triggeredForCurrentDanger = true;
			return;
		}

		if (triggeredForCurrentDanger && !persistent.getValue()) {
			return;
		}

		if (AntibanbyDaduncs.isSlotPending() || AntibanbyDaduncs.isSlotSent()
				|| AntibanbyDaduncs.isActionSent() || !AntibanbyDaduncs.canSwapSlotNow()) {
			return;
		}

		if (InventoryUtils.selectItemFromHotbar(Items.TOTEM_OF_UNDYING)
				&& !AntibanbyDaduncs.isSlotPending()
				&& mc.player.getMainHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
			triggeredForCurrentDanger = true;
		}
	}

	public static boolean isIFrameExpiringOrInactive(long remainingIFrameMs, long pingMs) {
		return remainingIFrameMs <= Math.max(0L, pingMs) + ONE_TICK_MS;
	}

	public static boolean isReachable(Vec3d eyeNow, Vec3d eyeNext, Box targetBox, double reachBlocks) {
		double reachSq = reachBlocks * reachBlocks;
		return targetBox.squaredMagnitude(eyeNow) <= reachSq
				|| targetBox.squaredMagnitude(eyeNext) <= reachSq;
	}

	private long computeRemainingIFrameMs(long now) {
		if (iFrameStartMs == 0L) {
			if (mc.player.timeUntilRegen > 10) {
				return (mc.player.timeUntilRegen - 10L) * ONE_TICK_MS;
			}
			return 0L;
		}

		long elapsed = now - iFrameStartMs;
		if (elapsed < 0L || elapsed >= IFRAME_DURATION_MS) {
			clearIFrameState();
			return 0L;
		}

		if (elapsed > 100L && mc.player.hurtTime == 0 && mc.player.timeUntilRegen <= 10) {
			clearIFrameState();
			return 0L;
		}

		return IFRAME_DURATION_MS - elapsed;
	}

	private boolean hasActionableFatalThreat(float currentHp, boolean iFrameExpiringOrInactive) {
		List<EnemyReachState> enemies = collectEnemies();
		if (enemies.isEmpty()) {
			return false;
		}

		Vec3d posNow = mc.player.getEntityPos();
		Box boxNow = mc.player.getBoundingBox();
		Vec3d vel = mc.player.getVelocity();
		double vy = (mc.player.isOnGround() && vel.y < 0.0) ? 0.0 : vel.y;
		Vec3d step = new Vec3d(vel.x, vy, vel.z);
		boolean checkNextTickPos = step.lengthSquared() > 1e-6;
		Vec3d posNext = checkNextTickPos ? posNow.add(step) : posNow;
		Box boxNext = checkNextTickPos ? boxNow.offset(step) : boxNow;

		Box crystalSearchBox = new Box(
				posNow.x - CRYSTAL_SCAN_RADIUS, posNow.y - CRYSTAL_SCAN_RADIUS, posNow.z - CRYSTAL_SCAN_RADIUS,
				posNow.x + CRYSTAL_SCAN_RADIUS, posNow.y + CRYSTAL_SCAN_RADIUS, posNow.z + CRYSTAL_SCAN_RADIUS
		);
		List<EndCrystalEntity> crystals = mc.world.getEntitiesByClass(EndCrystalEntity.class, crystalSearchBox, Entity::isAlive);
		if (!crystals.isEmpty()) {
			DamageSource crystalSource = mc.world.getDamageSources().explosion(null);
			for (EndCrystalEntity crystal : crystals) {
				if (!canAnyEnemyReach(enemies, crystal.getBoundingBox(), CRYSTAL_REACH_SQ)) {
					continue;
				}

				Vec3d crystalPos = crystal.getEntityPos();
				float raw = DamageUtils.rawCrystalDamage(mc.player, posNow, boxNow, crystalPos);
				if (checkNextTickPos) {
					raw = Math.max(raw, DamageUtils.rawCrystalDamage(mc.player, posNext, boxNext, crystalPos));
				}

				if (isFatalRaw(raw, currentHp, crystalSource, iFrameExpiringOrInactive)) {
					return true;
				}
			}
		}

		if (includeAnchors.getValue() && anchorsExplodeHere() && hasEnemyNearPlayer(enemies, posNow, ANCHOR_SCAN_RADIUS + 5.5)) {
			BlockPos center = mc.player.getBlockPos();
			BlockPos.Mutable mutable = new BlockPos.Mutable();

			for (int dx = -ANCHOR_SCAN_RADIUS; dx <= ANCHOR_SCAN_RADIUS; dx++) {
				for (int dy = -ANCHOR_SCAN_RADIUS; dy <= ANCHOR_SCAN_RADIUS; dy++) {
					for (int dz = -ANCHOR_SCAN_RADIUS; dz <= ANCHOR_SCAN_RADIUS; dz++) {
						mutable.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
						BlockState state = mc.world.getBlockState(mutable);
						if (!state.isOf(Blocks.RESPAWN_ANCHOR) || state.get(RespawnAnchorBlock.CHARGES) <= 0) {
							continue;
						}

						Box anchorBox = new Box(mutable);
						if (!canAnyEnemyReach(enemies, anchorBox, ANCHOR_REACH_SQ)) {
							continue;
						}

						Vec3d anchorCenter = Vec3d.ofCenter(mutable);
						DamageSource anchorSource = mc.world.getDamageSources().badRespawnPoint(anchorCenter);
						float raw = DamageUtils.rawAnchorDamage(mc.player, posNow, boxNow, anchorCenter);
						if (checkNextTickPos) {
							raw = Math.max(raw, DamageUtils.rawAnchorDamage(mc.player, posNext, boxNext, anchorCenter));
						}

						if (isFatalRaw(raw, currentHp, anchorSource, iFrameExpiringOrInactive)) {
							return true;
						}
					}
				}
			}
		}

		return false;
	}

	private boolean isFatalRaw(float rawDamage, float currentHp, DamageSource source, boolean iFrameExpiringOrInactive) {
		if (rawDamage <= 0f) return false;

		if (iFrameExpiringOrInactive) {
			float fullDamage = DamageUtils.applyArmorAndEffects(rawDamage, mc.player, source);
			return fullDamage >= currentHp;
		}

		float deltaDamage = DamageUtils.applyDeltaDamage(rawDamage, lastRawDamageTaken, mc.player, source);
		return deltaDamage >= currentHp;
	}

	private boolean anchorsExplodeHere() {
		Boolean works = mc.world.getEnvironmentAttributes()
				.getAttributeValue(EnvironmentAttributes.RESPAWN_ANCHOR_WORKS_GAMEPLAY, mc.player.getBlockPos());
		return works == null || !works;
	}

	private List<EnemyReachState> collectEnemies() {
		FriendManager friendManager = System.INSTANCE != null ? System.INSTANCE.getFriendManager() : null;
		List<EnemyReachState> result = new ArrayList<>();

		for (PlayerEntity player : mc.world.getPlayers()) {
			if (player == mc.player || !player.isAlive() || player.isSpectator()) continue;
			if (friendManager != null && friendManager.isFriend(player)) continue;

			Vec3d eyeNow = player.getEyePos();
			Vec3d delta = new Vec3d(
					player.getX() - player.lastX,
					player.getY() - player.lastY,
					player.getZ() - player.lastZ
			);
			Vec3d eyeNext = (delta.lengthSquared() > 1e-6 && delta.lengthSquared() <= MAX_ENEMY_TICK_STEP_SQ)
					? eyeNow.add(delta)
					: eyeNow;

			result.add(new EnemyReachState(eyeNow, eyeNext));
		}

		return result;
	}

	private boolean hasEnemyNearPlayer(List<EnemyReachState> enemies, Vec3d playerPos, double maxDist) {
		double maxDistSq = maxDist * maxDist;
		for (EnemyReachState enemy : enemies) {
			if (enemy.eyeNow.squaredDistanceTo(playerPos) <= maxDistSq
					|| enemy.eyeNext.squaredDistanceTo(playerPos) <= maxDistSq) {
				return true;
			}
		}
		return false;
	}

	private boolean canAnyEnemyReach(List<EnemyReachState> enemies, Box targetBox, double reachSq) {
		for (EnemyReachState enemy : enemies) {
			if (targetBox.squaredMagnitude(enemy.eyeNow) <= reachSq
					|| targetBox.squaredMagnitude(enemy.eyeNext) <= reachSq) {
				return true;
			}
		}
		return false;
	}

	private float effectiveHp() {
		return mc.player.getHealth() + mc.player.getAbsorptionAmount();
	}

	private record EnemyReachState(Vec3d eyeNow, Vec3d eyeNext) {}
}
