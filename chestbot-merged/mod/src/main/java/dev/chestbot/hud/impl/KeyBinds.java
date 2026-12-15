package dev.chestbot.hud.impl;

import dev.chestbot.ChestBotConfig;
import dev.chestbot.hud.HudAnimation;
import dev.chestbot.hud.HudList;
import dev.chestbot.hud.HudRenderHelper;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;

public class KeyBinds extends HudList {
    private final Map<String, HudAnimation> moduleAnims = new LinkedHashMap<>();
    public boolean alwaysDisplay = false;

    public KeyBinds() {
        super("KeyBinds");
    }

    private Map<String, String> getActiveModules() {
        Map<String, String> active = new LinkedHashMap<>();
        if (ChestBotConfig.aura) active.put("KillAura", "R");
        if (ChestBotConfig.auraMoveFix) active.put("MoveFix", "AUTO");
        if (ChestBotConfig.auraAirStuck) active.put("AirStuck", "AIR");
        return active;
    }

    @Override
    public void update(float mouseX, float mouseY) {
        this.width = 96.0F;
        this.height = 17.0F;

        Map<String, String> active = getActiveModules();
        for (String name : active.keySet()) {
            this.moduleAnims.computeIfAbsent(name, k -> new HudAnimation(250L, 0.0F));
        }

        for (Map.Entry<String, HudAnimation> entry : this.moduleAnims.entrySet()) {
            String modName = entry.getKey();
            HudAnimation anim = entry.getValue();
            boolean enabled = active.containsKey(modName);
            anim.update(enabled);

            if (anim.getValue() > 0.01F) {
                String bind = active.getOrDefault(modName, "ON");
                float neededW = HudRenderHelper.getScaledTextWidth(modName + " [" + bind + "]", 0.75F) + 18.0F;
                this.width = Math.max(this.width, neededW);
                this.height += 14.0F * anim.getValue();
            }
        }

        if (this.height > 17.0F) {
            this.height += 3.0F;
        }

        super.update(mouseX, mouseY);
    }

    @Override
    protected void renderComponent(DrawContext context, float mouseX, float mouseY, float alpha) {
        super.renderComponent(context, mouseX, mouseY, alpha);

        Map<String, String> active = getActiveModules();
        float offset = 19.0F;

        for (Map.Entry<String, HudAnimation> entry : this.moduleAnims.entrySet()) {
            String modName = entry.getKey();
            HudAnimation anim = entry.getValue();
            if (anim.getValue() <= 0.01F) continue;

            float itemAlpha = alpha * anim.getValue();
            float slide = -3.0F + 3.0F * anim.getValue();
            String bindText = "[" + active.getOrDefault(modName, "ON") + "]";

            int nameColor = HudRenderHelper.withAlpha(0xFFFFFFFF, itemAlpha);
            int bindColor = HudRenderHelper.withAlpha(0xFF9AA4B2, itemAlpha);

            HudRenderHelper.drawScaledText(context, modName, this.x + 6.0F, this.y + offset + slide + 2.0F, 0.74F, nameColor, false);
            HudRenderHelper.drawRightScaledText(context, bindText, this.x + this.width - 6.0F, this.y + offset + slide + 2.0F, 0.74F, bindColor, false);

            offset += 14.0F * anim.getValue();
        }
    }

    @Override
    public boolean show() {
        return !getActiveModules().isEmpty() || mc.currentScreen instanceof ChatScreen || this.alwaysDisplay;
    }
}
