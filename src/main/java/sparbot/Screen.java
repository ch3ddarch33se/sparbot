package sparbot;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import org.lwjgl.input.Keyboard;

/** The menu key and the watch mode numbers. */
public class Screen {
    private final KeyBinding key = new KeyBinding("Open SparBot menu", Keyboard.KEY_K, "SparBot");

    Screen() { ClientRegistry.registerKeyBinding(key); }

    static void openMenu() {
        final Minecraft mc = Minecraft.getMinecraft();
        mc.addScheduledTask(new Runnable() {
            @Override public void run() { if (mc.isSingleplayer()) mc.displayGuiScreen(new Menu()); }
        });
    }

    @SubscribeEvent public void key(InputEvent.KeyInputEvent e) {
        if (key.isPressed() && Minecraft.getMinecraft().isSingleplayer()) openMenu(); // only in your own world
    }

    @SubscribeEvent public void overlay(RenderGameOverlayEvent.Text e) {
        Match m = SparMod.match;
        if (m == null || !m.watch || Minecraft.getMinecraft().gameSettings.showDebugInfo) return;
        FontRenderer f = Minecraft.getMinecraft().fontRendererObj;
        int w = e.resolution.getScaledWidth();
        side(f, 4, (SparBot) m.one, m.oneWins, Settings.RED);
        side(f, w - 140, m.two, m.twoWins, Settings.BLUE);
        List<String> notes = Coach.notes();
        int y = 89; // under the numbers, clear of the chat
        for (String n : notes) {
            f.drawStringWithShadow(n, (w - f.getStringWidth(n)) / 2f, y, 0xFFFFFF);
            y += 11;
        }
    }

    private void side(FontRenderer f, int x, SparBot b, int wins, Settings.Fighter set) {
        SparBot.Stats s = b.stats;
        String[] lines = {
            Coach.color(b.getName()) + EnumChatFormatting.BOLD + b.getName() + EnumChatFormatting.WHITE + "  won " + wins,
            "Health " + String.format("%.1f", b.getHealth() / 2),
            "Hits " + s.hits + ", combo " + s.combo,
            "Clicking " + b.cpsNow() + " CPS",
            "Clicks that hit " + Coach.percent(s.hits, s.swings) + "%",
            "Sprint hits " + Coach.percent(s.sprintHits, s.hits) + "%",
            EnumChatFormatting.GRAY + "Level " + Skill.name(set.skill) + ", " + set.ping + " ms, " + set.fps + " FPS"};
        for (int i = 0; i < lines.length; i++) f.drawStringWithShadow(lines[i], x, 4 + i * 11, 0xFFFFFF);
    }
}
