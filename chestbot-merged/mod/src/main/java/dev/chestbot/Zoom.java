package dev.chestbot;

/** Плавный зум: клавиша зажата — угол обзора делится на кратность. */
public final class Zoom {
    private static float cur = 1f;
    private Zoom() {}

    public static void tick(boolean held) {
        float target = ChestBotConfig.zoom && held ? ChestBotConfig.zoomFactor / 10f : 1f;
        cur += (target - cur) * 0.35f;
        if (Math.abs(cur - target) < 0.005f) cur = target;
    }

    public static float factor() { return cur; }
}
