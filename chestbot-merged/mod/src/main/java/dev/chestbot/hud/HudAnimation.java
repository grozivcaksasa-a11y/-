package dev.chestbot.hud;

import net.minecraft.util.math.MathHelper;

public class HudAnimation {
    private float value;
    private long lastTime = System.currentTimeMillis();
    private final long durationMs;

    public HudAnimation(long durationMs, float initialValue) {
        this.durationMs = Math.max(1L, durationMs);
        this.value = initialValue;
    }

    public void update(boolean targetState) {
        update(targetState ? 1.0F : 0.0F);
    }

    public void update(float targetValue) {
        long now = System.currentTimeMillis();
        float delta = (now - lastTime) / (float) durationMs;
        lastTime = now;
        if (delta > 0.25F) delta = 0.25F;

        float diff = targetValue - value;
        if (Math.abs(diff) < 0.001F) {
            value = targetValue;
        } else {
            value += diff * MathHelper.clamp(delta * 6.0F, 0.0F, 1.0F);
        }
    }

    public float getValue() {
        return value;
    }

    public void setValue(float value) {
        this.value = value;
        this.lastTime = System.currentTimeMillis();
    }
}
