package dev.chestbot.hud;

import net.minecraft.client.gui.DrawContext;

public abstract class HudList extends HudElement {
    public HudList(String name) {
        super(name);
    }

    @Override
    protected void renderComponent(DrawContext context, float mouseX, float mouseY, float alpha) {
        float h = Math.max(18.0F, this.height);
        int bgColor = HudRenderHelper.withAlpha(0xCC12141A, alpha);
        int borderColor = HudRenderHelper.withAlpha(this.dragging ? 0xFF55AAFF : 0x33FFFFFF, alpha);
        int textColor = HudRenderHelper.withAlpha(0xFFFFFFFF, alpha);

        HudRenderHelper.drawRoundedBox(context, this.x, this.y, this.width, h, bgColor, borderColor);
        HudRenderHelper.drawScaledText(context, this.name, this.x + 6.0F, this.y + 5.0F, 0.78F, textColor, false);

        if (this.height >= 22.0F) {
            context.fill(
                Math.round(this.x + 2.0F),
                Math.round(this.y + 16.0F),
                Math.round(this.x + this.width - 2.0F),
                Math.round(this.y + 17.0F),
                HudRenderHelper.withAlpha(0x28FFFFFF, alpha)
            );
        }
    }
}
