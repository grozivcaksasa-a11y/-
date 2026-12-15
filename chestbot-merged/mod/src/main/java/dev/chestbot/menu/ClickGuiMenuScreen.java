package dev.chestbot.menu;

import dev.chestbot.ChestBotConfig;
import dev.chestbot.hud.HudManager;
import dev.chestbot.hud.HudRenderHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

public class ClickGuiMenuScreen extends MenuScreen {
    private final List<CategoryPanel> panels = new ArrayList<>();

    public ClickGuiMenuScreen() {
        super(Text.literal("Sanya Client Menu"));
    }

    @Override
    protected void init() {
        super.init();
        if (this.panels.isEmpty()) {
            float startX = Math.max(20.0F, (this.width - 360.0F) / 2.0F);
            float startY = Math.max(30.0F, (this.height - 210.0F) / 2.0F);

            CategoryPanel combat = new CategoryPanel("Combat", startX, startY);
            combat.addToggle("KillAura", () -> ChestBotConfig.aura, () -> ChestBotConfig.aura = !ChestBotConfig.aura);
            combat.addToggle("MoveFix", () -> ChestBotConfig.auraMoveFix, () -> ChestBotConfig.auraMoveFix = !ChestBotConfig.auraMoveFix);
            combat.addToggle("AirStuck", () -> ChestBotConfig.auraAirStuck, () -> ChestBotConfig.auraAirStuck = !ChestBotConfig.auraAirStuck);
            combat.addToggle("PacketSprint", () -> ChestBotConfig.auraPacketSprint, () -> ChestBotConfig.auraPacketSprint = !ChestBotConfig.auraPacketSprint);

            CategoryPanel hud = new CategoryPanel("HUD Widgets", startX + 125.0F, startY);
            hud.addToggle("TargetHud", () -> HudManager.getInstance().targetHud.isShowing(), () -> HudManager.getInstance().targetHud.setShowing(!HudManager.getInstance().targetHud.isShowing()));
            hud.addToggle("Effects", () -> HudManager.getInstance().effects.isShowing(), () -> HudManager.getInstance().effects.setShowing(!HudManager.getInstance().effects.isShowing()));
            hud.addToggle("KeyBinds", () -> HudManager.getInstance().keyBinds.isShowing(), () -> HudManager.getInstance().keyBinds.setShowing(!HudManager.getInstance().keyBinds.isShowing()));

            CategoryPanel misc = new CategoryPanel("Visuals & Bot", startX + 250.0F, startY);
            misc.addToggle("Target RayTrace", () -> HudManager.getInstance().targetHud.rayTrace, () -> HudManager.getInstance().targetHud.rayTrace = !HudManager.getInstance().targetHud.rayTrace);
            misc.addToggle("Always Effects", () -> HudManager.getInstance().effects.alwaysDisplay, () -> HudManager.getInstance().effects.alwaysDisplay = !HudManager.getInstance().effects.alwaysDisplay);
            misc.addToggle("Always KeyBinds", () -> HudManager.getInstance().keyBinds.alwaysDisplay, () -> HudManager.getInstance().keyBinds.alwaysDisplay = !HudManager.getInstance().keyBinds.alwaysDisplay);

            this.panels.add(combat);
            this.panels.add(hud);
            this.panels.add(misc);
        }
    }

    @Override
    protected void renderMenu(DrawContext context, int mouseX, int mouseY, float delta, float anim) {
        for (CategoryPanel panel : this.panels) {
            panel.render(context, mouseX, mouseY, anim);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!this.closing) {
            for (CategoryPanel panel : this.panels) {
                if (panel.mouseClicked(mouseX, mouseY, button)) {
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        for (CategoryPanel panel : this.panels) {
            panel.mouseReleased();
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private static class CategoryPanel {
        private final String title;
        private float x;
        private float y;
        private final float width = 112.0F;
        private boolean dragging;
        private float dragOffX;
        private float dragOffY;
        private final List<ToggleEntry> entries = new ArrayList<>();

        CategoryPanel(String title, float x, float y) {
            this.title = title;
            this.x = x;
            this.y = y;
        }

        void addToggle(String label, BooleanSupplier state, Runnable action) {
            this.entries.add(new ToggleEntry(label, state, action));
        }

        void render(DrawContext context, int mouseX, int mouseY, float alpha) {
            if (this.dragging) {
                this.x = mouseX - this.dragOffX;
                this.y = mouseY - this.dragOffY;
            }

            float headerH = 20.0F;
            float rowH = 18.0F;
            float totalH = headerH + this.entries.size() * rowH + 4.0F;

            int bg = HudRenderHelper.withAlpha(0xE012141A, alpha);
            int border = HudRenderHelper.withAlpha(0x40FFFFFF, alpha);
            HudRenderHelper.drawRoundedBox(context, this.x, this.y, this.width, totalH, bg, border);
            HudRenderHelper.drawScaledText(context, this.title, this.x + 8.0F, this.y + 6.0F, 0.82F, HudRenderHelper.withAlpha(0xFFFFFFFF, alpha), false);

            float curY = this.y + headerH;
            for (ToggleEntry entry : this.entries) {
                boolean enabled = entry.state.getAsBoolean();
                boolean hovered = mouseX >= this.x + 4 && mouseX <= this.x + this.width - 4 && mouseY >= curY && mouseY <= curY + rowH - 2;

                int rowBg = enabled
                    ? HudRenderHelper.withAlpha(0x553B82F6, alpha)
                    : HudRenderHelper.withAlpha(hovered ? 0x28FFFFFF : 0x14FFFFFF, alpha);
                int rowBorder = enabled ? HudRenderHelper.withAlpha(0xFF60A5FA, alpha) : 0;

                HudRenderHelper.drawRoundedBox(context, this.x + 4.0F, curY, this.width - 8.0F, rowH - 2.0F, rowBg, rowBorder);
                HudRenderHelper.drawScaledText(
                    context,
                    entry.label,
                    this.x + 8.0F,
                    curY + 4.5F,
                    0.75F,
                    HudRenderHelper.withAlpha(enabled ? 0xFFFFFFFF : 0xFFB0B8C8, alpha),
                    false
                );
                curY += rowH;
            }
        }

        boolean mouseClicked(double mouseX, double mouseY, int button) {
            if (button == 0 && mouseX >= this.x && mouseX <= this.x + this.width && mouseY >= this.y && mouseY <= this.y + 20.0F) {
                this.dragging = true;
                this.dragOffX = (float) (mouseX - this.x);
                this.dragOffY = (float) (mouseY - this.y);
                return true;
            }

            float curY = this.y + 20.0F;
            float rowH = 18.0F;
            for (ToggleEntry entry : this.entries) {
                if (button == 0 && mouseX >= this.x + 4 && mouseX <= this.x + this.width - 4 && mouseY >= curY && mouseY <= curY + rowH - 2) {
                    entry.action.run();
                    return true;
                }
                curY += rowH;
            }
            return false;
        }

        void mouseReleased() {
            this.dragging = false;
        }

        private record ToggleEntry(String label, BooleanSupplier state, Runnable action) {}
    }
}
