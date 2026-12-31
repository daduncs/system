package dlindustries.uk.daduncs.module.modules.render;

import com.google.common.collect.MapMaker;
import dlindustries.uk.daduncs.mixin.LivingEntityAccessor;
import dlindustries.uk.daduncs.utils.Utils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectCategory;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.thrown.PotionEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.network.packet.s2c.play.EntityAttributesS2CPacket;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.particle.TintedParticleEffect;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.EntityHitResult;

import java.util.*;

public final class DrainTracker {
	record Row(RegistryEntry<StatusEffect> type, String label, String badge, String value, int ticks) {}
	record Panel(PlayerEntity player, String name, List<Row> rows) {}
	record Shot(int tick, int color, List<StatusEffectInstance> effects) {}
	private static final Identifier SPEED = Identifier.ofVanilla("effect.speed");
	private static final Map<PlayerEntity, Integer> speeds = new MapMaker().weakKeys().makeMap();
	private final MinecraftClient mc = MinecraftClient.getInstance();
	private final List<Shot> shots = new ArrayList<>();
	private final Map<ArrowEntity, Shot> arrows = new IdentityHashMap<>();
	private final Set<PotionEntity> throwsSeen = Collections.newSetFromMap(new IdentityHashMap<>());
	private final Map<PlayerEntity, Opponent> opponents = new IdentityHashMap<>();
	private final Map<Object, RegistryEntry<StatusEffect>> particles = new HashMap<>();
	private PlayerEntity focus;
	private PlayerEntity dismissed;
	private Object world;
	private Panel panel;

	private static final class Opponent {
		final Map<RegistryEntry<StatusEffect>, DrainRules.Hit> hits = new LinkedHashMap<>();
		int thrownUntil;
		final Set<RegistryEntry<StatusEffect>> thrownBuffs = new HashSet<>();
		final DrainRules.Milk milk = new DrainRules.Milk();
		Hand hand;
		int lastContact;
	}

	public static void attributes(EntityAttributesS2CPacket packet) {
		var mc = MinecraftClient.getInstance();
		if (mc.world == null || !(mc.world.getEntityById(packet.getEntityId()) instanceof PlayerEntity player)
				|| player == mc.player) return;
		for (var entry : packet.getEntries()) {
			if (!entry.attribute().equals(EntityAttributes.MOVEMENT_SPEED)) continue;
			speeds.put(player, speedLevel(entry.modifiers()));
		}
	}

	static int speedLevel(Collection<EntityAttributeModifier> modifiers) {
		for (var modifier : modifiers) {
			if (modifier.id().equals(SPEED))
				return modifier.operation() == EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
						? DrainRules.speedLevel(modifier.value()) : -1;
		}
		return 0;
	}

	void reset() {
		shots.clear();
		arrows.clear();
		throwsSeen.clear();
		opponents.clear();
		focus = dismissed = null;
		panel = null;
		world = mc.world;
	}

	private boolean ready() {
		if (world != mc.world) reset();
		return mc.world != null && mc.player != null;
	}

	private boolean opponent(Entity entity) {
		return entity instanceof PlayerEntity player && player != mc.player && player.isAlive()
				&& !player.isRemoved() && !player.isSpectator()
				&& !dlindustries.uk.daduncs.System.INSTANCE.getFriendManager().isFriend(player);
	}

	private Opponent contact(PlayerEntity player, boolean select) {
		Opponent data = opponents.computeIfAbsent(player, ignored -> new Opponent());
		data.lastContact = mc.player.age;
		if (select || focus == null) focus = player;
		if (player == dismissed) dismissed = null;
		return data;
	}

	void sent(Object packet) {
		if (!mc.isOnThread() || !ready()) return;
		if (packet instanceof PlayerActionC2SPacket action
				&& action.getAction() == PlayerActionC2SPacket.Action.RELEASE_USE_ITEM) {
			ItemStack weapon = mc.player.getActiveItem();
			if (weapon.isOf(Items.BOW) && mc.player.getItemUseTime() >= 3)
				remember(mc.player.getProjectileType(weapon));
		} else if (packet instanceof PlayerInteractItemC2SPacket use) {
			var loaded = mc.player.getStackInHand(use.getHand()).get(DataComponentTypes.CHARGED_PROJECTILES);
			if (loaded != null) loaded.getProjectiles().forEach(this::remember);
		}
	}

	static Shot read(ItemStack stack, int now) {
		var contents = stack.get(DataComponentTypes.POTION_CONTENTS);
		if (contents == null) return null;
		List<StatusEffectInstance> effects = new ArrayList<>();
		contents.forEachEffect(effects::add, stack.getOrDefault(DataComponentTypes.POTION_DURATION_SCALE, 1f));
		return new Shot(now, contents.getColor(), effects);
	}

	private void remember(ItemStack stack) {
		Shot shot = read(stack, mc.player.age);
		if (shot != null) shots.add(shot);
	}

	void metadata(int id) {
		if (!ready()) return;
		Entity entity = mc.world.getEntityById(id);
		if (entity instanceof ArrowEntity arrow && arrow.getOwner() == mc.player && arrow.getColor() != -1
				&& !arrows.containsKey(arrow)) {
			Shot actual = read(arrow.getItemStack(), mc.player.age);
			Shot match = null;
			boolean ambiguous = false;
			for (Shot shot : shots) {
				if (shot.color != arrow.getColor()) continue;
				if (match == null) match = shot;
				else if (!match.effects.equals(shot.effects)) ambiguous = true;
			}
			if (ambiguous) shots.removeIf(shot -> shot.color == arrow.getColor());
			else if (match != null) shots.remove(match);
			if (actual != null && actual.color == arrow.getColor()) arrows.put(arrow, actual);
			else if (match != null && !ambiguous) arrows.put(arrow, match);
		} else if (entity instanceof PotionEntity potion && potion.getOwner() instanceof PlayerEntity owner
				&& opponent(owner) && !throwsSeen.contains(potion)) {
			Shot shot = read(potion.getStack(), mc.player.age);
			if (shot == null) return;
			throwsSeen.add(potion);
			for (var effect : shot.effects) {
				var type = effect.getEffectType();
				if (type.value().getCategory() != StatusEffectCategory.BENEFICIAL) continue;
				Opponent data = contact(owner, false);
				data.thrownUntil = mc.player.age + 60;
				data.thrownBuffs.add(type);
			}
		}
	}

	void damage(int victimId, int causeId, int directId) {
		if (!ready()) return;
		Entity victim = mc.world.getEntityById(victimId);
		Entity source = mc.world.getEntityById(causeId);
		if (victim == mc.player && opponent(source)) contact((PlayerEntity) source, false);
		if (source != mc.player || !opponent(victim)) return;
		PlayerEntity player = (PlayerEntity) victim;
		Opponent data = contact(player, true);
		if (!(mc.world.getEntityById(directId) instanceof ArrowEntity arrow) || arrow.getOwner() != mc.player) return;
		Shot shot = arrows.get(arrow);
		if (shot == null || arrow.getColor() != shot.color) return;
		var active = activeEffects(player);
		for (var effect : shot.effects) {
			var type = effect.getEffectType();
			if (type.value().isInstant() || effect.getDuration() == 0) continue;
			var previous = data.hits.get(type);
			int now = mc.player.age;
			if (previous != null && previous.amplifier == effect.getAmplifier()
					&& (previous.duration == -1 || !effect.isInfinite() && previous.remaining(now) >= effect.getDuration()))
				continue;
			data.hits.put(type, new DrainRules.Hit(now, effect.getDuration(), effect.getAmplifier(),
					active.contains(type), previous));
		}
	}

	static Object signature(ParticleEffect particle) {
		if (particle instanceof TintedParticleEffect tint && tint.getType() == ParticleTypes.ENTITY_EFFECT)
			return Math.round(tint.getRed() * 255) << 16 | Math.round(tint.getGreen() * 255) << 8
					| Math.round(tint.getBlue() * 255);
		return particle.getType();
	}

	private Set<RegistryEntry<StatusEffect>> activeEffects(PlayerEntity player) {
		if (particles.isEmpty()) {
			Registries.STATUS_EFFECT.streamEntries().forEach(type -> {
				Object key = signature(type.value().createParticle(new StatusEffectInstance(type)));
				particles.put(key, particles.containsKey(key) ? null : type);
			});
		}
		Set<RegistryEntry<StatusEffect>> active = new LinkedHashSet<>();
		for (var effect : player.getStatusEffects()) active.add(effect.getEffectType());
		for (var particle : player.getDataTracker().get(LivingEntityAccessor.getPotionSwirls())) {
			var type = particles.get(signature(particle));
			if (type != null) active.add(type);
		}
		return active;
	}

	void status(Entity entity, int status) {
		if (!(entity instanceof PlayerEntity player) || !opponents.containsKey(player)) return;
		if (status == 9 && player.getActiveItem().isOf(Items.MILK_BUCKET)) clear(player, true);
		if (status == 3 || status == 35) clear(player, false);
	}

	private void clear(PlayerEntity player, boolean milk) {
		opponents.remove(player);
		if (focus == player) {
			panel = null;
			focus = null;
		}
		dismissed = player;
		if (milk) Utils.sendNotification(player.getName().getString() + " drank milk");
	}

	void tick() {
		if (!ready() || !mc.player.isAlive()) {
			reset();
			return;
		}
		int now = mc.player.age;
		shots.removeIf(shot -> now - shot.tick > 30);
		arrows.keySet().removeIf(Entity::isRemoved);
		throwsSeen.removeIf(Entity::isRemoved);
		PlayerEntity aimed = mc.crosshairTarget instanceof EntityHitResult hit && opponent(hit.getEntity())
				? (PlayerEntity) hit.getEntity() : null;
		if (aimed != dismissed) dismissed = null;
		if (aimed != null && aimed != dismissed) contact(aimed, true);

		for (var player : List.copyOf(opponents.keySet())) {
			Opponent data = opponents.get(player);
			if (!opponent(player)) {
				clear(player, false);
				continue;
			}
			boolean drinking = player.isUsingItem() && player.getActiveItem().isOf(Items.MILK_BUCKET);
			if (drinking) data.hand = player.getActiveHand();
			boolean empty = data.hand != null && player.getStackInHand(data.hand).isOf(Items.BUCKET);
			boolean gone = player.getStatusEffects().isEmpty()
					&& player.getDataTracker().get(LivingEntityAccessor.getPotionSwirls()).isEmpty();
			if (data.milk.update(now, drinking, player.getItemUseTimeLeft(), empty, gone)) {
				clear(player, true);
				continue;
			}
			var active = activeEffects(player);
			data.hits.entrySet().removeIf(e -> !e.getValue().keep(now, active.contains(e.getKey())));
			if (now >= data.thrownUntil) data.thrownBuffs.retainAll(active);
			if (!drinking && data.hits.isEmpty() && data.thrownBuffs.isEmpty() && now - data.lastContact > 160)
				clear(player, false);
		}
		if (focus == null && !opponents.isEmpty())
			focus = Collections.max(opponents.keySet(), Comparator.comparingInt(p -> opponents.get(p).lastContact));
		panel = focus == null ? null : build(focus, opponents.get(focus), now);
	}

	Panel panel() {
		return panel;
	}

	private Panel build(PlayerEntity player, Opponent data, int now) {
		var active = activeEffects(player);
		List<Row> rows = new ArrayList<>();
		int speedLevel = speeds.getOrDefault(player, 0);
		if (active.remove(StatusEffects.SPEED) || speedLevel > 0) {
			rows.add(row(StatusEffects.SPEED, player.getStatusEffect(StatusEffects.SPEED),
					data.hits.get(StatusEffects.SPEED), speedLevel, now));
		}
		for (var type : active) {
			if (type.value().isInstant()) continue;
			rows.add(row(type, player.getStatusEffect(type), data.hits.get(type), 0, now));
		}
		return rows.isEmpty() ? null : new Panel(player, player.getName().getString(), rows);
	}

	static Row row(RegistryEntry<StatusEffect> type, StatusEffectInstance exact, DrainRules.Hit hit, int level, int now) {
		int ticks = exact != null ? exact.getDuration() : hit != null ? hit.timedTicks(now) : 0;
		if (exact != null) level = exact.getAmplifier() + 1;
		String time = exact != null ? DrainRules.timer(ticks) : hit != null ? hit.label(now) : "Active";
		String badge = switch (level) {
			case 1 -> type.equals(StatusEffects.SPEED) ? "I" : "";
			case 2 -> "II";
			case 3 -> "III";
			case 4 -> "IV";
			case 5 -> "V";
			default -> level > 5 ? Integer.toString(level) : "";
		};
		return new Row(type, type.value().getName().getString(), badge, time, ticks);
	}
}
