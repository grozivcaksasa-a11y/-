package dev.chestbot.hud;

public class GridLine {
    private final Type type;
    private final float pos;
    private boolean active;

    public GridLine(Type type, float pos) {
        this.type = type;
        this.pos = pos;
    }

    public Type getType() {
        return type;
    }

    public float getPos() {
        return pos;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public enum Type {
        HORIZONTAL,
        VERTICAL
    }
}
