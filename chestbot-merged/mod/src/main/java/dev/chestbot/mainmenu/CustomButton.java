package dev.chestbot.mainmenu;

import dev.chestbot.hud.HudAnimation;
import dev.chestbot.hud.HudRenderHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public class CustomButton {
    private float x;
    private float y;
    private float width;
    private float height;

    private final Identifier icon;
    private final String fallbackLabel;
    private final float iconSize;
    private final Runnable onClick;

    private final HudAnimation activeAnim = new HudAnimation(400L, 0.0F);
    private final HudAnimation hoverAnim = new HudAnimation(300L, 0.0F);

    public CustomButton(Identifier icon, String fallbackLabel, float iconSize, Runnable onClick) {
        this.icon = icon;
        this.fallbackLabel = fallbackLabel;
        this.iconSize = iconSize;
        this.onClick = onClick;
    }

    public void set(float x, float y, float width, float height) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }

    public void draw(DrawContext context, float mouseX, float mouseY) {
        float alpha = this.activeAnim.getValue();
        boolean isHovered = this.hovered(mouseX, mouseY) && alpha >= 0.95F;
        this.hoverAnim.update(isHovered);

        if (alpha <= 0.01F) return;

        float hover = this.hoverAnim.getValue();
        int bgAlpha = Math.round(255.0F * (0.33F * alpha + 0.22F * hover));
        int bgColor = (bgAlpha << 24) | 0x3A3A3A;
        int borderColor = HudRenderHelper.withAlpha(isHovered ? 0x80FFFFFF : 0x30FFFFFF, alpha);

        HudRenderHelper.drawRoundedBox(context, this.x, this.y, this.width, this.height, bgColor, borderColor);

        MinecraftClient mc = MinecraftClient.getInstance();
        boolean hasTexture = this.icon != null && mc.getResourceManager().getResource(this.icon).isPresent();
        if (hasTexture) {
            int ix = Math.round(this.x + (this.width - this.iconSize) / 2.0F);
            int iy = Math.round(this.y + (this.height - this.iconSize) / 2.0F);
            int isize = Math.round(this.iconSize);
            context.drawTexture(
                RenderLayer::getGuiTextured,
                this.icon,
                ix,
                iy,
                0.0F,
                0.0F,
                isize,
                isize,
                isize,
                isize,
                HudRenderHelper.withAlpha(0xFFFFFFFF, alpha)
            );
        } else {
            // Запасной рендер символа/буквы, если PNG-иконка ещё не добавлена в resources
            float tw = HudRenderHelper.getScaledTextWidth(this.fallbackLabel, 0.9F);
            HudRenderHelper.drawScaledText(
                context,
                this.fallbackLabel,
                this.x + (this.width - tw) / 2.0F,
                this.y + (this.height - 7.0F) / 2.0F,
                0.9F,
                HudRenderHelper.withAlpha(0xFFFFFFFF, alpha),
                false
            );
        }
    }

    public boolean click(double mouseX, double mouseY, int button) {
        if (this.hovered(mouseX, mouseY) && button == GLFW.GLFW_MOUSE_BUTTON_LEFT && this.activeAnim.getValue() >= 0.95F) {
            this.onClick.run();
            return true;
        }
        return false;
    }

    public boolean hovered(double mouseX, double mouseY) {
        return mouseX >= this.x && mouseX <= this.x + this.width && mouseY >= this.y && mouseY <= this.y + this.height;
    }

    public HudAnimation getActiveAnim() {
        return this.activeAnim;
    }

    public float getWidth() {
        return this.width;
    }
}
