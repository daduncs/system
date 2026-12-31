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
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.utils.EncryptedString;
import net.minecraft.server.network.ServerPlayerEntity;

public final class NoDamage extends Module implements TickListener {

	private final bool fallOnly = new bool(EncryptedString.of("Fall Only"), false);

	public NoDamage() {
		super(EncryptedString.of("NoDamage") ,("0 damage from falling"), -1, Category.MISC);
		setTag(EncryptedString.of("Single-player"));

		addSettings(fallOnly);
	}

	@Override
	public void onEnable() {
		eventManager.add(TickListener.class, this);
		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(TickListener.class, this);

		if (mc.player != null && mc.isInSingleplayer()) applyProtection(false);

		super.onDisable();
	}

	@Override
	public void onTick() {
		if (mc.player == null || !mc.isInSingleplayer())
			return;

		applyProtection(!fallOnly.getValue());
	}

	private void applyProtection(boolean full) {
		mc.player.fallDistance = 0;
		mc.player.setInvulnerable(full || mc.player.getAbilities().invulnerable);
		var server = mc.getServer();
		if (server == null) return;
		var id = mc.player.getUuid();
		server.execute(() -> {
			ServerPlayerEntity player = server.getPlayerManager().getPlayer(id);
			if (player == null) return;
			player.fallDistance = 0;
			player.setInvulnerable(full || player.getAbilities().invulnerable);
		});
	}
}
