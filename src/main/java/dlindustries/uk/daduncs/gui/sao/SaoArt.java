package dlindustries.uk.daduncs.gui.sao;

import dlindustries.uk.daduncs.gui.muon.MuonFont;
import dlindustries.uk.daduncs.module.Category;
import dlindustries.uk.daduncs.render.Draw;
import net.minecraft.client.gui.DrawContext;

import java.util.Arrays;

/** The menu is drawn in a single logical coordinate system, including its hit areas. */
final class SaoArt {
    static final int INK = 0xff29323b, ASH = 0xff505b67, WHITE = 0xfffdfefe,
            GLASS = 0xeff7f9fa, SILVER = 0xecdee3e6, GOLD = 0xffffb523,
            AMBER = 0xffffd979, DARK = 0xed27313a, LINE = 0x50626c76;
    private final DrawContext g;
    private final MuonFont font = MuonFont.MEDIUM;

    SaoArt(DrawContext context) { this.g = context; }

    void box(float x, float y, float w, float h, int color) {
        Draw.shape(g, x, y, w, h, 0, 0, color);
    }

    void dot(float x, float y, float r, int color) {
        Draw.shape(g, x-r, y-r, 2*r, 2*r, r, 0, color);
    }

    void ring(float x, float y, float r, float stroke, int color) {
        Draw.shape(g, x-r, y-r, 2*r, 2*r, r, stroke, color);
    }

    void line(int color, float thickness, float... points) {
        float[] widths = new float[points.length / 2];
        Arrays.fill(widths, thickness / 2);
        Draw.line(g, points, widths, color);
    }

    void arrow(float x, float y, int direction, int color) {
        line(color, 1.6f, x-direction*1.7f,y-3, x+direction*1.7f,y, x-direction*1.7f,y+3);
    }

    void pointer(float x, float y, int direction, int color) {
        Draw.line(g, new float[]{x,y,x+direction*6,y}, new float[]{6,0}, color);
    }

    String fit(String text, float size, float w) {
        if (font.width(text, size) <= w) return text;
        int end = Math.min(text.length(), (int)(w * 3 / size));
        while (end > 0 && font.width(text.substring(0, end) + "...", size) > w) end--;
        return text.substring(0,end) + "...";
    }

    void text(String s, float x, float y, float size, int color) {
        font.draw(g, s, x, y-font.cap(size)/2, size, color);
    }

    void center(String s, float x, float y, float size, int color) {
        text(s, x-font.width(s, size)/2, y, size, color);
    }

    void paragraph(String s, float x, float y, float w, int lines) {
        for (int i=0; i<lines && !s.isEmpty(); i++) {
            String part = fit(s, 10, w);
            if (!part.equals(s) && i < lines-1) {
                int cut = part.lastIndexOf(' ');
                if (cut < 1) cut = Math.max(1, part.length()-3);
                part = s.substring(0,cut);
            }
            text(part,x,y+i*13,10,INK);
            if (s.equals(part) || i == lines-1) break;
            s = s.substring(part.length()).stripLeading();
        }
    }

    void icon(Category type, float x, float y, int c) {
        switch (type) {
            case CLIENT -> {
                dot(x,y-3,3.6f,c);
                Draw.shape(g,x-6,y+1,12,5,2,0,c);
            }
            case CRYSTAL -> {
                line(c,1.5f,x,y-7,x+5,y-2,x,y+7,x-5,y-2,x,y-7);
                line(c,1.2f,x-5,y-2,x+5,y-2);
                line(c,1.2f,x,y-6,x,y+6);
            }
            case MACE -> {
                line(c,2,x-5,y+6,x+2,y-2);
                line(c,4,x-1,y-6,x+6,y);
                line(c,2,x-4,y-4,x,y-8);
                line(c,2,x+3,y+2,x+7,y-2);
            }
            case MISC -> {
                for (int i : new int[]{-4,0,4}) {
                    line(c,1.4f,x-6,y+i,x+6,y+i);
                    dot(x+(i==0 ? 3 : -2),y+i,1.9f,c);
                }
            }
            case CART -> {
                line(c,1.6f,x-7,y-5,x-5,y-5,x-3,y+2,x+4,y+2,x+6,y-3,x-4,y-3);
                dot(x-2,y+5,1.5f,c);
                dot(x+4,y+5,1.5f,c);
            }
            case RENDER -> {
                line(c,1.5f,x-7,y,x-4,y-3,x,y-4,x+4,y-3,x+7,y,x+4,y+3,x,y+4,x-4,y+3,x-7,y);
                dot(x,y,2.2f,c);
            }
            case SPEAR -> {
                line(c,1.8f,x-6,y+6,x+4,y-4);
                line(c,1.7f,x,y-4,x+6,y-6,x+4,y,x,y-4);
            }
            case SWORD -> {
                line(c,2,x-6,y+6,x+5,y-5);
                line(c,1.4f,x-3,y+1,x+4,y-6,x+6,y-6,x+6,y-4,x-1,y+3);
                line(c,2,x-6,y,x,y+6);
            }
        }
    }

    // An original equipment diagram. The eight nodes show activity by category.
    void portrait(float x,float y, boolean[] active) {
        ring(x,y,47,0.7f,0x33616b74);
        ring(x,y,34,0.7f,0x33616b74);
        for (int i=0; i<8; i++) {
            int dir = i < 4 ? -1 : 1;
            int dy = (i%4)*26-39;
            float ex = x+dir*(Math.abs(dy)==39 ? 39 : 54);
            line(ASH,0.8f,x+dir*6,y+dy*0.48f,ex,y+dy);
            dot(ex,y+dy,4.6f,WHITE);
            ring(ex,y+dy,4.6f,0.8f,ASH);
            dot(ex,y+dy,2.9f,active[i] ? GOLD : ASH);
        }
        dot(x,y-30,6.7f,INK);
        box(x-3,y-25,6,6,INK);
        Draw.shape(g,x-10,y-21,20,25,4,0,INK);
        for (int dir : new int[]{-1,1}) {
            line(INK,5.4f,x+dir*7,y-18,x+dir*13,y-15,x+dir*17,y+6);
            line(INK,8,x+dir*4,y,x+dir*5,y+15,x+dir*8,y+34);
            line(INK,4,x+dir*6,y+35,x+dir*13,y+35);
        }
        box(x-10,y-2,20,1.4f,GLASS);
        box(x-2,y-3,4,3,GOLD);
    }
}
