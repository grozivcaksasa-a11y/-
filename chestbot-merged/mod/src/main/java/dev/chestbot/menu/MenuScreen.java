package dev.chestbot.menu;

import dev.chestbot.hud.HudAnimation;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

public abstract class MenuScreen extends Screen {
    protected final HudAnimation menuAnimation = new HudAnimation(500L, 0.0F);
    protected boolean closing = false;

    protected MenuScreen(Text title) {
        super(title);
    }

    @Override
    protected void init() {
        super.init();
        this.closing = false;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.menuAnimation.update(!this.closing);
        float anim = this.menuAnimation.getValue();

        if (this.closing && anim <= 0.02F) {
            super.close();
            return;
        }

        // Затемнение фона пропорционально анимации открытия/закрытия
        int bgAlpha = Math.round(130.0F * anim);
        context.fill(0, 0, this.width, this.height, (bgAlpha << 24));

        // Плавное масштабирование интерфейса меню от центра экрана
        float scale = 0.85F + 0.15F * anim;
        context.getMatrices().push();
        context.getMatrices().translate(this.width / 2.0F, this.height / 2.0F, 0.0F);
        context.getMatrices().scale(scale, scale, 1.0F);
        context.getMatrices().translate(-this.width / 2.0F, -this.height / 2.0F, 0.0F);

        this.renderMenu(context, mouseX, mouseY, delta, anim);

        context.getMatrices().pop();
    }

    protected abstract void renderMenu(DrawContext context, int mouseX, int mouseY, float delta, float anim);

    @Override
    public void close() {
        this.closing = true;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    public HudAnimation getMenuAnimation() {
        return this.menuAnimation;
    }

    public boolean isClosing() {
        return this.closing;
    }

    public void setClosing(boolean closing) {
        this.closing = closing;
    }
}
