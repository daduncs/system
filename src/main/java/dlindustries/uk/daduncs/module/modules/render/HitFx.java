package dlindustries.uk.daduncs.module.modules.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import dlindustries.uk.daduncs.event.events.GameRenderListener;
import dlindustries.uk.daduncs.event.events.PacketSendListener;
import dlindustries.uk.daduncs.font.Fonts;
import dlindustries.uk.daduncs.font.WorldFont;
import dlindustries.uk.daduncs.gui.Theme;
import dlindustries.uk.daduncs.mixin.ParticleManagerAccessor;
import dlindustries.uk.daduncs.mixin.PlayerInteractEntityC2SPacketAccessor;
import dlindustries.uk.daduncs.mixin.RenderLayerAccessor;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.colour;
import dlindustries.uk.daduncs.module.setting.mode;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.render.BloomBurst;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.RenderUtils;
import dlindustries.uk.daduncs.utils.WorldUtils;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderSetup;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class HitFx extends Module implements PacketSendListener, GameRenderListener {

	public enum Mode {
		Particles, SuperHero, Custom
	}

	public enum Speed {
		Fast, Slow
	}

	public enum PrimaryType {
		Criticals, Cute, Enchantment_Table, Redstone, Sharpness, Smoke, Smoke_Large, Sparks
	}

	public enum SecondaryType {
		Disabled, Criticals, Cute, Enchantment_Table, Redstone, Sharpness, Smoke, Smoke_Large, Sparks
	}

	private static final String[] WORDS = {"BOOM!", "POW!", "ZAP!", "KABOOM!", "WHAM!", "SMASH!", "BAM!", "CRASH!"};
	private static final int[] COLORS = {0xFFFF3B30, 0xFFFFCC00, 0xFF34C759, 0xFF007AFF, 0xFFAF52DE, 0xFFFF9500, 0xFFFF2D55};
	private static final float OUTLINE = 3.9f;

	private static final int CUTE_POOL_SIZE = 100;
	private static final long CUTE_LIFETIME_MS = 700L;
	private static RenderLayer cuteLayer;

	private final mode<Mode> mode = new mode<>(EncryptedString.of("Mode"), Mode.Particles, Mode.class);
	private final number count = new number(EncryptedString.of("Particle Count"), 4, 60, 14, 1).setVisibility(this::particles);
	private final mode<Speed> speed = new mode<>(EncryptedString.of("Particle Mode"), Speed.Fast, Speed.class).setVisibility(this::particles);
	private final number lifetime = new number(EncryptedString.of("Particle Lifetime"), 0.5, 6, 3, 0.1).setVisibility(this::particles);
	private final bool custom = new bool(EncryptedString.of("Custom Color"), false).setVisibility(this::particles);
	private final colour particleColor = new colour(EncryptedString.of("Particle Color"), 0xFF9B6DFF).setVisibility(() -> particles() && custom.getValue());
	private final bool gradient = new bool(EncryptedString.of("Gradient"), true).setVisibility(() -> particles() && !custom.getValue());
	private final number textSize = new number(EncryptedString.of("Text Size"), 0.15, 1.5, 0.45, 0.05).setVisibility(this::hero);
	private final number textLifetime = new number(EncryptedString.of("Text Lifetime"), 0.3, 3, 1, 0.1).setVisibility(this::hero);

	private final number intensity = new number(EncryptedString.of("Intensity"), 1, 50, 2, 1).setVisibility(this::customParticles);
	private final mode<PrimaryType> primary = new mode<>(EncryptedString.of("Primary"), PrimaryType.Sharpness, PrimaryType.class).setVisibility(this::customParticles);
	private final mode<SecondaryType> secondary = new mode<>(EncryptedString.of("Secondary"), SecondaryType.Disabled, SecondaryType.class).setVisibility(this::customParticles);
	private final bool playersOnly = new bool(EncryptedString.of("Players Only"), false).setVisibility(this::customParticles);
	private final bool weaponOnly = new bool(EncryptedString.of("Weapon Only"), false).setVisibility(this::customParticles);

	private final BloomBurst bloom = new BloomBurst();
	private final List<Pop> pops = new ArrayList<>();
	private final Random random = new Random();

	private final CuteParticle[] cutePool = new CuteParticle[CUTE_POOL_SIZE];
	private int cuteAlive;
	private int cuteNext;

	private final float[] shapeX = new float[20];
	private final float[] shapeY = new float[20];
	private final float[] offsetX = new float[20];
	private final float[] offsetY = new float[20];

	public HitFx() {
		super(EncryptedString.of("HitFx"),
				EncryptedString.of("Shows effects when u hit someone"),
				-1,
				Category.RENDER);
		for (int i = 0; i < cutePool.length; i++) {
			cutePool[i] = new CuteParticle();
		}
		addSettings(mode, count, speed, lifetime, custom, particleColor, gradient, textSize, textLifetime,
				intensity, primary, secondary, playersOnly, weaponOnly);
	}

	@Override
	public void onEnable() {
		eventManager.add(PacketSendListener.class, this);
		eventManager.add(GameRenderListener.class, this);
		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(PacketSendListener.class, this);
		eventManager.remove(GameRenderListener.class, this);
		bloom.clear();
		pops.clear();
		clearCute();
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		bloom.clear();
		pops.clear();
		clearCute();
	}

	private boolean particles() {
		return mode.isMode(Mode.Particles);
	}

	private boolean hero() {
		return mode.isMode(Mode.SuperHero);
	}

	private boolean customParticles() {
		return mode.isMode(Mode.Custom);
	}

	@Override
	public void onPacketSend(PacketSendEvent event) {
		if (mc.world == null || !(event.packet instanceof PlayerInteractEntityC2SPacket packet)) return;
		if (!isAttack(packet)) return;

		int entityId = ((PlayerInteractEntityC2SPacketAccessor) packet).getEntityId();
		if (!mc.isOnThread()) {
			mc.execute(() -> handleAttackPacket(entityId));
			return;
		}
		handleAttackPacket(entityId);
	}

	private void handleAttackPacket(int entityId) {
		if (mc.world == null || !isEnabled()) return;
		Entity entity = mc.world.getEntityById(entityId);
		if (!(entity instanceof LivingEntity target)) return;

		if (particles()) {
			bloom.burst(target, count.getValueInt(), speed.isMode(Speed.Slow) ? 4.0 : 8.0, lifetime.getValue());
		} else if (hero()) {
			pop(target);
		} else if (customParticles()) {
			spawnCustomHit(target);
		}
	}

	private static boolean isAttack(PlayerInteractEntityC2SPacket packet) {
		boolean[] attack = {false};

		packet.handle(new PlayerInteractEntityC2SPacket.Handler() {
			@Override
			public void interact(Hand hand) {
			}

			@Override
			public void interactAt(Hand hand, Vec3d pos) {
			}

			@Override
			public void attack() {
				attack[0] = true;
			}
		});

		return attack[0];
	}

	private void spawnCustomHit(LivingEntity target) {
		if (mc.world == null || mc.player == null || target == null || !isEnabled()) return;
		if (target.deathTime != 0) return;
		if (playersOnly.getValue() && !(target instanceof PlayerEntity)) return;
		if (weaponOnly.getValue() && !WorldUtils.isWeapon(mc.player.getMainHandStack())) return;

		int n = intensity.getValueInt();
		emitPrimary(target, primary.getMode(), n);
		if (!secondary.isMode(SecondaryType.Disabled)) {
			emitSecondary(target, secondary.getMode(), n);
		}
	}

	private void emitPrimary(LivingEntity target, PrimaryType type, int n) {
		switch (type) {
			case Criticals -> emitParticles(target, ParticleTypes.CRIT, n);
			case Cute -> spawnCute(target, n);
			case Enchantment_Table -> burstParticles(target, ParticleTypes.ENCHANT, 6 * n, 0.5, 0.8);
			case Redstone -> burstParticles(target, DustParticleEffect.DEFAULT, 6 * n, 0.8, 0.1);
			case Sharpness -> emitSharpness(target, n);
			case Smoke -> burstParticles(target, ParticleTypes.SMOKE, 6 * n, 0.4, 0.1);
			case Smoke_Large -> burstParticles(target, ParticleTypes.LARGE_SMOKE, 6 * n, 0.4, 0.1);
			case Sparks -> burstParticles(target, ParticleTypes.FIREWORK, 6 * n, 0.4, 0.1);
		}
	}

	private void emitSecondary(LivingEntity target, SecondaryType type, int n) {
		switch (type) {
			case Disabled -> {}
			case Criticals -> emitParticles(target, ParticleTypes.CRIT, n);
			case Cute -> spawnCute(target, n);
			case Enchantment_Table -> burstParticles(target, ParticleTypes.ENCHANT, 6 * n, 0.5, 0.8);
			case Redstone -> burstParticles(target, DustParticleEffect.DEFAULT, 6 * n, 0.8, 0.1);
			case Sharpness -> emitSharpness(target, n);
			case Smoke -> burstParticles(target, ParticleTypes.SMOKE, 6 * n, 0.4, 0.1);
			case Smoke_Large -> burstParticles(target, ParticleTypes.LARGE_SMOKE, 6 * n, 0.4, 0.1);
			case Sparks -> burstParticles(target, ParticleTypes.FIREWORK, 6 * n, 0.4, 0.1);
		}
	}

	private void emitSharpness(LivingEntity target, int n) {
		int bursts = n;
		if (target instanceof PlayerEntity && holdingSharpness()) {
			bursts = Math.max(1, bursts - 1);
		}
		emitParticles(target, ParticleTypes.ENCHANTED_HIT, bursts);
	}

	private boolean holdingSharpness() {
		if (mc.player == null) return false;
		ItemStack stack = mc.player.getMainHandStack();
		if (stack.isEmpty()) return false;
		for (RegistryEntry<Enchantment> enchant : stack.getEnchantments().getEnchantments()) {
			if (enchant.matchesKey(Enchantments.SHARPNESS) && stack.getEnchantments().getLevel(enchant) > 0) {
				return true;
			}
		}
		return false;
	}

	private void emitParticles(LivingEntity entity, ParticleEffect effect, int bursts) {
		for (int b = 0; b < bursts; b++) {
			for (int i = 0; i < 16; i++) {
				double dx = random.nextFloat() * 2.0f - 1.0f;
				double dy = random.nextFloat() * 2.0f - 1.0f;
				double dz = random.nextFloat() * 2.0f - 1.0f;
				if (dx * dx + dy * dy + dz * dz > 1.0) continue;

				double px = entity.getBodyX(dx / 4.0);
				double py = entity.getBodyY(0.5 + dy / 4.0);
				double pz = entity.getBodyZ(dz / 4.0);
				spawnParticleBypass(effect, px, py, pz, dx, dy + 0.2, dz);
			}
		}
	}

	private void burstParticles(LivingEntity entity, ParticleEffect effect, int count, double radius, double speed) {
		double x = entity.getX();
		double height = entity.getHeight();
		double y = entity.getBoundingBox().minY + height * 0.5 + height * 0.25;
		double z = entity.getZ();

		for (int i = 0; i < count; i++) {
			double dx = random.nextDouble() * 2.0 - 1.0;
			double dy = random.nextDouble() * 2.0 - 1.0;
			double dz = random.nextDouble() * 2.0 - 1.0;
			double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (len < 1.0E-4) continue;

			dx /= len;
			dy /= len;
			dz /= len;
			spawnParticleBypass(effect, x + dx * radius, y + dy * radius, z + dz * radius, dx * speed, dy * speed, dz * speed);
		}
	}

	private void spawnParticleBypass(ParticleEffect effect, double x, double y, double z, double vx, double vy, double vz) {
		if (mc.particleManager == null || mc.world == null) return;
		Particle particle = ((ParticleManagerAccessor) mc.particleManager).invokeCreateParticle(effect, x, y, z, vx, vy, vz);
		if (particle != null) {
			mc.particleManager.addParticle(particle);
		}
	}

	private void spawnCute(LivingEntity entity, int n) {
		int count = 5 + n - 1;
		double x = entity.getX();
		double y = entity.getBoundingBox().minY;
		double z = entity.getZ();
		double h = entity.getHeight() * 1.2;

		Entity view = mc.getCameraEntity() != null ? mc.getCameraEntity() : mc.player;
		double dx = 0.0;
		double dy = 0.0;
		double dz = 0.0;
		if (view != null) {
			Vec3d eye = view.getEyePos();
			dx = eye.x - x;
			dy = eye.y - y;
			dz = eye.z - z;
			double sq = dx * dx + dy * dy + dz * dz;
			if (sq > 1.0E-6) {
				double inv = 1.0 / Math.sqrt(sq);
				dx *= inv;
				dy *= inv;
				dz *= inv;
			} else {
				dx = 0.0;
				dy = 0.0;
				dz = 0.0;
			}
		}

		long now = System.currentTimeMillis();
		for (int i = 0; i < count; i++) {
			CuteParticle p = takeCute();
			p.x = x + (random.nextDouble() - 0.5) * 1.5;
			p.y = y + random.nextDouble() * h;
			p.z = z + (random.nextDouble() - 0.5) * 1.5;

			double yaw = random.nextDouble() * Math.PI * 2.0;
			double pitch = random.nextDouble() * Math.PI - (Math.PI / 2.0);
			double spd = 0.3 + random.nextDouble() * 0.7;
			double c = Math.cos(pitch);
			double rx = c * Math.cos(yaw) * spd;
			double ry = Math.sin(pitch) * spd;
			double rz = c * Math.sin(yaw) * spd;
			double rest = 1.0 - 0.6;

			p.vx = rx * rest + dx * spd * 0.6;
			p.vy = ry * rest + dy * spd * 0.6 + 0.1;
			p.vz = rz * rest + dz * spd * 0.6;
			p.size = (float) (0.15 * (0.5 + random.nextDouble()));
			p.shape = randomCuteShape();
			p.born = now;
			reviveCute(p);
		}
	}

	private byte randomCuteShape() {
		int n = random.nextInt(5);
		if (n <= 1) return 0;
		if (n == 2) return 1;
		if (n == 3) return 2;
		return 3;
	}

	private CuteParticle takeCute() {
		for (int i = 0; i < cutePool.length; i++) {
			int idx = cuteNext++;
			if (cuteNext >= cutePool.length) {
				cuteNext = 0;
			}
			CuteParticle p = cutePool[idx];
			if (!p.alive) return p;
		}
		CuteParticle oldest = cutePool[0];
		for (int i = 1; i < cutePool.length; i++) {
			CuteParticle p = cutePool[i];
			if (p.born < oldest.born) {
				oldest = p;
			}
		}
		return oldest;
	}

	private void reviveCute(CuteParticle p) {
		if (!p.alive) {
			cuteAlive++;
		}
		p.alive = true;
	}

	private void killCute(CuteParticle p) {
		if (p.alive) {
			p.alive = false;
			if (cuteAlive > 0) {
				cuteAlive--;
			}
		}
	}

	private void clearCute() {
		if (cuteAlive > 0) {
			for (CuteParticle p : cutePool) {
				p.alive = false;
			}
			cuteAlive = 0;
			cuteNext = 0;
		}
	}

	private void pop(LivingEntity target) {
		Vec3d spot = new Vec3d(target.getX(), target.getY() + target.getHeight() * 0.5 + (random.nextDouble() - 0.5) * 0.2, target.getZ());
		String word = WORDS[random.nextInt(WORDS.length)];
		int color = COLORS[random.nextInt(COLORS.length)];
		float tilt = (random.nextFloat() - 0.5f) * 16f;

		pops.add(new Pop(spot, word, color, tilt, System.currentTimeMillis(), (long) (textLifetime.getValue() * 1000.0)));
	}

	@Override
	public void onGameRender(GameRenderEvent event) {
		if (mc.player == null || mc.world == null) return;

		if (bloom.isEmpty() && pops.isEmpty() && cuteAlive <= 0) return;

		long now = System.currentTimeMillis();
		pops.removeIf(pop -> now - pop.born() >= pop.life());

		Camera camera = mc.gameRenderer.getCamera();
		if (camera == null) return;

		event.matrices.push();
		event.matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
		event.matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(camera.getYaw() + 180f));

		int start = custom.getValue() ? particleColor.getValue() : Theme.accent;
		int end = custom.getValue() ? start : gradient.getValue() ? Theme.flowEnd() : Theme.accent;

		bloom.draw(event.matrices, camera, speed.isMode(Speed.Slow) ? 0.1f : 0.95f, start, end, true);
		drawPops(event.matrices, camera, now);
		drawCute(event.matrices, camera, now);

		event.matrices.pop();
	}

	private void drawCute(MatrixStack matrices, Camera camera, long now) {
		if (cuteAlive <= 0) return;

		for (CuteParticle p : cutePool) {
			if (p.alive && now - p.born > CUTE_LIFETIME_MS) {
				killCute(p);
			}
		}
		if (cuteAlive <= 0) return;

		Vec3d eye = camera.getCameraPos();

		RenderUtils.drawLayer(cuteLayer(), buffer -> {
			for (int i = 0; i < cutePool.length; i++) {
				CuteParticle p = cutePool[i];
				if (!p.alive) continue;

				long age = now - p.born;
				double life = age / (double) CUTE_LIFETIME_MS;
				double t = age * 0.001;

				double px = p.x + p.vx * t + Math.sin(age * 0.002 + i * 1.7) * 0.05;
				double py = p.y + p.vy * t - 0.8 * t * t;
				double pz = p.z + p.vz * t + Math.cos(age * 0.0015 + i * 2.3) * 0.05;

				float alpha;
				if (life < 0.1) {
					double d = life * 10.0;
					d = d * d * (3.0 - 2.0 * d);
					alpha = (float) (0.1 + 0.9 * d);
				} else if (life > 0.7) {
					double d = (life - 0.7) / 0.3;
					d = d * d * (3.0 - 2.0 * d);
					alpha = (float) (1.0 - 0.9 * d);
				} else {
					alpha = 1.0f;
				}

				float r;
				float g;
				float b;
				switch (i & 3) {
					case 0 -> {
						r = 1.0f;
						g = 0.45f;
						b = 0.7f;
					}
					case 1 -> {
						r = 1.0f;
						g = 0.6f;
						b = 0.8f;
					}
					case 2 -> {
						r = 0.92f;
						g = 0.5f;
						b = 0.9f;
					}
					default -> {
						r = 1.0f;
						g = 0.75f;
						b = 0.88f;
					}
				}

				float size = p.size * alpha;
				if (size <= 0.0005f) continue;

				matrices.push();
				matrices.translate(px - eye.x, py - eye.y, pz - eye.z);
				matrices.multiply(camera.getRotation());
				matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) (t * 40.0 + i * 60.0)));

				Matrix4f matrix = matrices.peek().getPositionMatrix();
				switch (p.shape) {
					case 0 -> drawHeart(buffer, matrix, size, alpha, r, g, b);
					case 1 -> drawStar(buffer, matrix, size, alpha, r, g, b);
					case 2 -> drawCircle(buffer, matrix, size, alpha, r, g, b);
					default -> drawDiamond(buffer, matrix, size, alpha, r, g, b);
				}

				matrices.pop();
			}
		});
	}

	private void drawHeart(VertexConsumer buffer, Matrix4f matrix, float size, float alpha, float r, float g, float b) {
		double s = size / 16.0;
		drawHeartLayer(buffer, matrix, s * 1.2, (float) (s * 1.45), alpha * 0.125f, r, g, b);
		drawHeartLayer(buffer, matrix, s * 1.1, (float) (s * 1.15), alpha * 0.25f, r, g, b);
		drawHeartLayer(buffer, matrix, s, (float) (s * 0.85), alpha * 0.9f, r, g, b);
	}

	private void drawHeartLayer(VertexConsumer buffer, Matrix4f matrix, double scale, float halfWidth, float alpha, float r, float g, float b) {
		for (int i = 0; i < 20; i++) {
			double t = i * (Math.PI / 10.0);
			double sin = Math.sin(t);
			shapeX[i] = (float) (16.0 * sin * sin * sin * scale);
			shapeY[i] = (float) ((13.0 * Math.cos(t) - 5.0 * Math.cos(2.0 * t) - 2.0 * Math.cos(3.0 * t) - Math.cos(4.0 * t)) * scale);
		}
		emitClosedRibbon(buffer, matrix, 20, halfWidth, r, g, b, alpha);
	}

	private void drawStar(VertexConsumer buffer, Matrix4f matrix, float size, float alpha, float r, float g, float b) {
		double s = size / 16.0;
		drawStarLayer(buffer, matrix, s * 1.2, (float) (s * 1.45), alpha * 0.125f, r, g, b);
		drawStarLayer(buffer, matrix, s * 1.1, (float) (s * 1.15), alpha * 0.25f, r, g, b);
		drawStarLayer(buffer, matrix, s, (float) (s * 0.85), alpha * 0.9f, r, g, b);
	}

	private void drawStarLayer(VertexConsumer buffer, Matrix4f matrix, double scale, float halfWidth, float alpha, float r, float g, float b) {
		for (int i = 0; i < 8; i++) {
			double t = i * (Math.PI / 4.0) - (Math.PI / 2.0);
			double len = (i & 1) == 0 ? 12.0 : 5.0;
			shapeX[i] = (float) (Math.cos(t) * len * scale);
			shapeY[i] = (float) (Math.sin(t) * len * scale);
		}
		emitClosedRibbon(buffer, matrix, 8, halfWidth, r, g, b, alpha);
	}

	private void drawCircle(VertexConsumer buffer, Matrix4f matrix, float size, float alpha, float r, float g, float b) {
		double s = size / 16.0;
		drawCircleLayer(buffer, matrix, s * 1.3, alpha * 0.125f, r, g, b);
		drawCircleLayer(buffer, matrix, s * 1.15, alpha * 0.25f, r, g, b);
		drawCircleLayer(buffer, matrix, s, alpha * 0.9f, r, g, b);
	}

	private void drawCircleLayer(VertexConsumer buffer, Matrix4f matrix, double scale, float alpha, float r, float g, float b) {
		double radius = 8.0 * scale;
		for (int i = 0; i < 8; i++) {
			double t = i * (Math.PI / 4.0);
			shapeX[i] = (float) (Math.cos(t) * radius);
			shapeY[i] = (float) (Math.sin(t) * radius);
		}
		for (int q = 0; q < 4; q++) {
			int i0 = q * 2;
			int i1 = i0 + 1;
			int i2 = (i0 + 2) & 7;
			buffer.vertex(matrix, 0f, 0f, 0f).color(r, g, b, alpha);
			buffer.vertex(matrix, shapeX[i0], shapeY[i0], 0f).color(r, g, b, alpha);
			buffer.vertex(matrix, shapeX[i1], shapeY[i1], 0f).color(r, g, b, alpha);
			buffer.vertex(matrix, shapeX[i2], shapeY[i2], 0f).color(r, g, b, alpha);
		}
	}

	private void drawDiamond(VertexConsumer buffer, Matrix4f matrix, float size, float alpha, float r, float g, float b) {
		double s = size / 16.0;
		drawDiamondLayer(buffer, matrix, s * 1.2, (float) (s * 1.45), alpha * 0.125f, r, g, b);
		drawDiamondLayer(buffer, matrix, s * 1.1, (float) (s * 1.15), alpha * 0.25f, r, g, b);
		drawDiamondLayer(buffer, matrix, s, (float) (s * 0.85), alpha * 0.9f, r, g, b);
	}

	private void drawDiamondLayer(VertexConsumer buffer, Matrix4f matrix, double scale, float halfWidth, float alpha, float r, float g, float b) {
		float h = (float) (14.0 * scale);
		float w = (float) (8.0 * scale);
		shapeX[0] = 0f;
		shapeY[0] = h;
		shapeX[1] = w;
		shapeY[1] = 0f;
		shapeX[2] = 0f;
		shapeY[2] = -h;
		shapeX[3] = -w;
		shapeY[3] = 0f;
		emitClosedRibbon(buffer, matrix, 4, halfWidth, r, g, b, alpha);
	}

	private void emitClosedRibbon(VertexConsumer buffer, Matrix4f matrix, int count, float halfWidth, float r, float g, float b, float alpha) {
		for (int i = 0; i < count; i++) {
			int prev = (i + count - 1) % count;
			int next = (i + 1) % count;

			float e0x = shapeX[i] - shapeX[prev];
			float e0y = shapeY[i] - shapeY[prev];
			float len0 = MathHelper.sqrt(e0x * e0x + e0y * e0y);
			float n0x = len0 > 1e-6f ? -e0y / len0 : 0f;
			float n0y = len0 > 1e-6f ? e0x / len0 : 1f;

			float e1x = shapeX[next] - shapeX[i];
			float e1y = shapeY[next] - shapeY[i];
			float len1 = MathHelper.sqrt(e1x * e1x + e1y * e1y);
			float n1x = len1 > 1e-6f ? -e1y / len1 : n0x;
			float n1y = len1 > 1e-6f ? e1x / len1 : n0y;

			float mx = n0x + n1x;
			float my = n0y + n1y;
			float mLen = MathHelper.sqrt(mx * mx + my * my);
			if (mLen < 1e-5f) {
				offsetX[i] = n0x * halfWidth;
				offsetY[i] = n0y * halfWidth;
			} else {
				mx /= mLen;
				my /= mLen;
				float denom = Math.max(0.5f, mx * n0x + my * n0y);
				float miter = halfWidth / denom;
				offsetX[i] = mx * miter;
				offsetY[i] = my * miter;
			}
		}

		for (int i = 0; i < count; i++) {
			int next = (i + 1) % count;
			buffer.vertex(matrix, shapeX[i] + offsetX[i], shapeY[i] + offsetY[i], 0f).color(r, g, b, alpha);
			buffer.vertex(matrix, shapeX[i] - offsetX[i], shapeY[i] - offsetY[i], 0f).color(r, g, b, alpha);
			buffer.vertex(matrix, shapeX[next] - offsetX[next], shapeY[next] - offsetY[next], 0f).color(r, g, b, alpha);
			buffer.vertex(matrix, shapeX[next] + offsetX[next], shapeY[next] + offsetY[next], 0f).color(r, g, b, alpha);
		}
	}

	private static RenderLayer cuteLayer() {
		if (cuteLayer == null) {
			RenderPipeline pipeline = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.POSITION_COLOR_SNIPPET)
					.withLocation(Identifier.of("system", "pipeline/hitfx_cute"))
					.withBlend(BlendFunction.TRANSLUCENT)
					.withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST)
					.withDepthWrite(false)
					.withCull(false)
					.build());
			cuteLayer = RenderLayerAccessor.invokeOf("system_hitfx_cute", RenderSetup.builder(pipeline).build());
		}
		return cuteLayer;
	}

	private void drawPops(MatrixStack matrices, Camera camera, long now) {
		Vec3d eye = camera.getCameraPos();
		float height = WorldFont.height(Fonts.SUPERHERO);

		for (Pop pop : pops) {
			float t = MathHelper.clamp((now - pop.born()) / (float) pop.life(), 0f, 1f);
			float size = grow(t) * textSize.getValueFloat();
			if (size <= 0.001f) continue;

			Vec3d toCamera = eye.subtract(pop.spot());
			Vec3d at = toCamera.lengthSquared() < 1e-6 ? pop.spot() : pop.spot().add(toCamera.normalize().multiply(0.6));
			float scale = size / height;
			float gone = t < 0.75f ? 0f : (t - 0.75f) / 0.25f;
			float alpha = Math.min(MathHelper.clamp(t / 0.05f, 0f, 1f), 1f - gone * gone);

			matrices.push();
			matrices.translate(at.x - eye.x, at.y - eye.y, at.z - eye.z);
			matrices.multiply(camera.getRotation());
			matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(pop.tilt()));
			matrices.scale(scale, scale, scale);
			matrices.translate(-WorldFont.width(Fonts.SUPERHERO, pop.word()) / 2f, -height / 2f, 0f);

			WorldFont.outlined(Fonts.SUPERHERO, matrices, pop.word(), Theme.fade(pop.color(), alpha), OUTLINE);

			matrices.pop();
		}
	}

	private static float grow(float t) {
		if (t < 0.18f) return smooth(t / 0.18f) * 1.06f;
		if (t < 0.35f) return 1.06f - smooth((t - 0.18f) / 0.17f) * 0.06f;
		if (t < 0.82f) return 1f;
		return 1f - smooth((t - 0.82f) / 0.18f);
	}

	private static float smooth(float k) {
		return k * k * (3f - 2f * k);
	}

	private record Pop(Vec3d spot, String word, int color, float tilt, long born, long life) {
	}

	private static final class CuteParticle {
		byte shape;
		double x, y, z;
		double vx, vy, vz;
		float size;
		boolean alive;
		long born;
	}
}
