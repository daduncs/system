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

package dlindustries.uk.daduncs.utils;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.DamageUtil;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.*;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.GameMode;
import net.minecraft.world.Heightmap;
import net.minecraft.world.RaycastContext;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiFunction;

import static dlindustries.uk.daduncs.System.mc;

public class DamageUtils {
	private static final EquipmentSlot[] ARMOR_SLOTS = {
			EquipmentSlot.HEAD,
			EquipmentSlot.CHEST,
			EquipmentSlot.LEGS,
			EquipmentSlot.FEET
	};

	private DamageUtils() {
	}

	public static final RaycastFactory HIT_FACTORY = (context, blockPos) -> {
		BlockState blockState = mc.world.getBlockState(blockPos);
		VoxelShape shape = blockState.getCollisionShape(mc.world, blockPos);
		if (shape.isEmpty()) return null;

		return shape.raycast(context.start(), context.end(), blockPos);
	};

	public static float crystalDamage(LivingEntity target, Vec3d targetPos, Box targetBox, Vec3d explosionPos, RaycastFactory raycastFactory) {
		return explosionDamage(target, targetPos, targetBox, explosionPos, 12f, raycastFactory);
	}

	public static float bedDamage(LivingEntity target, Vec3d targetPos, Box targetBox, Vec3d explosionPos, RaycastFactory raycastFactory) {
		if (mc.world == null) return 0f;
		DamageSource source = mc.world.getDamageSources().badRespawnPoint(explosionPos);
		float raw = rawExplosionDamage(target, targetPos, targetBox, explosionPos, 10f, source, raycastFactory);
		return applyArmorAndEffects(raw, target, source);
	}

	public static float anchorDamage(LivingEntity target, Vec3d targetPos, Box targetBox, Vec3d explosionPos, RaycastFactory raycastFactory) {
		if (mc.world == null) return 0f;
		DamageSource source = mc.world.getDamageSources().badRespawnPoint(explosionPos);
		float raw = rawExplosionDamage(target, targetPos, targetBox, explosionPos, 10f, source, raycastFactory);
		return applyArmorAndEffects(raw, target, source);
	}

	public static float explosionDamage(LivingEntity target, Vec3d targetPos, Box targetBox, Vec3d explosionPos, float doubleRadius, RaycastFactory raycastFactory) {
		if (mc.world == null) return 0f;
		DamageSource source = mc.world.getDamageSources().explosion(null);
		float raw = rawExplosionDamage(target, targetPos, targetBox, explosionPos, doubleRadius, source, raycastFactory);
		return applyArmorAndEffects(raw, target, source);
	}

	public static float rawCrystalDamage(LivingEntity target, Vec3d targetPos, Box targetBox, Vec3d crystalPos) {
		if (mc.world == null) return 0f;
		return rawExplosionDamage(target, targetPos, targetBox, crystalPos, 12f,
				mc.world.getDamageSources().explosion(null), HIT_FACTORY);
	}

	public static float rawAnchorDamage(LivingEntity target, Vec3d targetPos, Box targetBox, Vec3d anchorPos) {
		if (mc.world == null) return 0f;
		return rawExplosionDamage(target, targetPos, targetBox, anchorPos, 10f,
				mc.world.getDamageSources().badRespawnPoint(anchorPos),
				overrideHitFactory(BlockPos.ofFloored(anchorPos), Blocks.AIR.getDefaultState()));
	}

	public static float rawExplosionDamage(LivingEntity target, Vec3d targetPos, Box targetBox, Vec3d explosionPos,
										   float doubleRadius, DamageSource source, RaycastFactory raycastFactory) {
		if (target == null || mc.world == null) return 0f;
		if (target instanceof PlayerEntity player && (player.isCreative() || player.isSpectator() || getGameMode(player) == GameMode.CREATIVE)) {
			return 0f;
		}

		double modDistance = distance(targetPos.x, targetPos.y, targetPos.z, explosionPos.x, explosionPos.y, explosionPos.z);
		if (modDistance > doubleRadius) return 0f;

		double exposure = getExposure(explosionPos, targetBox, raycastFactory);
		double impact = (1.0 - (modDistance / (double) doubleRadius)) * exposure;
		float damage = (float) ((impact * impact + impact) / 2.0 * 7.0 * (double) doubleRadius + 1.0);

		return applyDifficultyScaling(damage, target, source);
	}

	public static double distance(double x1, double y1, double z1, double x2, double y2, double z2) {
		return Math.sqrt(squaredDistance(x1, y1, z1, x2, y2, z2));
	}

	public static double distanceTo(Entity entity) {
		return distanceTo(entity.getX(), entity.getY(), entity.getZ());
	}

	public static double distanceTo(BlockPos blockPos) {
		return distanceTo(blockPos.getX(), blockPos.getY(), blockPos.getZ());
	}

	public static double distanceTo(Vec3d vec3d) {
		return distanceTo(vec3d.getX(), vec3d.getY(), vec3d.getZ());
	}

	public static double distanceTo(double x, double y, double z) {
		return Math.sqrt(squaredDistanceTo(x, y, z));
	}

	public static double squaredDistanceTo(Entity entity) {
		return squaredDistanceTo(entity.getX(), entity.getY(), entity.getZ());
	}

	public static double squaredDistanceTo(BlockPos blockPos) {
		return squaredDistanceTo(blockPos.getX(), blockPos.getY(), blockPos.getZ());
	}

	public static double squaredDistanceTo(double x, double y, double z) {
		return squaredDistance(mc.player.getX(), mc.player.getY(), mc.player.getZ(), x, y, z);
	}

	public static double squaredDistance(double x1, double y1, double z1, double x2, double y2, double z2) {
		double f = x1 - x2;
		double g = y1 - y2;
		double h = z1 - z2;
		return org.joml.Math.fma(f, f, org.joml.Math.fma(g, g, h * h));
	}

	public static float crystalDamage(LivingEntity target, Vec3d crystal, boolean predictMovement, BlockPos obsidianPos) {
		return overrideExplosionDamage(target, crystal, 12f, predictMovement, obsidianPos, Blocks.OBSIDIAN.getDefaultState());
	}

	public static float crystalDamage(LivingEntity target, Vec3d crystal) {
		return explosionDamage(target, crystal, 12f, false);
	}

	public static float bedDamage(LivingEntity target, Vec3d bed) {
		if (target == null || mc.world == null) return 0f;
		return bedDamage(target, target.getEntityPos(), target.getBoundingBox(), bed, HIT_FACTORY);
	}

	public static float anchorDamage(LivingEntity target, Vec3d anchor) {
		if (target == null || mc.world == null) return 0f;
		return anchorDamage(target, target.getEntityPos(), target.getBoundingBox(), anchor,
				overrideHitFactory(BlockPos.ofFloored(anchor), Blocks.AIR.getDefaultState()));
	}

	private static float overrideExplosionDamage(LivingEntity target, Vec3d explosionPos, float doubleRadius, boolean predictMovement, BlockPos overridePos, BlockState overrideState) {
		return explosionDamage(target, explosionPos, doubleRadius, predictMovement, overrideHitFactory(overridePos, overrideState));
	}

	private static float explosionDamage(LivingEntity target, Vec3d explosionPos, float doubleRadius, boolean predictMovement) {
		return explosionDamage(target, explosionPos, doubleRadius, predictMovement, HIT_FACTORY);
	}

	public static GameMode getGameMode(PlayerEntity player) {
		if (mc.getNetworkHandler() == null) return GameMode.SURVIVAL;
		PlayerListEntry playerListEntry = mc.getNetworkHandler().getPlayerListEntry(player.getUuid());
		if (playerListEntry == null) return GameMode.SPECTATOR;
		return playerListEntry.getGameMode();
	}

	private static float explosionDamage(LivingEntity target, Vec3d explosionPos, float doubleRadius, boolean predictMovement, RaycastFactory raycastFactory) {
		if (target == null) return 0f;
		if (target instanceof PlayerEntity player && (player.isCreative() || player.isSpectator() || getGameMode(player) == GameMode.CREATIVE)) {
			return 0f;
		}

		Vec3d position = target.getEntityPos();
		Box box = target.getBoundingBox();
		if (predictMovement) {
			Vec3d vel = target.getVelocity();
			double vy = (target.isOnGround() && vel.y < 0.0) ? 0.0 : vel.y;
			Vec3d step = new Vec3d(vel.x, vy, vel.z);
			position = position.add(step);
			box = box.offset(step);
		}

		return explosionDamage(target, position, box, explosionPos, doubleRadius, raycastFactory);
	}

	public static RaycastFactory overrideHitFactory(BlockPos overridePos, BlockState overrideState) {
		return (context, blockPos) -> {
			BlockState blockState = blockPos.equals(overridePos)
					? overrideState
					: mc.world.getBlockState(blockPos);

			VoxelShape shape = blockState.getCollisionShape(mc.world, blockPos);
			if (shape.isEmpty()) return null;

			return shape.raycast(context.start(), context.end(), blockPos);
		};
	}

	public static float getAttackDamage(LivingEntity attacker, LivingEntity target) {
		float itemDamage = (float) attacker.getAttributeValue(EntityAttributes.ATTACK_DAMAGE);
		DamageSource damageSource = attacker instanceof PlayerEntity player ? mc.world.getDamageSources().playerAttack(player) : mc.world.getDamageSources().mobAttack(attacker);

		float enchantDamage = 0;

		if (attacker instanceof PlayerEntity playerEntity) {
			float charge = playerEntity.getAttackCooldownProgress(0.5f);
			itemDamage *= 0.2f + charge * charge * 0.8f;
			enchantDamage *= charge;

			if (charge > 0.9f && attacker.fallDistance > 0f && !attacker.isOnGround() && !attacker.isClimbing() && !attacker.isTouchingWater() && !attacker.hasStatusEffect(StatusEffects.BLINDNESS) && !attacker.hasVehicle()) {
				itemDamage *= 1.5f;
			}
		}

		float damage = itemDamage + enchantDamage;

		damage = applyReductions(damage, target, damageSource);

		return damage;
	}

	public static float fallDamage(LivingEntity entity) {
		if (entity instanceof PlayerEntity player && player.getAbilities().flying) return 0f;
		if (entity.hasStatusEffect(StatusEffects.SLOW_FALLING) || entity.hasStatusEffect(StatusEffects.LEVITATION)) return 0f;

		int surface = mc.world.getWorldChunk(entity.getBlockPos()).getHeightmap(Heightmap.Type.MOTION_BLOCKING).get(entity.getBlockX() & 15, entity.getBlockZ() & 15);
		if (entity.getBlockY() >= surface) return fallDamageReductions(entity, surface);

		BlockHitResult raycastResult = mc.world.raycast(new RaycastContext(entity.getEntityPos(), new Vec3d(entity.getX(), mc.world.getBottomY(), entity.getZ()), RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.WATER, entity));
		if (raycastResult.getType() == HitResult.Type.MISS) return 0;

		return fallDamageReductions(entity, raycastResult.getBlockPos().getY());
	}

	private static float fallDamageReductions(LivingEntity entity, int surface) {
		int fallHeight = (int) (entity.getY() - surface + entity.fallDistance - 3d);
		@Nullable StatusEffectInstance jumpBoostInstance = entity.getStatusEffect(StatusEffects.JUMP_BOOST);
		if (jumpBoostInstance != null) fallHeight -= jumpBoostInstance.getAmplifier() + 1;

		return applyReductions(fallHeight, entity, mc.world.getDamageSources().fall());
	}

	public static float applyDifficultyScaling(float damage, LivingEntity entity, DamageSource damageSource) {
		if (damage <= 0f || mc.world == null) return 0f;
		if (entity instanceof PlayerEntity && damageSource.isScaledWithDifficulty()) {
			switch (mc.world.getDifficulty()) {
				case PEACEFUL -> { return 0f; }
				case EASY -> damage = Math.min(damage / 2.0f + 1.0f, damage);
				case HARD -> damage *= 1.5f;
				default -> {}
			}
		}
		return Math.max(damage, 0f);
	}

	public static float applyReductions(float damage, LivingEntity entity, DamageSource damageSource) {
		float scaled = applyDifficultyScaling(damage, entity, damageSource);
		return applyArmorAndEffects(scaled, entity, damageSource);
	}

	public static float applyArmorAndEffects(float rawDamage, LivingEntity entity, DamageSource damageSource) {
		if (rawDamage <= 0f) return 0f;

		float damage = rawDamage;
		if (!damageSource.isIn(DamageTypeTags.BYPASSES_ARMOR)) {
			damage = DamageUtil.getDamageLeft(entity, damage, damageSource, getArmor(entity),
					(float) entity.getAttributeValue(EntityAttributes.ARMOR_TOUGHNESS));
		}

		damage = resistanceReduction(entity, damage, damageSource);
		damage = protectionReduction(entity, damage, damageSource);

		return Math.max(damage, 0f);
	}

	public static float applyDeltaDamage(float incomingRaw, float lastRawTaken, LivingEntity entity, DamageSource damageSource) {
		float delta = incomingRaw - lastRawTaken;
		if (delta <= 0f) return 0f;
		return applyArmorAndEffects(delta, entity, damageSource);
	}

	public static float estimateRawFromPostDamage(float postDamage, LivingEntity entity, DamageSource damageSource) {
		if (postDamage <= 0f || entity == null || damageSource == null) return 0f;

		float lo = 0f;
		float hi = Math.max(postDamage, 1f);
		while (applyArmorAndEffects(hi, entity, damageSource) < postDamage && hi < 2048f) {
			hi *= 2f;
		}

		for (int i = 0; i < 24; i++) {
			float mid = (lo + hi) * 0.5f;
			if (applyArmorAndEffects(mid, entity, damageSource) < postDamage) {
				lo = mid;
			} else {
				hi = mid;
			}
		}
		return (lo + hi) * 0.5f;
	}

	private static float getArmor(LivingEntity entity) {
		return (float) Math.floor(entity.getAttributeValue(EntityAttributes.ARMOR));
	}

	private static float protectionReduction(LivingEntity entity, float damage, DamageSource source) {
		if (source.isIn(DamageTypeTags.BYPASSES_EFFECTS) || source.isIn(DamageTypeTags.BYPASSES_ENCHANTMENTS)) {
			return damage;
		}

		boolean bypassesInvuln = source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY);
		boolean isExplosion = source.isIn(DamageTypeTags.IS_EXPLOSION);
		boolean isFall = source.isIn(DamageTypeTags.IS_FALL);
		boolean isFire = source.isIn(DamageTypeTags.IS_FIRE);
		boolean isProjectile = source.isIn(DamageTypeTags.IS_PROJECTILE);

		int epf = 0;
		for (EquipmentSlot slot : ARMOR_SLOTS) {
			ItemStack stack = entity.getEquippedStack(slot);
			if (stack.isEmpty()) continue;

			for (Object2IntMap.Entry<RegistryEntry<Enchantment>> entry : stack.getEnchantments().getEnchantmentEntries()) {
				int level = entry.getIntValue();
				if (level <= 0) continue;

				RegistryEntry<Enchantment> enchant = entry.getKey();
				if (!bypassesInvuln && enchant.matchesKey(Enchantments.PROTECTION)) {
					epf += level;
				} else if (isExplosion && enchant.matchesKey(Enchantments.BLAST_PROTECTION)) {
					epf += level * 2;
				} else if (isFall && enchant.matchesKey(Enchantments.FEATHER_FALLING)) {
					epf += level * 3;
				} else if (isFire && enchant.matchesKey(Enchantments.FIRE_PROTECTION)) {
					epf += level * 2;
				} else if (isProjectile && enchant.matchesKey(Enchantments.PROJECTILE_PROTECTION)) {
					epf += level * 2;
				}
			}
		}

		return epf > 0 ? DamageUtil.getInflictedDamage(damage, epf) : damage;
	}

	private static float resistanceReduction(LivingEntity entity, float damage, DamageSource source) {
		if (source.isIn(DamageTypeTags.BYPASSES_EFFECTS) || source.isIn(DamageTypeTags.BYPASSES_RESISTANCE)) {
			return damage;
		}
		StatusEffectInstance resistance = entity.getStatusEffect(StatusEffects.RESISTANCE);
		if (resistance != null) {
			int lvl = (resistance.getAmplifier() + 1) * 5;
			int remaining = 25 - lvl;
			damage = Math.max((damage * (float) remaining) / 25.0f, 0.0f);
		}

		return Math.max(damage, 0f);
	}

	private static float getExposure(Vec3d source, Box box, RaycastFactory raycastFactory) {
		double d = 1.0 / ((box.maxX - box.minX) * 2.0 + 1.0);
		double e = 1.0 / ((box.maxY - box.minY) * 2.0 + 1.0);
		double f = 1.0 / ((box.maxZ - box.minZ) * 2.0 + 1.0);
		double g = (1.0 - Math.floor(1.0 / d) * d) / 2.0;
		double h = (1.0 - Math.floor(1.0 / f) * f) / 2.0;

		if (d >= 0.0 && e >= 0.0 && f >= 0.0) {
			int misses = 0;
			int total = 0;

			for (double k = 0.0; k <= 1.0; k += d) {
				for (double l = 0.0; l <= 1.0; l += e) {
					for (double m = 0.0; m <= 1.0; m += f) {
						double n = MathHelper.lerp(k, box.minX, box.maxX);
						double o = MathHelper.lerp(l, box.minY, box.maxY);
						double p = MathHelper.lerp(m, box.minZ, box.maxZ);
						Vec3d position = new Vec3d(n + g, o, p + h);

						if (raycast(new ExposureRaycastContext(position, source), raycastFactory) == null) {
							misses++;
						}
						total++;
					}
				}
			}

			return total > 0 ? (float) misses / (float) total : 0f;
		}

		return 0f;
	}

	private static BlockHitResult raycast(ExposureRaycastContext context, RaycastFactory raycastFactory) {
		return BlockView.raycast(context.start, context.end, context, raycastFactory, ctx -> null);
	}

	public record ExposureRaycastContext(Vec3d start, Vec3d end) {}

	@FunctionalInterface
	public interface RaycastFactory extends BiFunction<ExposureRaycastContext, BlockPos, BlockHitResult> {}
}
