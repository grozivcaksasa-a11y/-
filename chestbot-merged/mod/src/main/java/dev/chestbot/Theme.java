package dev.chestbot;

import net.minecraft.text.Style;
import net.minecraft.util.Identifier;

/** Цвета темы и шрифты, общие для меню и HUD. */
public final class Theme {
    public static final Style FONT = Style.EMPTY.withFont(Identifier.of("chestbot", "menu"));
    public static final Style TITLE = Style.EMPTY.withFont(Identifier.of("chestbot", "title"));

    public static final String[] NAMES = {"Розовая", "Синяя", "Зелёная", "Красная", "Белая"};
    private static final int[][] COLORS = {
            {0xE8559B, 0x8A5CF6},
            {0x3B82F6, 0x22D3EE},
            {0x22C55E, 0xA3E635},
            {0xEF4444, 0xF97316},
            {0xE5E7EB, 0x9CA3AF},
    };

    private Theme() {}

    private static int[] cur() {
        int i = Math.max(0, Math.min(COLORS.length - 1, ChestBotConfig.theme));
        return COLORS[i];
    }

    /** Основной цвет. */
    public static int a() { return cur()[0]; }
    /** Второй цвет для переливов. */
    public static int b() { return cur()[1]; }

    public static int argb(int rgb, float alpha) {
        int al = Math.max(0, Math.min(255, (int) (alpha * 255)));
        return (al << 24) | (rgb & 0xFFFFFF);
    }

    public static int lerp(int a, int b, float f) {
        f = Math.max(0, Math.min(1, f));
        int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * f);
        int g = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * f);
        int bl = (int) ((a & 255) + ((b & 255) - (a & 255)) * f);
        return (r << 16) | (g << 8) | bl;
    }

    /** Перелив основной ↔ второй цвет по времени и позиции. */
    public static int wave(float pos, long now) {
        float f = (float) (Math.sin(now / 600.0 + pos * 2.2) * 0.5 + 0.5);
        return lerp(a(), b(), f);
    }

    /** Скруглённый прямоугольник (радиус ≈3 px). */
    public static void round(net.minecraft.client.gui.DrawContext c, int x1, int y1, int x2, int y2, int color) {
        if (x2 - x1 < 8 || y2 - y1 < 8) {
            c.fill(x1 + 1, y1, x2 - 1, y2, color);
            c.fill(x1, y1 + 1, x1 + 1, y2 - 1, color);
            c.fill(x2 - 1, y1 + 1, x2, y2 - 1, color);
            return;
        }
        c.fill(x1 + 3, y1, x2 - 3, y2, color);
        c.fill(x1 + 1, y1 + 1, x1 + 3, y2 - 1, color);
        c.fill(x2 - 3, y1 + 1, x2 - 1, y2 - 1, color);
        c.fill(x1, y1 + 3, x1 + 1, y2 - 3, color);
        c.fill(x2 - 1, y1 + 3, x2, y2 - 3, color);
    }

    /** Тёмная панель: мягкая тень, скруглённый фон, тонкая светлая обводка и цветная линия сверху. */
    public static void panel(net.minecraft.client.gui.DrawContext c, int x1, int y1, int x2, int y2, float alpha, long now) {
        for (int k = 4; k >= 1; k--) round(c, x1 - k, y1 - k + 1, x2 + k, y2 + k + 1, argb(0x000000, 0.07f));
        round(c, x1 - 1, y1 - 1, x2 + 1, y2 + 1, argb(0xFFFFFF, 0.07f));      // обводка
        round(c, x1, y1, x2, y2, argb(0x08080B, alpha));                       // фон
        for (int sx = 3; sx < x2 - x1 - 3; sx += 2)
            c.fill(x1 + sx, y1, x1 + Math.min(x2 - x1 - 3, sx + 2), y1 + 1, argb(wave(sx / 40f, now), 0.9f));
    }
}
