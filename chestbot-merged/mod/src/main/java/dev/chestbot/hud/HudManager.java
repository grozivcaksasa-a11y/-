package dev.chestbot.hud;

import dev.chestbot.hud.impl.Effects;
import dev.chestbot.hud.impl.KeyBinds;
import dev.chestbot.hud.impl.TargetHud;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import org.lwjgl.glfw.GLFW;

public class HudManager {
    private static final HudManager INSTANCE = new HudManager();

    private final List<HudElement> elements = new ArrayList<>();
    private final HudHistoryManager historyManager = new HudHistoryManager();
    private final Grid grid = new Grid();

    public final Effects effects = new Effects();
    public final KeyBinds keyBinds = new KeyBinds();
    public final TargetHud targetHud = new TargetHud();

    private HudManager() {
        effects.pos(10.0F, 60.0F);
        keyBinds.pos(10.0F, 130.0F);
        targetHud.pos(10.0F, 200.0F);
        this.elements.addAll(List.of(effects, keyBinds, targetHud));
    }

    public static HudManager getInstance() {
        return INSTANCE;
    }

    public void render(DrawContext context) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;

        boolean inChat = mc.currentScreen instanceof ChatScreen;
        float mouseX = inChat ? (float) (mc.mouse.getX() * mc.getWindow().getScaledWidth() / Math.max(1, mc.getWindow().getWidth())) : -1.0F;
        float mouseY = inChat ? (float) (mc.mouse.getY() * mc.getWindow().getScaledHeight() / Math.max(1, mc.getWindow().getHeight())) : -1.0F;

        if (inChat) {
            this.grid.draw(context);
            this.grid.update(this.elements);
        }

        for (HudElement element : this.elements) {
            element.render(context, mouseX, mouseY);
        }
    }

    public boolean onMouseClicked(double mouseX, double mouseY, int button) {
        for (HudElement element : this.elements) {
            if (element.onMouseClicked(mouseX, mouseY, button)) {
                return true;
            }
        }
        // ПКМ по пустому месту в чате возвращает скрытые HUD-элементы
        if (button == 1) {
            for (HudElement element : this.elements) {
                if (!element.isShowing()) {
                    element.pos((float) mouseX, (float) mouseY);
                    element.setShowing(true);
                    return true;
                }
            }
        }
        return false;
    }

    public void onMouseReleased(double mouseX, double mouseY, int button) {
        for (HudElement element : this.elements) {
            element.onMouseReleased(mouseX, mouseY, button);
        }
    }

    public boolean onKeyPressed(int keyCode, int modifiers) {
        boolean ctrl = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
        if (ctrl && keyCode == GLFW.GLFW_KEY_Z) {
            this.historyManager.undo();
            return true;
        }
        if (ctrl && keyCode == GLFW.GLFW_KEY_Y) {
            this.historyManager.redo();
            return true;
        }
        return false;
    }

    public List<HudElement> getElements() {
        return this.elements;
    }

    public HudHistoryManager getHistoryManager() {
        return this.historyManager;
    }

    public Grid getGrid() {
        return this.grid;
    }
}
