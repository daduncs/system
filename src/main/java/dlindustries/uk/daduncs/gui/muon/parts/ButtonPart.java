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

package dlindustries.uk.daduncs.gui.muon.parts;

import dlindustries.uk.daduncs.gui.Theme;
import dlindustries.uk.daduncs.gui.muon.Skin;
import dlindustries.uk.daduncs.module.setting.button;
import dlindustries.uk.daduncs.utils.Sounds;
import net.minecraft.client.gui.DrawContext;
import org.lwjgl.glfw.GLFW;

public final class ButtonPart extends Part<button> {

	private static final float CHIP = 11;
	private static final float PAD = 5;

	public ButtonPart(button setting) {
		super(setting);
	}

	@Override
	public float wide() {
		String label = setting.getButtonLabel().toLowerCase();
		return labelWidth(name()) + LABEL_GAP + Math.max(28f, Skin.tinyWidth(label) + PAD * 2);
	}

	@Override
	public void render(DrawContext context, float delta, float alpha, int accent) {
		label(context, name(), alpha);

		String text = setting.getButtonLabel().toLowerCase();
		float width = Math.max(28f, Skin.tinyWidth(text) + PAD * 2);
		float chipX = rect.right() - width;
		float chipY = rect.centerY() - CHIP / 2;

		boolean feedback = setting.isShowingFeedback();
		int bg = feedback ? Theme.fade(accent, alpha * 0.28f) : Skin.black(alpha * 0.32f);
		int fg = feedback ? Theme.fade(accent, alpha) : Skin.white(alpha * 0.9f);

		Skin.fill(context, chipX, chipY, width, CHIP, 3.5f, bg);
		Skin.tiny(context, text, chipX + (width - Skin.tinyWidth(text)) / 2f, rect.centerY(), fg);
	}

	@Override
	public boolean click(double mouseX, double mouseY, int button) {
		if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
		setting.trigger();
		Sounds.play(Sounds.CLICK, 1f, 1.2f);
		return true;
	}
}
