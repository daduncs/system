/*
 * This file is part of System Client. Licensed under the GNU GPL v3 or later.
 */
package dlindustries.uk.daduncs.module.modules.crystal;

import dlindustries.uk.daduncs.managers.AntibanbyDaduncs;
import dlindustries.uk.daduncs.utils.BlockUtils;
import dlindustries.uk.daduncs.utils.DamageUtils;
import dlindustries.uk.daduncs.utils.RotationUtils;
import dlindustries.uk.daduncs.utils.WorldUtils;
import dlindustries.uk.daduncs.utils.rotation.SilentRot;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.*;
import net.minecraft.world.attribute.EnvironmentAttributes;

import java.util.LinkedHashSet;
import java.util.function.Predicate;

import static dlindustries.uk.daduncs.System.mc;

final class AnchorCover {
	private BlockPos anchor;
	private BlockPos placed;
	private boolean floating;
	private Aim previousTurn;

	void beginTick() {
		previousTurn = SilentRot.isOwnedBy(this) ? new Aim(SilentRot.yaw(), SilentRot.pitch()) : null;
		SilentRot.stop(this);
	}

	void reset() {
		SilentRot.stop(this);
		anchor = placed = null;
		previousTurn = null;
		floating = false;
	}

	void track(BlockPos target) {
		if (anchor != null && !anchor.equals(target)) reset();
	}

	boolean attempted(BlockPos target) {
		return target.equals(anchor);
	}

	boolean wasFloating(BlockPos target) {
		return floating && attempted(target);
	}

	record Aim(float yaw, float pitch) {}
	record Plan(BlockPos pos, Aim aim, int reliability, float saved) {
		boolean betterThan(Plan other) {
			return other == null || reliability > other.reliability
					|| (reliability == other.reliability && saved > other.saved);
		}
	}

	Plan find(BlockHitResult hit) {
		var player = mc.player;
		BlockPos source = hit.getBlockPos();
		if (hit.getType() != HitResult.Type.BLOCK || mc.getCameraEntity() != player || player.hasVehicle()
				|| !player.canModifyBlocks() || player.isSneaking() || mc.options.smoothCameraEnabled
				|| Boolean.TRUE.equals(mc.world.getEnvironmentAttributes()
						.getAttributeValue(EnvironmentAttributes.RESPAWN_ANCHOR_WORKS_GAMEPLAY, source))) return null;

		var cells = new LinkedHashSet<BlockPos>();
		Vec3d center = source.toCenterPos();
		Box body = player.getBoundingBox();
		float baseline = DamageUtils.anchorDamage(player, player.getEntityPos(), body, center, (ray, pos) -> {
			if (source.equals(pos)) return null;
			cells.add(pos.toImmutable());
			return DamageUtils.HIT_FACTORY.apply(ray, pos);
		});
		if (baseline <= 0) return null;

		ItemStack stack = Items.GLOWSTONE.getDefaultStack();

		Box path = body.stretch(player.getVelocity().multiply(2)).stretch(0, -0.24, 0).expand(0.12);
		Plan best = null;
		for (BlockPos pos : cells) {
			Box cube = new Box(pos);
			if (body.intersects(cube) || !canOccupy(pos)) continue;
			var shield = DamageUtils.overrideHitFactory(pos, Blocks.GLOWSTONE.getDefaultState());
			float damage = DamageUtils.anchorDamage(player, player.getEntityPos(), body, center,
					(ray, cell) -> source.equals(cell) ? null : shield.apply(ray, cell));
			if (!(damage < baseline)) continue;

			boolean obscures = cube.raycast(player.getEyePos(), hit.getPos()).isPresent();
			if (obscures && anchorAim(source, cube) == null) continue;

			int confidence = path.intersects(cube) ? 0 : 16;
			if (!obscures) confidence += 4;

			if (validSupport(pos)) {
				for (Direction side : Direction.values()) {
					Aim aim = faceAim(pos, side, h -> canPlace(h, pos, stack));
					if (aim == null) continue;
					Plan plan = new Plan(pos, aim, confidence, baseline - damage);
					if (plan.betterThan(best)) best = plan;
					break;
				}
			}
			for (Direction side : Direction.values()) {
				BlockPos support = pos.offset(side.getOpposite());
				if (!validSupport(support)) continue;
				var state = mc.world.getBlockState(support);
				Aim aim = faceAim(support, side, h -> canPlace(h, pos, stack));
				if (aim == null) continue;
				int score = confidence + (state.isFullCube(mc.world, support) ? 2 : 0);
				if (player.getEyePos().distanceTo(support.toCenterPos()) < player.getBlockInteractionRange() - 0.25) score++;
				Plan plan = new Plan(pos, aim, score, baseline - damage);
				if (plan.betterThan(best)) best = plan;
			}
		}
		return best;
	}

	private boolean canOccupy(BlockPos pos) {
		var glowstone = Blocks.GLOWSTONE.getDefaultState();
		return mc.world.isInBuildLimit(pos) && mc.world.getWorldBorder().contains(pos)
				&& mc.world.isChunkLoaded(pos) && (mc.world.getBlockState(pos).isReplaceable()
						|| mc.world.getBlockState(pos).isOf(Blocks.SNOW))
				&& glowstone.canPlaceAt(mc.world, pos) && mc.world.canPlace(glowstone, pos, ShapeContext.of(mc.player));
	}

	private boolean validSupport(BlockPos pos) {
		return mc.world.isChunkLoaded(pos) && mc.world.getWorldBorder().contains(pos)
				&& !mc.world.getBlockState(pos).isAir() && !BlockUtils.isInteractiveBlock(pos);
	}

	private boolean canPlace(BlockHitResult hit, BlockPos pos, ItemStack stack) {
		var context = new ItemPlacementContext(mc.player, Hand.MAIN_HAND, stack, hit);
		return context.canPlace() && context.getBlockPos().equals(pos)
				&& mc.player.canPlaceOn(pos, hit.getSide(), stack);
	}

	boolean place(BlockPos source, Plan plan, boolean wasFloating) {
		aimDuring(plan.aim(), () -> {
			var stack = mc.player.getMainHandStack();
			if (!(mc.crosshairTarget instanceof BlockHitResult hit) || !validHit(hit)
					|| !stack.isOf(Items.GLOWSTONE) || !validSupport(hit.getBlockPos())
					|| !canOccupy(plan.pos()) || !canPlace(hit, plan.pos(), stack)) return;
			var result = WorldUtils.tryUseTargetedBlock(hit);
			if (result == WorldUtils.BlockUse.DEFERRED) return;
			anchor = source;
			floating = wasFloating;
			if (result == WorldUtils.BlockUse.MAIN_HAND_ACCEPTED && BlockUtils.isBlock(plan.pos(), Blocks.GLOWSTONE))
				placed = plan.pos();
		});
		return placed != null;
	}

	boolean targetingCover(BlockHitResult hit) {
		return placed != null && validHit(hit) && placed.equals(hit.getBlockPos())
				&& BlockUtils.isBlock(placed, Blocks.GLOWSTONE) && BlockUtils.isAnchorCharged(anchor)
				&& mc.getCameraEntity() == mc.player;
	}

	boolean followIfObscured(Runnable tick) {
		if (!(mc.crosshairTarget instanceof BlockHitResult hit) || !targetingCover(hit)) return false;
		mc.options.useKey.setPressed(false);
		Aim aim = anchorAim(anchor, new Box(placed));
		if (aim != null) aimDuring(aim, () -> {
			if (mc.crosshairTarget instanceof BlockHitResult target && validHit(target)
					&& anchor.equals(target.getBlockPos())) tick.run();
		});
		return true;
	}

	private Aim anchorAim(BlockPos source, Box obstacle) {
		for (Direction side : Direction.values()) {
			Aim aim = faceAim(source, side, ANCHOR_SAMPLES,
					h -> obstacle.raycast(mc.player.getEyePos(), h.getPos()).isEmpty());
			if (aim != null) return aim;
		}
		return null;
	}

	private static boolean validHit(BlockHitResult hit) {
		return hit.getType() == HitResult.Type.BLOCK && !hit.isInsideBlock() && !hit.isAgainstWorldBorder();
	}

	private static final double[] SAMPLES = {0.5, 0.1, 0.9};
	private static final double[] ANCHOR_SAMPLES = {0.5, 0.1, 0.9, 0.25, 0.75, 0.02, 0.98};

	private Aim faceAim(BlockPos block, Direction face, Predicate<BlockHitResult> accept) {
		return faceAim(block, face, SAMPLES, accept);
	}

	private Aim faceAim(BlockPos block, Direction face, double[] samples, Predicate<BlockHitResult> accept) {
		var p = mc.player;
		var shape = mc.world.getBlockState(block).getOutlineShape(mc.world, block, ShapeContext.of(p));
		float yaw = p.getYaw(), pitch = p.getPitch();
		try {
			for (Box part : shape.getBoundingBoxes()) {
				Box box = part.offset(block);
				var axis = face.getAxis();
				double plane = face.getDirection() == Direction.AxisDirection.POSITIVE ? box.getMax(axis) : box.getMin(axis);
				if ((p.getEyePos().getComponentAlongAxis(axis) - plane) * face.getDirection().offset() <= 0) continue;
				for (double u : samples) for (double v : samples) {
					Vec3d point = switch (axis) {
						case X -> new Vec3d(plane, MathHelper.lerp(u, box.minY, box.maxY), MathHelper.lerp(v, box.minZ, box.maxZ));
						case Y -> new Vec3d(MathHelper.lerp(u, box.minX, box.maxX), plane, MathHelper.lerp(v, box.minZ, box.maxZ));
						case Z -> new Vec3d(MathHelper.lerp(u, box.minX, box.maxX), MathHelper.lerp(v, box.minY, box.maxY), plane);
					};
					var rotation = RotationUtils.getDirection(p, point);
					double f = RotationUtils.getSensitivity() * 0.6F + 0.2F;
					double scale = f * f * f * 8;
					float y = step(yaw, MathHelper.wrapDegrees(rotation.yaw() - yaw), scale,
							previousTurn == null ? yaw : previousTurn.yaw());
					float x = step(pitch, rotation.pitch() - pitch, scale,
							previousTurn == null ? pitch : previousTurn.pitch());
					if (!Float.isFinite(y) || !Float.isFinite(x) || Math.abs(x) > 90) continue;
					p.setYaw(y);
					p.setPitch(x);
					if (p.getCrosshairTarget(1, p) instanceof BlockHitResult hit && validHit(hit)
							&& block.equals(hit.getBlockPos()) && hit.getSide() == face && accept.test(hit))
						return new Aim(y, x);
				}
			}
			return null;
		} finally {
			p.setYaw(yaw);
			p.setPitch(pitch);
		}
	}

	private static final int[] OFFSETS = {0, -1, 1, -2, 2, -3, 3, -4, 4};

	private static float step(float from, double degrees, double scale, float previous) {
		long count = Math.round((from + degrees - previous) / (scale * 0.15F));
		for (int offset : OFFSETS) {
			float to = previous + (float) ((count + offset) * scale) * 0.15F;
			long back = Math.round((from - to) / (scale * 0.15F));
			if (to + (float) (back * scale) * 0.15F == from) return to;
		}
		return Float.NaN;
	}

	private void aimDuring(Aim aim, Runnable use) {
		var p = mc.player;
		float yaw = p.getYaw(), pitch = p.getPitch();
		var previous = mc.crosshairTarget;
		var entity = mc.targetedEntity;
		try {
			p.setYaw(aim.yaw());
			p.setPitch(aim.pitch());
			mc.gameRenderer.updateCrosshairTarget(1);
			use.run();

			if (AntibanbyDaduncs.isBlockActionSent()) SilentRot.set(aim.yaw(), aim.pitch(), this, false);
		} finally {
			p.setYaw(yaw);
			p.setPitch(pitch);
			mc.crosshairTarget = previous;
			mc.targetedEntity = entity;
		}
	}
}
