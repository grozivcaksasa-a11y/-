package dev.chestbot.hud.impl;

import dev.chestbot.hud.HudAnimation;
import dev.chestbot.hud.HudElement;
import dev.chestbot.hud.HudRenderHelper;
import java.util.Locale;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;

public class TargetHud extends HudElement {
    private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    public boolean rayTrace = true;
    public ArmorMode armorMode = ArmorMode.NUMBER;

    private final HudAnimation content = new HudAnimation(300L, 0.0F);
    private final HudAnimation health = new HudAnimation(250L, 0.0F);
    private final HudAnimation golden = new HudAnimation(250L, 0.0F);
    private final HudAnimation number = new HudAnimation(250L, 0.0F);
    private final HudAnimation copyAnim = new HudAnimation(200L, 0.0F);

    private LivingEntity target;
    private LivingEntity externalTarget;
    private long copyTimestamp = 0L;

    public enum ArmorMode {
        NONE,
        NUMBER,
        ICON
    }

    public TargetHud() {
        super("TargetHud");
    }

    public void setExternalTarget(LivingEntity target) {
        this.externalTarget = target;
    }

    @Override
    public void update(float mouseX, float mouseY) {
        super.update(mouseX, mouseY);
        this.width = 112.0F;
        this.height = 32.0F;
    }

    @Override
    protected void renderComponent(DrawContext context, float mouseX, float mouseY, float alpha) {
        LivingEntity resolved = resolveTarget();
        if (resolved != null) {
            this.target = resolved;
        }
        if (this.target == null) return;

        boolean hoverName = mouseX >= this.x + 30.0F && mouseX <= this.x + 92.0F && mouseY >= this.y + 5.0F && mouseY <= this.y + 14.0F;
        boolean copied = (System.currentTimeMillis() - copyTimestamp) < 1000L;

        this.copyAnim.update(hoverName || copied);
        this.content.update(this.animation.getValue() * this.visible.getValue() >= 0.95F);

        float maxHp = Math.max(1.0F, this.target.getMaxHealth());
        float curHp = Math.max(0.0F, this.target.getHealth());
        float absHp = Math.max(0.0F, this.target.getAbsorptionAmount());

        this.health.update(curHp / maxHp);
        this.golden.update(absHp / 20.0F);
        this.number.update(curHp + absHp);

        // Отрисовка брони и предметов в руках под карточкой
        if (this.armorMode != ArmorMode.NONE && this.content.getValue() > 0.05F) {
            renderEquipment(context, alpha * this.content.getValue());
        }

        // Основная карточка TargetHud
        int bgColor = HudRenderHelper.withAlpha(0xD912141A, alpha);
        int borderColor = HudRenderHelper.withAlpha(this.dragging ? 0xFF55AAFF : 0x38FFFFFF, alpha);
        HudRenderHelper.drawRoundedBox(context, this.x, this.y, this.width, this.height, bgColor, borderColor);

        // Голова игрока или заглушка
        int headX = Math.round(this.x + 6.0F);
        int headY = Math.round(this.y + 6.0F);
        if (this.target instanceof AbstractClientPlayerEntity player) {
            PlayerSkinDrawer.draw(context, player.getSkinTextures(), headX, headY, 20);
        } else {
            HudRenderHelper.drawRoundedBox(context, headX, headY, 20.0F, 20.0F, HudRenderHelper.withAlpha(0xFF232733, alpha), borderColor);
            HudRenderHelper.drawScaledText(context, "?", headX + 7.0F, headY + 5.0F, 1.0F, HudRenderHelper.withAlpha(0xFFFFFFFF, alpha), false);
        }

        // Имя цели + индикатор копирования
        String displayName = this.target.getName().getString();
        if (displayName.length() > 12) {
            displayName = displayName.substring(0, 12) + "..";
        }
        String nameLabel = copied ? "Copied!" : displayName;
        int nameColor = HudRenderHelper.withAlpha(copied ? 0xFF55FF88 : 0xFFFFFFFF, alpha);
        HudRenderHelper.drawScaledText(context, nameLabel, this.x + 31.0F, this.y + 7.0F, 0.78F, nameColor, false);

        // Числовое значение HP справа
        String hpText = String.format(Locale.US, "%.1f", this.number.getValue());
        HudRenderHelper.drawRightScaledText(context, hpText, this.x + this.width - 6.0F, this.y + 7.5F, 0.72F, HudRenderHelper.withAlpha(0xFF60A5FA, alpha), false);

        // Полоска здоровья (фон + основное HP + золотые сердца)
        float barX = this.x + 31.0F;
        float barY = this.y + this.height - 9.0F;
        float barW = this.width - 37.0F;
        float barH = 3.5F;

        HudRenderHelper.drawRoundedBox(context, barX, barY, barW, barH, HudRenderHelper.withAlpha(0xFF252936, alpha), 0);

        float hpW = barW * Math.max(0.0F, Math.min(1.0F, this.health.getValue()));
        if (hpW > 0.5F) {
            HudRenderHelper.drawRoundedBox(context, barX, barY, hpW, barH, HudRenderHelper.withAlpha(0xFF3B82F6, alpha), 0);
        }

        float goldW = barW * Math.max(0.0F, Math.min(1.0F, this.golden.getValue()));
        if (goldW > 0.5F) {
            HudRenderHelper.drawRoundedBox(context, barX + barW - goldW, barY, goldW, barH, HudRenderHelper.withAlpha(0xFFFFDC51, alpha), 0);
        }
    }

    private void renderEquipment(DrawContext context, float alpha) {
        float offsetX = 0.0F;
        float itemY = this.y + this.height + 3.0F;
        int bgColor = HudRenderHelper.withAlpha(0xCC12141A, alpha);
        int borderColor = HudRenderHelper.withAlpha(0x30FFFFFF, alpha);

        boolean isEating = this.target.isUsingItem() && this.target.getActiveItem().contains(DataComponentTypes.FOOD);
        float pulse = isEating ? (float) (Math.sin(System.currentTimeMillis() / 100.0) * 0.5 + 0.5) : 1.0F;

        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack armorStack = this.target.getEquippedStack(slot);
            if (armorStack.isEmpty()) continue;

            if (this.armorMode == ArmorMode.ICON) {
                HudRenderHelper.drawRoundedBox(context, this.x + offsetX, itemY, 13.0F, 13.0F, bgColor, borderColor);
                context.getMatrices().push();
                context.getMatrices().translate(this.x + offsetX + 1.5F, itemY + 1.5F, 0.0F);
                context.getMatrices().scale(0.62F, 0.62F, 1.0F);
                context.drawItem(armorStack, 0, 0);
                context.getMatrices().pop();
                offsetX += 15.0F;
            } else {
                String pct = calculateDurabilityPercent(armorStack);
                float boxW = HudRenderHelper.getScaledTextWidth(pct, 0.68F) + 6.0F;
                HudRenderHelper.drawRoundedBox(context, this.x + offsetX, itemY, boxW, 11.0F, bgColor, borderColor);
                HudRenderHelper.drawScaledText(context, pct, this.x + offsetX + 3.0F, itemY + 2.5F, 0.68F, HudRenderHelper.withAlpha(0xFFFFFFFF, alpha), false);
                offsetX += boxW + 2.0F;
            }
        }

        ItemStack[] hands = new ItemStack[]{this.target.getMainHandStack(), this.target.getOffHandStack()};
        for (ItemStack handStack : hands) {
            if (handStack.isEmpty()) continue;
            float itemAlpha = (isEating && this.target.getActiveItem() == handStack) ? alpha * (0.55F + 0.45F * pulse) : alpha;
            int handBg = HudRenderHelper.withAlpha(0xCC12141A, itemAlpha);

            HudRenderHelper.drawRoundedBox(context, this.x + offsetX, itemY, 13.0F, 13.0F, handBg, borderColor);
            context.getMatrices().push();
            context.getMatrices().translate(this.x + offsetX + 1.5F, itemY + 1.5F, 0.0F);
            context.getMatrices().scale(0.62F, 0.62F, 1.0F);
            context.drawItem(handStack, 0, 0);
            context.getMatrices().pop();
            offsetX += 15.0F;
        }
    }

    private String calculateDurabilityPercent(ItemStack stack) {
        if (!stack.isEmpty() && stack.isDamageable()) {
            int max = stack.getMaxDamage();
            int dmg = stack.getDamage();
            if (dmg >= max) return "0%";
            double pct = 100.0 - ((double) dmg / max) * 100.0;
            return String.format("%.0f%%", pct);
        }
        return "100%";
    }

    private LivingEntity resolveTarget() {
        if (this.externalTarget != null && this.externalTarget.isAlive()) {
            return this.externalTarget;
        }
        if (this.rayTrace && mc.targetedEntity instanceof LivingEntity living) {
            return living;
        }
        if (mc.currentScreen instanceof ChatScreen) {
            return mc.player;
        }
        return null;
    }

    @Override
    public boolean onMouseClicked(double mouseX, double mouseY, int button) {
        if (this.target != null && button == 0 && mouseX >= this.x + 30.0F && mouseX <= this.x + 92.0F && mouseY >= this.y + 5.0F && mouseY <= this.y + 14.0F) {
            mc.keyboard.setClipboard(this.target.getName().getString());
            this.copyTimestamp = System.currentTimeMillis();
            return true;
        }
        return super.onMouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean show() {
        return resolveTarget() != null;
    }
}
