package dev.chestbot.hud;

import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

public abstract class HudElement {
    protected static final MinecraftClient mc = MinecraftClient.getInstance();

    protected float x;
    protected float y;
    protected float width;
    protected float height;

    protected final HudAnimation animation = new HudAnimation(300L, 0.0F);
    protected final HudAnimation visible = new HudAnimation(300L, 0.0F);
    protected final HudAnimation dragAnim = new HudAnimation(300L, 0.0F);
    private final HudAnimation widthAnim = new HudAnimation(300L, 0.0F);

    protected boolean showing = true;
    protected boolean dragging;
    private float dragX;
    private float dragY;
    private float startDragX;
    private float startDragY;
    protected final String name;

    public HudElement(String name) {
        this.name = name;
    }

    public void render(DrawContext context, float mouseX, float mouseY) {
        this.update(mouseX, mouseY);
        float anim = this.animation.getValue() * this.visible.getValue();
        if (anim > 0.01F) {
            float scale = 0.5F + anim * 0.5F;
            context.getMatrices().push();
            float cx = this.x + this.width / 2.0F;
            float cy = this.y + this.height / 2.0F;
            context.getMatrices().translate(cx, cy, 0.0F);
            context.getMatrices().scale(scale, scale, 1.0F);
            context.getMatrices().translate(-cx, -cy, 0.0F);
            this.renderComponent(context, mouseX, mouseY, anim);
            context.getMatrices().pop();
        }
    }

    protected abstract void renderComponent(DrawContext context, float mouseX, float mouseY, float alpha);

    public void update(float mouseX, float mouseY) {
        int sw = mc.getWindow().getScaledWidth();
        int sh = mc.getWindow().getScaledHeight();

        float oldWidth = this.widthAnim.getValue();
        this.widthAnim.update(this.width);
        float newWidth = this.widthAnim.getValue();
        float widthDelta = newWidth - oldWidth;

        boolean isLeftSide = this.x + this.width / 2.0F < sw / 2.0F;
        if (!isLeftSide && oldWidth > 0.0F) {
            this.x -= widthDelta;
        }
        this.width = newWidth > 0.0F ? newWidth : this.width;

        this.dragAnim.update(this.dragging);
        this.animation.update(this.showing);
        this.visible.update(this.show());

        if (this.dragging) {
            float rawX = Math.max(0.0F, Math.min(sw - this.width, mouseX - this.dragX));
            float rawY = Math.max(0.0F, Math.min(sh - this.height, mouseY - this.dragY));

            for (GridLine line : HudManager.getInstance().getGrid().getLines()) {
                if (line.getType() == GridLine.Type.VERTICAL) {
                    rawX = snapToLine(line, rawX, List.of(0.0F, this.width / 2.0F, this.width), List.of(0.0F, -this.width / 2.0F, -this.width));
                } else {
                    rawY = snapToLine(line, rawY, List.of(0.0F, this.height / 2.0F, this.height), List.of(0.0F, -this.height / 2.0F, -this.height));
                }
            }

            this.x = rawX;
            this.y = rawY;
        }
    }

    public boolean onMouseClicked(double mouseX, double mouseY, int button) {
        if (this.isHovered(mouseX, mouseY) && this.showing) {
            if (button == 0) { // LMB
                this.dragging = true;
                this.dragX = (float) (mouseX - this.x);
                this.dragY = (float) (mouseY - this.y);
                this.startDragX = this.x;
                this.startDragY = this.y;
                return true;
            } else if (button == 1) { // RMB - скрыть виджет
                this.showing = false;
                return true;
            }
        }
        return false;
    }

    public void onMouseReleased(double mouseX, double mouseY, int button) {
        if (this.dragging && button == 0) {
            this.dragging = false;
            if (this.x != this.startDragX || this.y != this.startDragY) {
                HudManager.getInstance().getHistoryManager().registerMove(this, this.startDragX, this.startDragY, this.x, this.y);
            }
        }
    }

    private float snapToLine(GridLine line, float pos, List<Float> offsets, List<Float> adjustments) {
        for (int i = 0; i < offsets.size(); i++) {
            float distance = Math.abs(pos + offsets.get(i) - line.getPos());
            if (distance < 25.0F) {
                line.setActive(true);
            }
            if (distance < 5.0F) {
                pos = line.getPos() + adjustments.get(i);
            }
        }
        return pos;
    }

    public boolean show() {
        return true;
    }

    public boolean isHovered(double mouseX, double mouseY) {
        return mouseX >= this.x && mouseX <= this.x + this.width && mouseY >= this.y && mouseY <= this.y + this.height;
    }

    public void pos(float x, float y) {
        this.x = x;
        this.y = y;
    }

    public float getX() { return x; }
    public float getY() { return y; }
    public float getWidth() { return width; }
    public float getHeight() { return height; }
    public boolean isShowing() { return showing; }
    public void setShowing(boolean showing) { this.showing = showing; }
    public boolean isDragging() { return dragging; }
    public String getName() { return name; }
}
