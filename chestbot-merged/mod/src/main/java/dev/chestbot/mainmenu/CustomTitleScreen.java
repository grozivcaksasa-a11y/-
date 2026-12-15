package dev.chestbot.mainmenu;

import dev.chestbot.hud.HudAnimation;
import dev.chestbot.hud.HudRenderHelper;
import dev.chestbot.menu.ClickGuiMenuScreen;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public class CustomTitleScreen extends Screen {
    private static boolean once = false;
    private static final List<CustomButton> buttons = new ArrayList<>();

    private boolean active = false;
    private final HudAnimation activeAnimation = new HudAnimation(800L, 0.0F);
    private static final float COLON_RAISE = 2.5F;

    private static final Identifier BG_TEXTURE = Identifier.of("chestbot", "textures/mainmenu/background.png");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.forLanguageTag("ru"));

    public CustomTitleScreen() {
        super(Text.literal("Sanya Client"));
    }

    @Override
    protected void init() {
        super.init();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!once) {
            buttons.add(new CustomButton(Identifier.of("chestbot", "textures/mainmenu/icons/single.png"), "S", 12.0F, () -> mc.setScreen(new SelectWorldScreen(this))));
            buttons.add(new CustomButton(Identifier.of("chestbot", "textures/mainmenu/icons/multi.png"), "M", 12.0F, () -> mc.setScreen(new MultiplayerScreen(this))));
            buttons.add(new CustomButton(Identifier.of("chestbot", "textures/mainmenu/icons/settings.png"), "O", 12.0F, () -> mc.setScreen(new OptionsScreen(this, mc.options))));
            buttons.add(new CustomButton(Identifier.of("chestbot", "textures/mainmenu/icons/gui.png"), "G", 12.0F, () -> mc.setScreen(new ClickGuiMenuScreen())));
            buttons.add(new CustomButton(Identifier.of("chestbot", "textures/mainmenu/icons/quit.png"), "X", 14.0F, mc::scheduleStop));
            once = true;
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.activeAnimation.update(this.active);
        float anim = this.activeAnimation.getValue();

        float textAlpha = 0.55F + 0.45F * anim;
        float timeOffset = lerp(this.height / 2.0F - 24.0F, 68.0F, anim);

        // Вертикальный градиент как в Rockstar MainMenu: rgb(26, 34, 56) -> rgb(5, 3, 12)
        context.fillGradient(0, 0, this.width, this.height, 0xFF1A2238, 0xFF05030C);

        // Если в ресурсах лежит текстура фона — отрисовываем её с плавным зумом 1.1 -> 1.0
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.getResourceManager().getResource(BG_TEXTURE).isPresent()) {
            float zoom = 1.1F - 0.1F * anim;
            context.getMatrices().push();
            context.getMatrices().translate(this.width / 2.0F, this.height / 2.0F, 0.0F);
            context.getMatrices().scale(zoom, zoom, 1.0F);
            context.getMatrices().translate(-this.width / 2.0F, -this.height / 2.0F, 0.0F);
            context.drawTexture(
                RenderLayer::getGuiTextured,
                BG_TEXTURE,
                0,
                0,
                0.0F,
                0.0F,
                this.width,
                this.height,
                this.width,
                this.height,
                0xCCFFFFFF
            );
            context.getMatrices().pop();
        }

        // Дата над часами
        String dateStr = LocalDate.now().format(DATE_FMT);
        dateStr = dateStr.substring(0, 1).toUpperCase(Locale.ROOT) + dateStr.substring(1);
        float dateW = HudRenderHelper.getScaledTextWidth(dateStr, 1.05F);
        HudRenderHelper.drawScaledText(
            context,
            dateStr,
            (this.width - dateW) / 2.0F,
            timeOffset - 16.0F,
            1.05F,
            HudRenderHelper.withAlpha(0xFFFFFFFF, textAlpha),
            false
        );

        // Крупные часы с приподнятым двоеточием (COLON_RAISE)
        String timeStr = LocalTime.now().format(TIME_FMT);
        drawTimeWithRaisedColon(context, timeStr, this.width / 2.0F, timeOffset, 3.6F, HudRenderHelper.withAlpha(0xFFFFFFFF, textAlpha));

        // Подсказка внизу экрана до разблокировки
        float nextAlpha = (155.0F / 255.0F) * (1.0F - anim);
        if (nextAlpha > 0.02F) {
            String hint = "Нажмите ЛКМ или Пробел, чтобы продолжить";
            float hintW = HudRenderHelper.getScaledTextWidth(hint, 0.85F);
            HudRenderHelper.drawScaledText(
                context,
                hint,
                (this.width - hintW) / 2.0F,
                this.height - 18.0F + 3.0F * anim,
                0.85F,
                HudRenderHelper.withAlpha(0xFFFFFFFF, nextAlpha),
                false
            );
        }

        // Имя пользователя ОС снизу после разблокировки
        if (anim > 0.02F && this.height > 320) {
            String userName = System.getProperty("user.name", "Player");
            float userW = HudRenderHelper.getScaledTextWidth(userName, 0.9F);
            float userY = this.height - 24.0F - 5.0F * (1.0F - anim);
            HudRenderHelper.drawScaledText(
                context,
                userName,
                (this.width - userW) / 2.0F,
                userY,
                0.9F,
                HudRenderHelper.withAlpha(0xFFFFFFFF, anim),
                false
            );
        }

        // Поочерёдное выплывание круглых кнопок
        float offset = 0.0F;
        float btnSize = 30.0F;
        float gap = 6.0F;
        float totalWidth = buttons.size() * btnSize + (buttons.size() - 1) * gap;
        float startX = this.width / 2.0F - totalWidth / 2.0F;
        float yPos = this.height > 400 ? this.height / 2.0F + 20.0F : this.height / 1.25F;

        for (int i = 0; i < buttons.size(); i++) {
            CustomButton button = buttons.get(i);
            boolean shouldShow = (buttons.size() - i) > (1.0F - anim) * buttons.size() + 0.5F;
            button.getActiveAnim().update(shouldShow);

            float xPos = startX + offset;
            button.set(xPos, yPos - 5.0F - 10.0F * button.getActiveAnim().getValue(), btnSize, btnSize);
            offset += btnSize + gap;
            button.draw(context, mouseX, mouseY);
        }
    }

    private void drawTimeWithRaisedColon(DrawContext context, String time, float centerX, float y, float scale, int color) {
        int colonIdx = time.indexOf(':');
        if (colonIdx < 0) {
            float w = HudRenderHelper.getScaledTextWidth(time, scale);
            HudRenderHelper.drawScaledText(context, time, centerX - w / 2.0F, y, scale, color, false);
            return;
        }

        String left = time.substring(0, colonIdx);
        String colon = ":";
        String right = time.substring(colonIdx + 1);

        float leftW = HudRenderHelper.getScaledTextWidth(left, scale);
        float colonW = HudRenderHelper.getScaledTextWidth(colon, scale);
        float rightW = HudRenderHelper.getScaledTextWidth(right, scale);
        float totalW = leftW + colonW + rightW;
        float startX = centerX - totalW / 2.0F;

        HudRenderHelper.drawScaledText(context, left, startX, y, scale, color, false);
        HudRenderHelper.drawScaledText(context, colon, startX + leftW, y - COLON_RAISE, scale, color, false);
        HudRenderHelper.drawScaledText(context, right, startX + leftW + colonW, y, scale, color, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (CustomButton customButton : buttons) {
            if (customButton.click(mouseX, mouseY, button)) {
                return true;
            }
        }

        float animProgress = this.activeAnimation.getValue();
        if (animProgress <= 0.01F || animProgress >= 0.99F) {
            this.active = !this.active;
            return true;
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_SPACE || keyCode == GLFW.GLFW_KEY_ENTER) {
            this.active = !this.active;
            return true;
        }
        if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_R) {
            MinecraftClient.getInstance().setScreen(new MultiplayerScreen(this));
            return true;
        }
        if (Screen.hasControlDown() && keyCode == GLFW.GLFW_KEY_T) {
            MinecraftClient.getInstance().setScreen(new SelectWorldScreen(this));
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
