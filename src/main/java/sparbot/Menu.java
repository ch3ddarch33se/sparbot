package sparbot;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Everything you can set. Sliders work in the middle of a fight, kit and mode from the next match. */
final class Menu extends Screen {
    private int y;

    Menu() { super(Component.literal("SparBot")); }

    @Override protected void init() {
        int left = width / 2 - 155, right = width / 2 + 5;
        text(title, 14);
        y = 34;
        addRenderableWidget(CycleButton.builder((Settings.Mode m) -> Component.literal(m.text), Settings.mode).withValues(Settings.Mode.values()).create(left, y, 150, 20, Component.literal("Mode"), (b, v) -> { Settings.mode = v; rebuildWidgets(); }));
        addRenderableWidget(CycleButton.builder((Kit k) -> Component.literal(k.text), Settings.kit).withValues(Kit.values()).create(right, y, 150, 20, Component.literal("Kit"), (b, v) -> { Settings.kit = v; rebuildWidgets(); }));
        y += 24;
        addRenderableWidget(CycleButton.onOffBuilder(Settings.arena).create(left, y, 150, 20, Component.literal("Endless arena"), (b, v) -> Settings.arena = v));
        if (Settings.mode != Settings.Mode.WATCH) slider(right, 150, "Your ping", Settings.playerPing, 0, Settings.MAX_PING, v -> v + " ms", v -> Settings.playerPing = v);
        y += 30;
        switch (Settings.mode) {
            case WATCH -> { fighter("Red", Settings.RED); fighter("Blue", Settings.BLUE); }
            case DUO -> { fighter("Teammate", Settings.MATE); fighter("SparBot", Settings.BOT); fighter("SparBot2", Settings.FOE2); }
            default -> fighter("Bot", Settings.BOT);
        }
        y += 6;
        boolean on = SparMod.match != null;
        addRenderableWidget(Button.builder(Component.literal(on ? "Restart" : "Start"), b -> { SparMod.begin(minecraft); onClose(); }).bounds(left, y, 150, 20).build());
        Button stop = Button.builder(Component.literal("Stop"), b -> { SparMod.halt(minecraft); onClose(); }).bounds(right, y, 150, 20).build();
        stop.active = on;
        addRenderableWidget(stop);
        text(Component.literal(Settings.kit.info).withStyle(ChatFormatting.GRAY), y + 28);
    }

    private void fighter(String name, Settings.Fighter f) {
        int left = width / 2 - 155;
        slider(left, 150, name + " difficulty", f.skill, 0, 100, Skill::name, v -> f.skill = v);
        slider(left + 160, 73, "Ping", f.ping, 0, Settings.MAX_PING, v -> "" + v, v -> f.ping = v);
        slider(left + 237, 73, "FPS", f.fps, Settings.MIN_FPS, Settings.MAX_FPS, v -> "" + v, v -> f.fps = v);
        y += 24;
    }

    private void slider(int x, int w, String name, int now, int min, int max, IntFunction<String> show, IntConsumer to) {
        addRenderableWidget(new AbstractSliderButton(x, y, w, 20, Component.literal(name + ": " + show.apply(now)), (now - min) / (double) (max - min)) {
            private int at() { return min + (int) Math.round(value * (max - min)); }
            @Override protected void updateMessage() { setMessage(Component.literal(name + ": " + show.apply(at()))); }
            @Override protected void applyValue() { to.accept(at()); }
        });
    }

    private StringWidget text(Component text, int y) {
        StringWidget w = new StringWidget(width / 2 - font.width(text) / 2, y, font.width(text), 9, text, font);
        addRenderableWidget(w);
        return w;
    }

    @Override public boolean isPauseScreen() { return false; }
}
