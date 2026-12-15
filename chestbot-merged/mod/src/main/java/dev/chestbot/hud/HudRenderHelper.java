package dev.chestbot.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

public final class HudRenderHelper {
    private HudRenderHelper() {}

    public static void drawRoundedBox(DrawContext ctx, float x, float y, float w, float h, int bgColor, int borderColor) {
        int ix = Math.round(x);
        int iy = Math.round(y);
        int iw = Math.round(w);
        int ih = Math.round(h);
        if (iw <= 0 || ih <= 0) return;

        // Основная подложка со скруглёнными углами (1px вырез по углам)
        ctx.fill(ix + 1, iy, ix + iw - 1, iy + ih, bgColor);
        ctx.fill(ix, iy + 1, ix + 1, iy + ih - 1, bgColor);
        ctx.fill(ix + iw - 1, iy + 1, ix + iw, iy + ih - 1, bgColor);

        // Тонкая обводка
        ctx.fill(ix + 1, iy, ix + iw - 1, iy + 1, borderColor);
        ctx.fill(ix + 1, iy + ih - 1, ix + iw - 1, iy + ih, borderColor);
        ctx.fill(ix, iy + 1, ix + 1, iy + ih - 1, borderColor);
        ctx.fill(ix + iw - 1, iy + 1, ix + iw, iy + ih - 1, borderColor);
    }

    public static void drawScaledText(DrawContext ctx, String text, float x, float y, float scale, int color, boolean shadow) {
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        ctx.getMatrices().push();
        ctx.getMatrices().translate(x, y, 0.0F);
        ctx.getMatrices().scale(scale, scale, 1.0F);
        ctx.drawText(tr, text, 0, 0, color, shadow);
        ctx.getMatrices().pop();
    }

    public static void drawRightScaledText(DrawContext ctx, String text, float rightX, float y, float scale, int color, boolean shadow) {
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        float w = tr.getWidth(text) * scale;
        drawScaledText(ctx, text, rightX - w, y, scale, color, shadow);
    }

    public static float getScaledTextWidth(String text, float scale) {
        return MinecraftClient.getInstance().textRenderer.getWidth(text) * scale;
    }

    public static int withAlpha(int argb, float alphaFactor) {
        int a = (argb >>> 24) & 0xFF;
        int newA = Math.max(0, Math.min(255, Math.round(a * alphaFactor)));
        return (newA << 24) | (argb & 0x00FFFFFF);
    }
}
