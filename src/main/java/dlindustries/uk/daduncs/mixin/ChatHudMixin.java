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

package dlindustries.uk.daduncs.mixin;

import dlindustries.uk.daduncs.module.modules.misc.NameHider;
import dlindustries.uk.daduncs.utils.LocalChat;
import net.minecraft.client.gui.hud.ChatHudLine;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.gui.hud.MessageIndicator;
import net.minecraft.network.message.MessageSignatureData;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import static dlindustries.uk.daduncs.System.mc;

@Mixin(ChatHud.class)
public abstract class ChatHudMixin implements LocalChat {
	@Shadow protected abstract void addVisibleMessage(ChatHudLine line);
	@Shadow protected abstract void addMessage(ChatHudLine line);

	@Override
	public void system$addLocalMessage(Text message) {
		MessageIndicator indicator = mc.isConnectedToLocalServer()
				? MessageIndicator.singlePlayer() : MessageIndicator.system();
		ChatHudLine line = new ChatHudLine(mc.inGameHud.getTicks(), NameHider.hide(message), null, indicator);
		addVisibleMessage(line);
		addMessage(line);
	}

	@ModifyVariable(method = "addMessage(Lnet/minecraft/text/Text;Lnet/minecraft/network/message/MessageSignatureData;Lnet/minecraft/client/gui/hud/MessageIndicator;)V", at = @At("HEAD"), argsOnly = true)
	private Text onMessage(Text value, Text message, MessageSignatureData signature, MessageIndicator indicator) {
		return NameHider.hide(value);
	}
}
