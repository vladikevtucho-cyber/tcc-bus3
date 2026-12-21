package com.tccbus;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.function.IntConsumer;

/** Окно настроек, открывается кнопкой в меню «Настройки». */
public class TccConfigScreen extends Screen {
    private final Screen parent;

    public TccConfigScreen(Screen parent) {
        super(Component.literal("ТЦК Бусик"));
        this.parent = parent;
    }

    private static Component targetLabel(TccConfig c) {
        return Component.literal("Приезжает за убийство: " + c.target.label);
    }

    @Override
    protected void init() {
        TccConfig c = TccConfig.get();
        int w = 220, x = this.width / 2 - w / 2, y = this.height / 2 - 96, step = 24;

        addRenderableWidget(CycleButton.onOffBuilder(c.enabled)
                .create(x, y, w, 20, Component.literal("Мод включён"), (b, v) -> c.enabled = v));

        addRenderableWidget(Button.builder(targetLabel(c), b -> {
            c.target = c.target.next();
            b.setMessage(targetLabel(c));
        }).bounds(x, y + step, w, 20).build());

        addRenderableWidget(CycleButton.onOffBuilder(c.sound)
                .create(x, y + step * 2, w, 20, Component.literal("Звук"), (b, v) -> c.sound = v));

        addRenderableWidget(new IntSlider(x, y + step * 3, w, "Скорость сцены (%)", 50, 200, c.speed, v -> c.speed = v));

        addRenderableWidget(CycleButton.onOffBuilder(c.flipVan)
                .create(x, y + step * 4, w, 20, Component.literal("Развернуть бусик (если едет задом)"), (b, v) -> c.flipVan = v));

        addRenderableWidget(Button.builder(Component.literal("Проверить бусик"), b -> {
            TccConfig.save();
            Minecraft.getInstance().setScreen(null);   // закрыть меню, чтобы увидеть сцену
            TccBusMod.startTest();
        }).bounds(x, y + step * 5 + 6, w, 20).build());

        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                .bounds(x, y + step * 6 + 10, w, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        g.drawCenteredString(this.font, this.title, this.width / 2, this.height / 2 - 118, 0xFFFFFFFF);
    }

    @Override
    public void onClose() {
        TccConfig.save();
        Minecraft.getInstance().setScreen(parent);
    }

    /** Ползунок с целыми значениями. */
    private static class IntSlider extends AbstractSliderButton {
        private final String label;
        private final int min, max;
        private final IntConsumer onChange;

        IntSlider(int x, int y, int w, String label, int min, int max, int value, IntConsumer onChange) {
            super(x, y, w, 20, Component.empty(), (value - min) / (double) (max - min));
            this.label = label;
            this.min = min;
            this.max = max;
            this.onChange = onChange;
            updateMessage();
        }

        private int current() {
            return min + (int) Math.round(this.value * (max - min));
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal(label + ": " + current()));
        }

        @Override
        protected void applyValue() {
            onChange.accept(current());
        }
    }
}
