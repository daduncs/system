package dlindustries.uk.daduncs.module.modules.render;

import dlindustries.uk.daduncs.gui.Theme;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectCategory;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.registry.entry.RegistryEntry;

final class EffectFlash {
	static final int RED = 0xFFFF626B;
	static final int GREEN = 0xFF65F59B;

	private EffectFlash() {}

	private static boolean expiring(int ticks) {
		return ticks > 0 && ticks <= 60;
	}

	static int opponent(RegistryEntry<StatusEffect> type, int ticks) {
		if (!expiring(ticks)) return 0;

		if (type.equals(StatusEffects.SLOW_FALLING)) return RED;
		return switch (type.value().getCategory()) {
			case HARMFUL -> RED;
			case BENEFICIAL -> GREEN;
			default -> 0;
		};
	}

	static int self(RegistryEntry<StatusEffect> type, int ticks) {
		return expiring(ticks) && type.value().getCategory() == StatusEffectCategory.BENEFICIAL ? RED : 0;
	}

	static int tint(int base, int flash, int ticks) {
		if (flash == 0) return base;

		return Theme.lerp(base, flash, 0.5f + 0.5f * (float) Math.cos(ticks * Math.PI / 6.0));
	}
}
