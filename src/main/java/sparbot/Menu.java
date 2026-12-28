package sparbot;

import java.io.IOException;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.client.config.GuiCheckBox;
import net.minecraftforge.fml.client.config.GuiSlider;

/** The slider menu. Opens with /spar or the menu key. */
class Menu extends GuiScreen implements GuiSlider.ISlider {
    private int left, top, dropdown;
    private Settings.Fighter open; // whose CPS dropdown is open, if any

    static String cpsText(Settings.Fighter f) { return f.customCps ? f.burst + " / " + f.regular + " / " + f.low : "auto"; }

    private static String dropdownText(int id, Settings.Fighter f, boolean opened) {
        return (id == 21 ? "Red" : id == 22 ? "Blue" : "Bot") + " CPS: " + cpsText(f) + (opened ? " \u25B2" : " \u25BC");
    }

    @Override public void initGui() {
        buttonList.clear();
        left = width / 2 - 155;
        top = Math.max(30, height / 2 - 90);
        buttonList.add(new GuiButton(0, left, top, 150, 20, Settings.watch ? "Mode: watch 2 bots" : "Mode: fight a bot"));
        buttonList.add(new GuiButton(1, left + 160, top, 150, 20, "Kit: " + Settings.kit.name().toLowerCase()));
        if (open != null) {
            // the opened dropdown takes the place of the other sliders
            buttonList.add(new GuiButton(dropdown, left, top + 40, 310, 20, dropdownText(dropdown, open, true)));
            buttonList.add(new GuiCheckBox(30, left + 2, top + 70, "Custom CPS" + (open.customCps ? "" : " (off: the difficulty decides, up to 12)"), open.customCps));
            if (open.customCps) {
                slider(32, 0, 92, "Burst max: ", " CPS", Settings.MAX_CPS, open.burst);
                slider(33, 160, 92, "Regular PvP: ", " CPS", Settings.MAX_CPS, open.regular);
                slider(34, 0, 118, "Long fight low: ", " CPS", Settings.MAX_CPS, open.low);
            }
        } else if (Settings.watch) {
            slider(10, 0, 40, "Red difficulty: ", "", 100, Settings.RED.skill);
            slider(11, 160, 40, "Red ping: ", " ms", Settings.MAX_PING, Settings.RED.ping);
            slider(12, 0, 66, "Blue difficulty: ", "", 100, Settings.BLUE.skill);
            slider(13, 160, 66, "Blue ping: ", " ms", Settings.MAX_PING, Settings.BLUE.ping);
            slider(17, 0, 92, "Red FPS: ", "", Settings.MAX_FPS, Settings.RED.fps);
            slider(18, 160, 92, "Blue FPS: ", "", Settings.MAX_FPS, Settings.BLUE.fps);
            buttonList.add(new GuiButton(21, left, top + 118, 150, 20, dropdownText(21, Settings.RED, false)));
            buttonList.add(new GuiButton(22, left + 160, top + 118, 150, 20, dropdownText(22, Settings.BLUE, false)));
        } else {
            slider(14, 0, 40, "Bot difficulty: ", "", 100, Settings.BOT.skill);
            slider(15, 160, 40, "Bot ping: ", " ms", Settings.MAX_PING, Settings.BOT.ping);
            slider(19, 0, 66, "Bot FPS: ", "", Settings.MAX_FPS, Settings.BOT.fps);
            slider(16, 160, 66, "Your ping: ", " ms", Settings.MAX_PING, Settings.playerPing);
            buttonList.add(new GuiButton(20, left, top + 92, 150, 20, dropdownText(20, Settings.BOT, false)));
        }
        GuiButton stop = new GuiButton(3, left + 160, top + 146, 150, 20, "Stop");
        stop.enabled = SparMod.match != null;
        buttonList.add(new GuiButton(2, left, top + 146, 150, 20, SparMod.match == null ? "Start" : "Restart"));
        buttonList.add(stop);
    }

    private void slider(int id, int x, int y, String name, String unit, int max, int value) {
        GuiSlider s = new GuiSlider(id, left + x, top + y, 150, 20, name, unit, id >= 32 ? 1 : id >= 17 ? Settings.MIN_FPS : 0, max, value, false, true, this);
        label(s, value);
        buttonList.add(s);
    }

    private static boolean difficulty(int id) { return id == 10 || id == 12 || id == 14; }

    private static void label(GuiSlider s, int v) {
        if (difficulty(s.id)) s.displayString = s.dispString + Skill.name(v);
    }

    @Override public void onChangeSliderValue(GuiSlider s) {
        int v = s.getValueInt();
        if (difficulty(s.id) && Math.abs(v - Skill.AVERAGE) <= 1) v = Skill.AVERAGE; // easy to land on
        label(s, v);
        switch (s.id) {
            case 10: Settings.RED.skill = v; break;
            case 11: Settings.RED.ping = v; break;
            case 12: Settings.BLUE.skill = v; break;
            case 13: Settings.BLUE.ping = v; break;
            case 14: Settings.BOT.skill = v; break;
            case 15: Settings.BOT.ping = v; break;
            case 16: Settings.playerPing = v; break;
            case 17: Settings.RED.fps = v; break;
            case 18: Settings.BLUE.fps = v; break;
            case 19: Settings.BOT.fps = v; break;
            case 32: case 33: case 34:
                open.setCps(s.id - 32, v);
                for (GuiButton b : buttonList) { // moving one can push the others along
                    if (b.id == dropdown) b.displayString = dropdownText(dropdown, open, true);
                    if (b == s || b.id < 32 || b.id > 34) continue;
                    GuiSlider o = (GuiSlider) b;
                    int now = b.id == 32 ? open.burst : b.id == 33 ? open.regular : open.low;
                    o.setValue(now);
                    o.displayString = o.dispString + now + o.suffix;
                }
                break;
            default:
        }
    }

    @Override protected void actionPerformed(GuiButton b) throws IOException {
        if (b.id >= 20 && b.id <= 22) { // open or close a CPS dropdown
            dropdown = b.id;
            open = open != null ? null : b.id == 21 ? Settings.RED : b.id == 22 ? Settings.BLUE : Settings.BOT;
            initGui();
        }
        else if (b.id == 30) { open.customCps = ((GuiCheckBox) b).isChecked(); initGui(); }
        else if (b.id == 0) { Settings.watch = !Settings.watch; open = null; initGui(); }
        else if (b.id == 1) { Settings.kit = Kit.values()[(Settings.kit.ordinal() + 1) % Kit.values().length]; initGui(); }
        else if (b.id == 2 || b.id == 3) {
            final boolean start = b.id == 2;
            final MinecraftServer server = mc.getIntegratedServer();
            if (server != null) server.addScheduledTask(new Runnable() {
                @Override public void run() {
                    EntityPlayerMP p = server.getConfigurationManager().getPlayerByUsername(server.getServerOwner());
                    if (!start) SparMod.stop();
                    else if (p != null) SparMod.start(p);
                }
            });
            mc.displayGuiScreen(null);
        }
    }

    @Override public void drawScreen(int x, int y, float partial) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, "SparBot", width / 2, top - 18, 0xFFFFFF);
        drawCenteredString(fontRendererObj, Settings.kit.info, width / 2, top + 25, 0xA0A0A0);
        drawCenteredString(fontRendererObj, "Starting replaces your items. Sliders also work mid-fight.", width / 2, top + 172, 0xA0A0A0);
        super.drawScreen(x, y, partial);
    }

    @Override public boolean doesGuiPauseGame() { return false; }
}
