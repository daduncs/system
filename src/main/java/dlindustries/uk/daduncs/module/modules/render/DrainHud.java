package dlindustries.uk.daduncs.module.modules.render;

import dlindustries.uk.daduncs.event.events.HudListener;
import dlindustries.uk.daduncs.event.events.PacketSendListener;
import dlindustries.uk.daduncs.event.events.TickListener;
import dlindustries.uk.daduncs.font.Fonts;
import dlindustries.uk.daduncs.font.GlyphPageFontRenderer;
import dlindustries.uk.daduncs.font.ScriptFonts;
import dlindustries.uk.daduncs.gui.Anim;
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
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.effect.StatusEffects;

import java.awt.Font;
import java.util.List;

public final class DrainHud extends Module implements HudListener, TickListener, PacketSendListener {
	public enum Mode { Portrait, Strip }

	private static final int BACKGROUND = 0xD9141517;
	private static final int DETAIL = 0xFFC8CBD0;
	private static final int LINE = 16;
	private static final int GAP = 10;

	private static final class HudFonts {
		private static final String BOLD = "/assets/system/font/product_sans_bold.ttf";
		static final GlyphPageFontRenderer title = GlyphPageFontRenderer.createStyled(BOLD, 20, Font.PLAIN);
		static final GlyphPageFontRenderer small = GlyphPageFontRenderer.createStyled(BOLD, 14, Font.PLAIN);
	}

	private final mode<Mode> style = new mode<>(EncryptedString.of("Mode"), Mode.Portrait, Mode.class);
	private final number size = new number(EncryptedString.of("Size"), 50, 200, 100, 5);
	private final bool outline = new bool(EncryptedString.of("Outline"), false);
	private final Anim show = new Anim(0f, 10f);
	private final DrainTracker tracker = new DrainTracker();
	private static DrainTracker active;

	public DrainHud() {
		super(EncryptedString.of("Drain Hud"),
				EncryptedString.of("Shows active opponent effects. ~ marks arrow timers."),
				-1, Category.RENDER);
		addSettings(style, size, outline);
		HudEditor.register(this);
	}

	@Override
	public void onEnable() {
		active = tracker;
		eventManager.add(HudListener.class, this);
		eventManager.add(TickListener.class, this);
		eventManager.add(PacketSendListener.class, this);
		super.onEnable();
	}

	@Override
	public void onDisable() {
		active = null;
		eventManager.remove(HudListener.class, this);
		eventManager.remove(TickListener.class, this);
		eventManager.remove(PacketSendListener.class, this);
		onPlayerChanged();
		super.onDisable();
	}

	@Override
	public void onPlayerChanged() {
		tracker.reset();
		show.snap(0);
	}

	@Override
	public void onPacketSend(PacketSendEvent event) {
		tracker.sent(event.packet);
	}

	@Override
	public void onTick() {
		tracker.tick();
	}

	public static void metadata(int id) {
		if (active != null) active.metadata(id);
	}

	public static void damage(int victim, int cause, int direct) {
		if (active != null) active.damage(victim, cause, direct);
	}

	public static void status(net.minecraft.entity.Entity entity, int status) {
		if (active != null) active.status(entity, status);
	}

	@Override
	public void onRenderHud(HudEvent event) {
		if (mc.player == null || mc.world == null) return;
		DrainTracker.Panel panel = tracker.panel();
		if (panel == null && HudEditor.editing())
			panel = new DrainTracker.Panel(mc.player, "Preview", List.of(
					new DrainTracker.Row(StatusEffects.SPEED, "Speed", "II", "0:16", 320),
					new DrainTracker.Row(StatusEffects.SLOW_FALLING, "Slow Falling", "", "~0:12", 240),
					new DrainTracker.Row(StatusEffects.WEAKNESS, "Weakness", "", "~0:21", 420)));
		if (panel == null) {
			show.snap(0);
			return;
		}
		show.to(1f);
		show.update(mc.getRenderTickCounter().getDynamicDeltaTicks() / 20f);
		float fade = show.get();
		DrawContext context = event.context;
		boolean strip = style.isMode(Mode.Strip);
		float scale = size.getValueFloat() / 100f;
		int screen = mc.getWindow().getScaledWidth();
		int head = panel.player() instanceof AbstractClientPlayerEntity ? (strip ? 16 : 28) : 0;
		int nameX = head == 0 ? 7 : head + (strip ? 10 : 12);
		var title = HudFonts.title;
		int nameEnd = nameX + (int) Math.ceil(title.getInkWidth(panel.name()));
		float detailWidth = 0;
		float timeWidth = 28;
		for (var row : panel.rows()) {
			float detail = strip ? 0 : labelFont(row.label()).getInkWidth(row.label());
			if (!row.badge().isEmpty()) detail += HudFonts.small.getInkWidth(row.badge()) + (strip ? 3 : 4);
			detailWidth = Math.max(detailWidth, detail);
			timeWidth = Math.max(timeWidth, timerFont(row.value()).getInkWidth(row.value()));
		}
		int cell = (int) Math.ceil(16 + detailWidth + (strip ? 0 : 10) + timeWidth);
		Layout box = Layout.fit(strip, nameX, nameEnd, cell, panel.rows().size(), (int) (screen / scale));
		if (!HudEditor.placed(this)) HudEditor.place(this, 8, 112);
		int x = HudEditor.layoutX(this, screen, (int) Math.ceil(box.width * scale), false, false);
		int y = Math.max(0, Math.min(HudEditor.y(this, 112),
				mc.getWindow().getScaledHeight() - (int) Math.ceil(box.height * scale)));
		HudEditor.push(context, scale, x, y);
		HudEditor.bounds(this, x, y, box.width, box.height);
		if (ClickGUI.hudGlass.getValue())
			Render2D.drawBubble(context, x, y, box.width, box.height, 6, 0.18f, 7f, 0.2f, BACKGROUND, fade);
		else Render2D.drawGlassRoundRect(context, x, y, box.width, box.height, 6, 0.18f, Theme.BLUR, BACKGROUND, fade);
		if (outline.getValue())
			Render2D.drawRoundOutline(context, x, y, box.width, box.height, 6, 1, Theme.fade(Theme.accent, fade));

		if (panel.player() instanceof AbstractClientPlayerEntity player)
			Render2D.drawHead(context, x + 5, y + 5, head, 2, player.getSkin().body().texturePath(), Theme.fade(0xFFFFFFFF, fade));
		draw(context, title, panel.name(), x + nameX, y + (strip ? 13 : 11), Theme.fade(Theme.text, fade));

		int index = 0;
		for (var row : panel.rows()) {
			int left = x + box.start + (index % box.columns) * (cell + GAP);
			int center = y + box.center + (index / box.columns) * LINE;
			index++;
			context.drawGuiTexture(net.minecraft.client.gl.RenderPipelines.GUI_TEXTURED, net.minecraft.client.gui.hud.InGameHud.getEffectTexture(row.type()),
					left, center - 6, 12, 12, Theme.fade(0xFFFFFFFF, fade));
			int flash = EffectFlash.opponent(row.type(), row.ticks());
			int ink = Theme.fade(EffectFlash.tint(DETAIL, flash, row.ticks()), fade);
			int bright = Theme.fade(EffectFlash.tint(0xFFFFFFFF, flash, row.ticks()), fade);
			float cursor = left + 16;
			if (!strip) {
				var label = labelFont(row.label());
				draw(context, label, row.label(), cursor, center, ink);
				cursor += label.getInkWidth(row.label()) + 4;
			}
			if (!row.badge().isEmpty())
				draw(context, HudFonts.small, row.badge(), cursor, center, ink);
			var timer = timerFont(row.value());
			float right = strip ? left + cell : x + box.width - 7;
			draw(context, timer, row.value(), right - timer.getInkWidth(row.value()), center, bright);
		}
		HudEditor.pop(context);
	}

	record Layout(int width, int height, int start, int center, int columns) {
		static Layout fit(boolean strip, int nameX, int nameEnd, int cell, int count, int available) {
			if (!strip)
				return new Layout(Math.max(nameEnd, nameX + cell) + 7, 38 + (count - 1) * LINE, nameX, 26, 1);

			boolean wrap = nameEnd + 12 + cell + 7 > available;
			int start = wrap ? 7 : nameEnd + 12;
			int columns = Math.max(1, Math.min(Math.min(3, count), (available - start - 7 + GAP) / (cell + GAP)));
			int rows = (count + columns - 1) / columns;
			int width = Math.max(nameEnd, start + columns * cell + (columns - 1) * GAP) + 7;
			int center = wrap ? 13 + LINE : 13;
			return new Layout(width, center + (rows - 1) * LINE + 13, start, center, columns);
		}
	}

	private static GlyphPageFontRenderer labelFont(String name) {
		var script = ScriptFonts.of(name, 18, Font.PLAIN);
		return script != null ? script : Fonts.PRODUCT_SANS_MEDIUM_18;
	}

	private static GlyphPageFontRenderer timerFont(String time) {
		var script = ScriptFonts.of(time, 20, Font.BOLD);
		return script != null ? script : HudFonts.title;
	}

	private static void draw(DrawContext context, GlyphPageFontRenderer font, String text, float x, float center, int color) {
		font.drawString(context, text, x - font.getInkLeft(text), center - font.getFontHeight() / 2f, color);
	}
}
