package dev.potacro.sowing;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

public class SowingConfigScreen extends Screen {
    private static final int COLUMN = 150;
    private static final int GAP = 8;
    private static final int ROW = 24;

    private final Screen parent;

    public SowingConfigScreen(Screen parent) {
        super(Text.literal("Sowing Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int left = width / 2 - COLUMN - GAP / 2;
        int right = width / 2 + GAP / 2;
        int y = top();
        toggle(left, y, "Enabled", () -> SowingConfig.enabled, () -> SowingConfig.enabled = !SowingConfig.enabled);
        toggle(right, y, "Auto Refill", () -> SowingConfig.refill, () -> SowingConfig.refill = !SowingConfig.refill);
        y += ROW;
        toggle(left, y, "Sprint Planting", () -> SowingConfig.sweep, () -> SowingConfig.sweep = !SowingConfig.sweep);
        addDrawableChild(new IntSlider(right, y, "Planting Width", SowingConfig.width,
                SowingConfig.MIN_WIDTH, SowingConfig.MAX_WIDTH, value -> SowingConfig.width = value));
        y += ROW;
        toggle(left, y, "Empty Plot Outlines", () -> SowingConfig.showBoxes, () -> SowingConfig.showBoxes = !SowingConfig.showBoxes);
        addDrawableChild(new IntSlider(right, y, "Search Range", SowingConfig.range,
                SowingConfig.MIN_RANGE, SowingConfig.MAX_RANGE, value -> SowingConfig.range = value));
        y += ROW;
        toggle(left, y, "Empty Plot Counter", () -> SowingConfig.showCount, () -> SowingConfig.showCount = !SowingConfig.showCount);
        toggle(right, y, "Sell When Full", () -> SowingConfig.sell, () -> SowingConfig.sell = !SowingConfig.sell);
        y += ROW;
        TextFieldWidget command = new TextFieldWidget(textRenderer, right, y, COLUMN, 20, Text.literal("Sell Command"));
        command.setMaxLength(100);
        command.setText(SowingConfig.sellCommand);
        command.setChangedListener(text -> SowingConfig.sellCommand = text);
        addDrawableChild(command);
        y += ROW + 8;
        addDrawableChild(ButtonWidget.builder(Text.literal("Reset to Defaults"), button -> {
            SowingConfig.reset();
            clearAndInit();
        }).dimensions(left, y, COLUMN, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Done"), button -> close())
                .dimensions(right, y, COLUMN, 20).build());
    }

    private int top() {
        return height / 2 - 62;
    }

    private void toggle(int x, int y, String name, BooleanSupplier value, Runnable flip) {
        addDrawableChild(ButtonWidget.builder(label(name, value.getAsBoolean()), button -> {
            flip.run();
            button.setMessage(label(name, value.getAsBoolean()));
        }).dimensions(x, y, COLUMN, 20).build());
    }

    private static Text label(String name, boolean on) {
        return Text.literal(name + ": " + (on ? "ON" : "OFF"));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xC0101010);
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, top() - 20, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer, "Sell Command", width / 2 - COLUMN - GAP / 2 + 4, top() + ROW * 4 + 6, 0xFFFFFF);
    }

    @Override
    public void close() {
        SowingConfig.save();
        client.setScreen(parent);
    }

    private static final class IntSlider extends SliderWidget {
        private final String name;
        private final int min;
        private final int max;
        private final IntConsumer setter;

        IntSlider(int x, int y, String name, int current, int min, int max, IntConsumer setter) {
            super(x, y, COLUMN, 20, Text.empty(), (current - min) / (double) (max - min));
            this.name = name;
            this.min = min;
            this.max = max;
            this.setter = setter;
            updateMessage();
        }

        private int current() {
            return min + (int) Math.round(value * (max - min));
        }

        @Override
        protected void updateMessage() {
            setMessage(Text.literal(name + ": " + current() + (current() == 1 ? " block" : " blocks")));
        }

        @Override
        protected void applyValue() {
            setter.accept(current());
        }
    }
}
