package dev.chestbot.hud;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

public class Grid {
    private final List<GridLine> lines = new ArrayList<>();

    public void draw(DrawContext context) {
        MinecraftClient mc = MinecraftClient.getInstance();
        int sw = mc.getWindow().getScaledWidth();
        int sh = mc.getWindow().getScaledHeight();

        for (GridLine line : this.lines) {
            if (line.isActive()) {
                int x = line.getType() == GridLine.Type.VERTICAL ? Math.round(line.getPos()) : 0;
                int y = line.getType() == GridLine.Type.HORIZONTAL ? Math.round(line.getPos()) : 0;
                int width = line.getType() == GridLine.Type.VERTICAL ? 1 : sw;
                int height = line.getType() == GridLine.Type.HORIZONTAL ? 1 : sh;
                context.fill(x, y, x + width, y + height, 0x4DFFFFFF);
            }
        }
    }

    public void update(List<HudElement> elements) {
        MinecraftClient mc = MinecraftClient.getInstance();
        float sw = mc.getWindow().getScaledWidth();
        float sh = mc.getWindow().getScaledHeight();

        this.lines.clear();
        this.lines.add(new GridLine(GridLine.Type.HORIZONTAL, 5.0F));
        this.lines.add(new GridLine(GridLine.Type.HORIZONTAL, sh - 5.0F));
        this.lines.add(new GridLine(GridLine.Type.VERTICAL, 4.0F));
        this.lines.add(new GridLine(GridLine.Type.VERTICAL, sw - 5.0F));
        this.lines.add(new GridLine(GridLine.Type.VERTICAL, sw / 2.0F - 1.0F));
        this.lines.add(new GridLine(GridLine.Type.HORIZONTAL, sh / 2.0F - 0.5F));
        this.lines.add(new GridLine(GridLine.Type.VERTICAL, sw / 4.0F - 0.5F));
        this.lines.add(new GridLine(GridLine.Type.VERTICAL, sw / 4.0F * 3.0F - 0.5F));
        this.lines.add(new GridLine(GridLine.Type.HORIZONTAL, sh / 4.0F - 0.5F));
        this.lines.add(new GridLine(GridLine.Type.HORIZONTAL, sh / 4.0F * 3.0F - 0.5F));

        for (HudElement element : elements) {
            if (!element.isDragging() && element.isShowing()) {
                this.lines.add(new GridLine(GridLine.Type.HORIZONTAL, element.getY()));
                if (element.getX() + element.getWidth() / 2.0F > sw / 2.0F) {
                    this.lines.add(new GridLine(GridLine.Type.VERTICAL, element.getX() + element.getWidth()));
                } else {
                    this.lines.add(new GridLine(GridLine.Type.VERTICAL, element.getX()));
                }
            }
        }
    }

    public List<GridLine> getLines() {
        return this.lines;
    }
}
