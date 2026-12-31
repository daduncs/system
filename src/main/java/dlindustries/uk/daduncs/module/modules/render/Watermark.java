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
import dlindustries.uk.daduncs.gui.Frame;
import dlindustries.uk.daduncs.gui.HudEditor;
import dlindustries.uk.daduncs.gui.Theme;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.module.Module;
import dlindustries.uk.daduncs.module.modules.client.ClickGUI;
import dlindustries.uk.daduncs.module.modules.misc.NameHider;
import dlindustries.uk.daduncs.module.setting.bool;
import dlindustries.uk.daduncs.module.setting.mode;
import dlindustries.uk.daduncs.module.setting.number;
import dlindustries.uk.daduncs.utils.EncryptedString;
import dlindustries.uk.daduncs.render.Render2D;
import dlindustries.uk.daduncs.utils.TextRenderer;
import net.minecraft.client.gui.DrawContext;

public final class Watermark extends Module implements HudListener {

	private static final CharSequence LABEL = EncryptedString.of("SYSTEM");

	public enum Style {
		V1, V2, V3
	}

	private final mode<Style> style = new mode<>(EncryptedString.of("Style"), Style.V3, Style.class);
	private final Detail username = new Detail("Username");
	private final Detail clientUrl = new Detail("Client URL");
	private final Detail frameRate = new Detail("FPS");
	private final number size = new number(EncryptedString.of("Size"), 50, 200, 100, 5);
	private final number shadow = new number(EncryptedString.of("Shadow"), 0, 10, 6, 1);
	private final number speed = new number(EncryptedString.of("Speed"), 1, 20, 20, 1);
	private float drift;

	public Watermark() {
		super(EncryptedString.of("Watermark"),
				EncryptedString.of("Shows the client name"),
				-1,
				Category.RENDER);
		addSettings(style, username.toggle, clientUrl.toggle, frameRate.toggle, size, shadow, speed);
		HudEditor.register(this);
	}

	@Override
	public void onEnable() {
		resetDetails();
		eventManager.add(HudListener.class, this);
		super.onEnable();
	}

	@Override
	public void onDisable() {
		eventManager.remove(HudListener.class, this);
		super.onDisable();
	}

	@Override
	public void onRenderHud(HudEvent event) {
		DrawContext context = event.context;
		int x = HudEditor.x(this, 8);
		int y = HudEditor.y(this, 8);

		HudEditor.push(context, size.getValueFloat() / 100f, x, y);
		drift = (drift + Frame.delta() * (float) speed.getValue() * 0.02f) % 1f;
		if (!style.isMode(Style.V3)) resetDetails();

		if (!style.isMode(Style.V1)) {
			if (style.isMode(Style.V3)) renderV3(context, x, y);
			else renderPill(context, x, y);
			HudEditor.pop(context);
			return;
		}

		int width = TextRenderer.boldWidth(LABEL);
		int tall = TextRenderer.boldHeight();
		HudEditor.bounds(this, x, y + 7, width, tall);

		float strength = shadow.getValueFloat() / 10f;
		if (strength > 0f) {
			int sx = x;
			for (int i = 0; i < LABEL.length(); i++) {
				String letter = String.valueOf(LABEL.charAt(i));
				int ink = Theme.fade(0xB0000000, strength);
				if (ClickGUI.modern.getValue())
					TextRenderer.drawBoldGlow(letter, context, sx, y + 17, ink, 6f);
				else
					TextRenderer.drawBold(letter, context, sx, y + 17, ink);
				sx += TextRenderer.boldWidth(letter);
			}
		}

		int cursor = x;
		for (int i = 0; i < LABEL.length(); i++) {
			String letter = String.valueOf(LABEL.charAt(i));
			float wave = ((float) i / LABEL.length() + drift) % 1f;
			float lit = wave < 0.5f ? wave * 2f : (1f - wave) * 2f;
			int colour = Theme.lerp(Theme.accent, Theme.flowEnd(), lit);

			TextRenderer.drawBold(letter, context, cursor, y + 15, colour);
			cursor += TextRenderer.boldWidth(letter);
		}

		HudEditor.pop(context);
	}

	private static final String SITE = "system.daduncs.cloud";
	private static final float SECTION = 24f;
	private static final float[] PULSE_WIDTHS = {0.45f, 0.45f, 0.45f, 0.45f, 0.45f, 0.45f};

	private void resetDetails() {
		username.progress = clientUrl.progress = frameRate.progress = 0f;
	}

	private final class Detail {
		final bool toggle;
		float progress;

		Detail(String name) {
			toggle = new bool(EncryptedString.of(name), true).setVisibility(() -> style.isMode(Style.V3));
		}

		float advance(float step) {
			progress = Math.clamp(progress + (toggle.getValue() ? step : -step), 0f, 1f);
			return progress * progress * (3f - 2f * progress);
		}
	}

	private String versionLabel() {
		return System.INSTANCE.getVersion() + System.INSTANCE.getUpdateManager().getBuildSuffix();
	}

	private void renderV3(DrawContext context, int x, int y) {
		GlyphPageFontRenderer font = Fonts.PRODUCT_SANS_MEDIUM_18;
		String brand = "System " + versionLabel();
		float step = Frame.delta() * (2.5f + speed.getValueFloat() * 0.125f);
		float userAlpha = username.advance(step);
		float urlAlpha = clientUrl.advance(step);
		float fpsAlpha = frameRate.advance(step);
		String user = userAlpha > 0 ? NameHider.hide(mc.getSession().getUsername()) : "";
		String fps = fpsAlpha > 0 ? mc.getCurrentFps() + " fps" : "";

		float brandX = x + 7;
		float userStart = brandX + font.getInkWidth(brand);
		float urlStart = userStart + (SECTION + font.getInkWidth(user)) * userAlpha;
		float fpsStart = urlStart + (SECTION + font.getInkWidth(SITE)) * urlAlpha;
		float fpsWidth = Math.max(font.getInkWidth(fps), font.getStringWidth("888 fps"));
		float end = fpsStart + (SECTION + fpsWidth) * fpsAlpha;
		float width = end + 7 - x;
		int height = 18;
		float cy = y + height / 2f;
		float ty = cy - font.getFontHeight() / 2f;
		HudEditor.bounds(this, x, y, (int) Math.ceil(width), height);
		Render2D.drawHudShadow(context, x, y, width, height, 8f, shadow.getValueFloat() / 10f);
		if (ClickGUI.hudGlass.getValue())
			Render2D.drawBubble(context, x, y, width, height, 8f, Theme.SHEEN, 7f, 0.35f, Theme.fade(Theme.card, 0.7f), 1f);
		else
			Render2D.drawBlurRoundRect(context, x, y, width, height, 8f, Theme.SHEEN, Theme.BLUR, Theme.surface);

		float wave = 0.125f * (1f - (float) Math.cos(drift * Math.PI * 2));
		int accent = Theme.lerp(Theme.accent, Theme.flowEnd(), wave);
		font.drawString(context, brand, brandX - font.getInkLeft(brand), ty, accent);
		drawDetail(context, username, user, userStart, urlStart, cy, userAlpha, accent);
		drawDetail(context, clientUrl, SITE, urlStart, fpsStart, cy, urlAlpha, accent);
		drawDetail(context, frameRate, fps, fpsStart, end, cy, fpsAlpha, accent);
	}

	private void drawDetail(DrawContext context, Detail detail, String text, float start, float end,
							float cy, float alpha, int accent) {
		if (alpha <= 0f || end - start < 1f) return;

		if (alpha < 1f) context.enableScissor((int) start, (int) cy - 9, (int) Math.ceil(end), (int) cy + 9);
		try {
			GlyphPageFontRenderer font = Fonts.PRODUCT_SANS_MEDIUM_18;
			int color = Theme.fade(Theme.text, alpha);
			float textX = start + SECTION;
			float icon = textX - 8;
			float center = cy + 2f * (1f - alpha);
			Render2D.drawCircle(context, textX - 18, center, 1f, Theme.fade(accent, alpha));
			if (detail == username) {
				Render2D.drawRoundOutline(context, icon - 2, center - 4.5f, 4, 4, 2, 0.85f, color);
				Render2D.drawRoundOutline(context, icon - 3.5f, center + 0.5f, 7, 4, 2, 0.85f, color);
			} else if (detail == clientUrl) {
				Render2D.drawRoundOutline(context, icon - 4, center - 4, 8, 8, 4, 0.8f, color);
				Render2D.drawRoundOutline(context, icon - 1.7f, center - 4, 3.4f, 8, 1.7f, 0.7f, color);
				Render2D.drawRoundRect(context, icon - 4, center - 0.4f, 8, 0.8f, 0.4f, color);
			} else {
				Render2D.drawLine(context, new float[]{icon - 5, center, icon - 3, center, icon - 1, center - 4,
						icon + 1, center + 4, icon + 3, center, icon + 5, center}, PULSE_WIDTHS, color);
			}
			if (detail == frameRate)
				textX += Math.max(0, font.getStringWidth("888 fps") - font.getInkWidth(text));
			font.drawString(context, text, textX - font.getInkLeft(text), center - font.getFontHeight() / 2f, color);
		} finally {
			if (alpha < 1f) context.disableScissor();
		}
	}

	private void renderPill(DrawContext context, int x, int y) {
		String fps = mc.getCurrentFps() + " fps";

		String version = versionLabel();
		int name = TextRenderer.menuWidth(LABEL) + 4 + TextRenderer.smallWidth(version);
		int width = 8 + name + 6 + 1 + 6 + TextRenderer.smallWidth(fps) + 8;
		int tall = 20;

		HudEditor.bounds(this, x, y, width, tall);
		Render2D.drawHudShadow(context, x, y, width, tall, tall / 2f, shadow.getValueFloat() / 10f);

		if (ClickGUI.hudGlass.getValue()) {
			Render2D.drawBubble(context, x, y, width, tall, tall / 2f, Theme.SHEEN, 7f, 0.35f, 0x66101010, 1f);
		} else {
			Render2D.drawGlassRoundRect(context, x, y, width, tall, tall / 2f, Theme.SHEEN, Theme.BLUR, Theme.surface, 1f);
		}

		int cursor = x + 8;
		for (int i = 0; i < LABEL.length(); i++) {
			String letter = String.valueOf(LABEL.charAt(i));
			float wave = ((float) i / LABEL.length() + drift) % 1f;
			int colour = Theme.lerp(Theme.accent, Theme.flowEnd(), wave < 0.5f ? wave * 2f : (1f - wave) * 2f);

			TextRenderer.drawMenu(letter, context, cursor, y + tall / 2 - 2, colour);
			cursor += TextRenderer.menuWidth(letter);
		}

		TextRenderer.drawSmall(version, context, x + 8 + name - TextRenderer.smallWidth(version), y + tall / 2 - 1, Theme.text);
		Render2D.drawRoundRect(context, x + 8 + name + 6, y + 6, 1, 8, 0.5f, Theme.fade(Theme.divider, 0.8f));
		TextRenderer.drawSmall(fps, context, x + 8 + name + 6 + 1 + 6, y + tall / 2 - 1, Theme.muted);
	}
}
