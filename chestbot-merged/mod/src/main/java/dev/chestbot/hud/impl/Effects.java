package dev.chestbot.hud.impl;

import dev.chestbot.hud.HudAnimation;
import dev.chestbot.hud.HudList;
import dev.chestbot.hud.HudRenderHelper;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;

public class Effects extends HudList {
    private final Map<String, StatusEffectInstance> effects = new TreeMap<>();
    private final Map<String, HudAnimation> effectAnims = new HashMap<>();
    public boolean alwaysDisplay = false;

    public Effects() {
        super("Effects");
    }

    @Override
    public void update(float mouseX, float mouseY) {
        this.width = 96.0F;
        this.height = 17.0F;

        if (mc.player != null) {
            Collection<StatusEffectInstance> active = mc.player.getStatusEffects();
            for (StatusEffectInstance eff : active) {
                StatusEffect type = eff.getEffectType().value();
                String key = type.getName().getString();
                this.effects.put(key, eff);
                this.effectAnims.computeIfAbsent(key, k -> new HudAnimation(250L, 0.0F));
            }

            if (!this.effects.isEmpty()) {
                this.height += 3.0F;
            }

            for (Map.Entry<String, StatusEffectInstance> entry : this.effects.entrySet()) {
                String key = entry.getKey();
                StatusEffectInstance eff = entry.getValue();
                HudAnimation anim = this.effectAnims.computeIfAbsent(key, k -> new HudAnimation(250L, 0.0F));

                boolean stillActive = active.stream().anyMatch(e -> e.getEffectType().value().getName().getString().equals(key));
                anim.update(stillActive);

                String label = key + (eff.getAmplifier() > 0 ? " " + (eff.getAmplifier() + 1) : "");
                float neededWidth = HudRenderHelper.getScaledTextWidth(label + " 00:00", 0.75F) + 18.0F;
                this.width = Math.max(this.width, neededWidth);
                this.height += 14.0F * anim.getValue();
            }
        }

        super.update(mouseX, mouseY);
    }

    @Override
    protected void renderComponent(DrawContext context, float mouseX, float mouseY, float alpha) {
        if (mc.player == null || mc.world == null) return;
        super.renderComponent(context, mouseX, mouseY, alpha);

        float offset = 19.0F;
        String toRemove = null;

        for (Map.Entry<String, StatusEffectInstance> entry : this.effects.entrySet()) {
            String key = entry.getKey();
            StatusEffectInstance eff = entry.getValue();
            HudAnimation anim = this.effectAnims.get(key);
            if (anim == null || anim.getValue() <= 0.01F) {
                toRemove = key;
                continue;
            }

            float itemAlpha = alpha * anim.getValue();
            float slide = -3.0F + 3.0F * anim.getValue();

            String effectName = key + (eff.getAmplifier() > 0 ? " " + (eff.getAmplifier() + 1) : "");
            String durationStr;
            if (!eff.isInfinite() && eff.getDuration() < 999999999) {
                int totalSeconds = eff.getDuration() / 20;
                durationStr = String.format("%02d:%02d", totalSeconds / 60, totalSeconds % 60);
            } else {
                durationStr = "**:**";
            }

            int textColor = HudRenderHelper.withAlpha(0xFFE6EAF2, itemAlpha);
            int timeColor = HudRenderHelper.withAlpha(0xFF8AB4F8, itemAlpha);

            HudRenderHelper.drawScaledText(context, effectName, this.x + 6.0F, this.y + offset + slide + 2.0F, 0.74F, textColor, false);
            HudRenderHelper.drawRightScaledText(context, durationStr, this.x + this.width - 6.0F, this.y + offset + slide + 2.0F, 0.74F, timeColor, false);

            offset += 14.0F * anim.getValue();
        }

        if (toRemove != null) {
            this.effects.remove(toRemove);
            this.effectAnims.remove(toRemove);
        }
    }

    @Override
    public boolean show() {
        if (mc.player == null || mc.world == null) return false;
        return !mc.player.getStatusEffects().isEmpty() || mc.currentScreen instanceof ChatScreen || this.alwaysDisplay;
    }
}
