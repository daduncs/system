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
import dlindustries.uk.daduncs.managers.LowPriorityCoordinator;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.modules.render.Freecam;
import dlindustries.uk.daduncs.utils.EncryptedString;
import net.minecraft.entity.effect.StatusEffects;

public final class Sprint extends Module {
    public static boolean suppressed = false;

    public Sprint() {
        super(EncryptedString.of("Sprint"), EncryptedString.of("Keeps you sprinting at all times"), -1, Category.SWORD);
    }

    public boolean wantsSprint() {
        if (suppressed || !isEnabled() || mc.player == null || mc.options == null || mc.currentScreen != null
                || mc.getOverlay() != null || !mc.isWindowFocused()
                || !mc.player.isAlive() || mc.player.isDead() || mc.player.isSpectator()
                || LowPriorityCoordinator.isBlockingManualInput()
                || LowPriorityCoordinator.isSuppressingMovementForChat()) return false;
        Freecam freecam = System.INSTANCE != null && System.INSTANCE.getModuleManager() != null
                ? System.INSTANCE.getModuleManager().getModule(Freecam.class) : null;
        if (freecam != null && freecam.isEnabled()) return false;
        if (!mc.options.forwardKey.isPressed() || mc.options.backKey.isPressed()) return false;
        if (mc.player.isSneaking()) return false;
        if (mc.player.horizontalCollision) return false;

        if (mc.player.getHungerManager() != null && !mc.player.getHungerManager().canSprint()) {
            if (!mc.player.getAbilities().allowFlying) {
                return false;
            }
        }

        if (mc.player.hasStatusEffect(StatusEffects.BLINDNESS)) {
            return false;
        }

        if (mc.player.hasVehicle()) {
            return false;
        }

        return true;
    }
}
