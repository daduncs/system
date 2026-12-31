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

package dlindustries.uk.daduncs.module.modules.render;

import dlindustries.uk.daduncs.System;
import dlindustries.uk.daduncs.event.events.HudListener;
import dlindustries.uk.daduncs.font.Fonts;
import dlindustries.uk.daduncs.font.GlyphPageFontRenderer;
import dlindustries.uk.daduncs.gui.Anim;
import dlindustries.uk.daduncs.gui.Frame;
import dlindustries.uk.daduncs.gui.HudEditor;
import dlindustries.uk.daduncs.gui.Theme;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.modules.client.ClickGUI;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.mode;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.render.Render2D;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.utils.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import org.joml.Matrix3x2fStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ModuleHud extends Module implements HudListener {

	public enum Face {
		Default, Chakra, Rajdhani, Titillium, Michroma, Poppins, Product_Sans, Unbounded
	}

	private record Label(Module module, String suffix, float suffixWidth, float width) {}

	private static final float ROUND = 2f;
	private static final int SNAP = 3;

	private final mode<Face> font = new mode<>(EncryptedString.of("Font"), Face.Product_Sans, Face.class);
	private final bool compact = new bool(EncryptedString.of("Compact"), true);
	private final bool modes = new bool(EncryptedString.of("Show Modes"), true).setVisibility(compact::getValue);
	private final bool gradient = new bool(EncryptedString.of("Gradient"), true);
	private final bool outline = new bool(EncryptedString.of("Outline"), false);
	private final number thickness = new number(EncryptedString.of("Outline Thickness"), 1, 5, 1, 1).setVisibility(outline::getValue);
	private final bool outlineGradient = new bool(EncryptedString.of("Outline Gradient"), true).setVisibility(outline::getValue);
	private final number shadow = new number(EncryptedString.of("Shadow"), 0, 10, 10, 1);
	private final number padding = new number(EncryptedString.of("Padding Y"), 0, 10, 4, 1);
	private final number paddingX = new number(EncryptedString.of("Padding X"), 0, 10, 4, 1);
	private final number speed = new number(EncryptedString.of("Speed"), 1, 20, 13, 1);
	private final number size = new number(EncryptedString.of("Size"), 50, 200, 95, 5);

	private final Map<Module, Anim> slide = new HashMap<>();
	private final List<Module> showing = new ArrayList<>();

	private float drift;

	private static final int DEFAULT_X = 809;
	private static final int DEFAULT_Y = 20;

	public void applyDefaults() {
		HudEditor.place(this, DEFAULT_X, DEFAULT_Y);
		if (!isEnabled()) setEnabled(true);
	}

	public ModuleHud() {
		super(EncryptedString.of("Module Hud"),
				EncryptedString.of("Lists what you have on"),
				-1,
				Category.RENDER);
		addSettings(font, gradient, outline, thickness, outlineGradient, shadow, padding, paddingX, speed, size, compact, modes);
		HudEditor.register(this);
	}

	@Override
	public void onEnable() {
		eventManager.add(HudListener.class, this);
		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(HudListener.class, this);
		slide.clear();
		showing.clear();
		super.onDisable();
	}

	@Override
	public void onRenderHud(HudEvent event) {
		DrawContext context = event.context;
		float rate = speed.getValueFloat();

		sync();

		GlyphPageFontRenderer face = face();
		boolean dense = compact.getValue();
		int row = dense ? 8 + Math.round(padding.getValueFloat() / 2f) : (face == null ? 10 : 9) + padding.getValueInt();
		float inset = dense ? paddingX.getValueFloat() * 0.625f : paddingX.getValueInt();

		drift = (drift + Frame.delta() * rate * 0.06f) % 1f;

		List<Label> visible = new ArrayList<>(showing.size());
		for (Module module : showing) {
			Anim anim = slide.get(module);
			anim.updateWithSpeed(rate);
			if (anim.get() <= 0.01f) continue;

			CharSequence name = module.getName();
			String suffix = dense && modes.getValue() ? modeLabel(module) : "";
			float extra = suffix.isEmpty() ? 0 : 3f + face.getInkWidth(suffix);
			float width = face == null ? TextRenderer.smallWidth(name) : face.getInkWidth(name);
			visible.add(new Label(module, suffix, extra, width + extra));
		}
		visible.sort(Comparator.comparingDouble(Label::width).reversed());

		float scale = size.getValueFloat() / 100f;
		int widest = visible.isEmpty() ? 40 : (int) Math.ceil(visible.getFirst().width() + inset * 2);
		int screen = mc.getWindow().getScaledWidth();
		int scaledWidth = (int) Math.ceil(widest * scale);
		if (!HudEditor.placed(this)) HudEditor.place(this, DEFAULT_X, DEFAULT_Y);
		int base = HudEditor.layoutX(this, screen, scaledWidth, dense, !visible.isEmpty());
		int top = HudEditor.y(this, DEFAULT_Y);
		if (top == DEFAULT_Y && HudEditor.x(this, DEFAULT_X) == DEFAULT_X)
			top = HudEditor.belowWatermark(base, top, scaledWidth);
		HudEditor.push(context, scale, base, top);
		if (visible.isEmpty()) {
			HudEditor.bounds(this, base, top, widest, row);
			HudEditor.pop(context);
			return;
		}

		List<float[]> shape = new ArrayList<>();

		float offset = top;
		int previous = 0;
		for (Label label : visible) {
			float shown = slide.get(label.module()).get();
			int width = (int) Math.ceil(label.width() + inset * 2);
			if (previous > 0 && previous - width < (dense ? 2 : SNAP))
				width = previous;
			previous = width;

			float tall = row * shown;

			shape.add(new float[]{base - 6f * (1f - shown), offset, width, shown, tall});

			offset += tall;
		}

		boolean mirror = base + widest * scale / 2f > screen / 2f;
		float axis = base + widest / 2f;

		List<float[]> runs = new ArrayList<>();

		int start = 0;
		while (start < visible.size()) {
			int end = start;
			while (end + 1 < visible.size() && aligned(shape.get(start), shape.get(end + 1)))
				end++;

			float[] run = shape.get(start);
			runs.add(new float[]{run[0], run[1], run[2], shape.get(end)[1] + shape.get(end)[4] - run[1], run[3]});

			start = end + 1;
		}

		Matrix3x2fStack matrices = context.getMatrices();

		if (mirror) {
			matrices.pushMatrix();
			matrices.translate(axis, 0f);
			matrices.scale(-1f, 1f);
			matrices.translate(-axis, 0f);
		}

		float strength = shadow.getValueFloat() / 10f;
		if (strength > 0f) {
			for (float[] run : runs)
				Render2D.drawHudShadow(context, run[0], run[1], run[2], run[3], ROUND, strength * run[4]);
		}

		for (int i = 0; i < runs.size(); i++) {
			float[] run = runs.get(i);
			float above = i > 0 ? runs.get(i - 1)[2] : 0f;
			float below = i < runs.size() - 1 ? runs.get(i + 1)[2] : 0f;

			if (ClickGUI.hudGlass.getValue())
				Render2D.drawStairGlass(context, run[0], run[1], run[2], run[3], above, below, ROUND, 26f, 0x80101014, run[4]);
			else Render2D.drawStair(context, run[0], run[1], run[2], run[3], above, below, ROUND,
					dense ? 12f : Theme.BLUR, dense ? Theme.fade(Theme.card, 0.86f) : 0xD0121216, run[4]);

			if (dense && !outline.getValue()) {
				int edge = Theme.fade(Theme.divider, run[4]);
				Render2D.drawStairOutline(context, run[0], run[1], run[2], run[3], above, below, ROUND, 0.5f, edge);
			}
		}

		if (outline.getValue())
			for (int i = 0; i < runs.size(); i++) {
				float[] run = runs.get(i);
				float above = i > 0 ? runs.get(i - 1)[2] : 0f;
				float below = i < runs.size() - 1 ? runs.get(i + 1)[2] : 0f;

				int upper = outlineGradient.getValue() ? shade((run[1] - top) / (offset - top)) : Theme.accent;
				int lower = outlineGradient.getValue() ? shade((run[1] + run[3] - top) / (offset - top)) : Theme.accent;

				Render2D.drawStairOutline(context, run[0], run[1], run[2], run[3], above, below, ROUND,
						thickness.getValueFloat(), Theme.fade(upper, run[4]), Theme.fade(lower, run[4]));
			}

		if (mirror)
			matrices.popMatrix();

		for (int i = 0; i < visible.size(); i++) {
			float[] slot = shape.get(i);

			if (slot[3] < 0.6f)
				continue;

			float span = (slot[1] + slot[4] * 0.5f - top) / (offset - top);
			int colour = gradient.getValue() ? shade(span) : Theme.text;

			Label label = visible.get(i);
			float x = mirror ? 2f * axis - slot[0] - inset - label.width() : slot[0] + inset;
			float center = slot[1] + slot[4] * 0.5f;
			float alpha = (slot[3] - 0.6f) / 0.4f;
			int color = Theme.fade(colour, alpha);
			CharSequence name = label.module().getName();
			if (face == null)
				TextRenderer.drawSmall(name, context, Math.round(x), Math.round(center - 2f), color);
			else {
				float y = center - face.getFontHeight() * 0.5f;
				face.drawString(context, name, x - face.getInkLeft(name), y, color);
				if (!label.suffix().isEmpty()) {
					float sx = x + label.width() - label.suffixWidth() + 3f;
					face.drawString(context, label.suffix(), sx - face.getInkLeft(label.suffix()), y, Theme.fade(Theme.text, alpha));
				}
			}
		}

		HudEditor.bounds(this, base, top, widest, Math.max(row, (int) (offset - top)));
		HudEditor.pop(context);
	}

	private String modeLabel(Module module) {
		if (module == this) return "";
		mode<?> firstVisible = null;
		for (var setting : module.getSettings()) {
			if (!(setting instanceof mode<?> choice) || !choice.isVisible()) continue;
			if ("Mode".contentEquals(choice.getName())) return choice.getModeLabel();
			if (firstVisible == null) firstVisible = choice;
		}
		return firstVisible == null ? "" : firstVisible.getModeLabel();
	}

	private GlyphPageFontRenderer face() {
		if (compact.getValue() && font.isMode(Face.Default)) return Fonts.PRODUCT_SANS_REGULAR_16;
		return switch (font.getMode()) {
			case Default -> ClickGUI.modern.getValue() ? Fonts.SMALL : null;
			case Chakra -> Fonts.CHAKRA;
			case Rajdhani -> Fonts.RAJDHANI;
			case Titillium -> Fonts.TITILLIUM;
			case Michroma -> Fonts.MICHROMA;
			case Poppins -> Fonts.POPPINS;
			case Product_Sans -> Fonts.PRODUCT_SANS_MEDIUM_18;
			case Unbounded -> Fonts.SMALL;
		};
	}

	private int shade(float span) {
		float wave = 0.5f + 0.5f * (float) Math.cos((span * 0.8f - drift) * Math.PI * 2);
		int from = Theme.accent;
		int to = Theme.flowEnd();

		int contrast = 0;
		for (int shift = 0; shift <= 16; shift += 8)
			contrast += Math.abs(((from >> shift) & 255) - ((to >> shift) & 255));
		if (contrast < 120)
			to = Theme.lerp(to, Theme.muted, 0.65f * (1f - contrast / 120f));
		return Theme.lerp(from, to, wave);
	}

	private static boolean aligned(float[] run, float[] row) {
		return run[2] == row[2] && Math.abs(run[3] - row[3]) < 0.01f;
	}

	private void sync() {
		List<Module> enabled = System.INSTANCE.getModuleManager().getEnabledModules();

		for (Module module : enabled)
			if (!slide.containsKey(module)) {
				slide.put(module, new Anim(0f));
				showing.add(module);
			}

		for (Module module : showing)
			slide.get(module).to(enabled.contains(module) ? 1f : 0f);

		showing.removeIf(module -> {
			Anim anim = slide.get(module);
			boolean gone = !enabled.contains(module) && anim.get() <= 0.01f;

			if (gone)
				slide.remove(module);

			return gone;
		});
	}
}
