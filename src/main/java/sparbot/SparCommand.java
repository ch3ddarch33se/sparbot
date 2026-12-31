package sparbot;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ChatComponentText;

class SparCommand extends CommandBase {
    private static final List<String> LEVELS = Arrays.asList("slowest", "easy", "average", "hard", "insane", "limit");
    private static final int[] VALUES = {0, 18, Skill.AVERAGE, 60, 80, 100};

    @Override public String getCommandName() { return "spar"; }
    @Override public String getCommandUsage(ICommandSender s) {
        return "/spar, /spar start [0-100] [kit], /spar watch [kit], /spar 2v2 [kit], /spar ping <ms>, /spar botping <ms>, /spar fps <n>, /spar cps <burst> <regular> <long> or auto, /spar arena <on or off>, /spar hide <on or off>, /spar forget, /spar stop";
    }
    @Override public int getRequiredPermissionLevel() { return 0; }

    /** Works with cheats off, but only for the person whose world it is. */
    @Override public boolean canCommandSenderUseCommand(ICommandSender s) {
        MinecraftServer server = MinecraftServer.getServer();
        return s instanceof EntityPlayerMP && !server.isDedicatedServer() && s.getName().equals(server.getServerOwner());
    }

    @Override public void processCommand(ICommandSender s, String[] args) throws CommandException {
        EntityPlayerMP p = getCommandSenderAsPlayer(s);
        if (args.length == 0) { Screen.openMenu(); return; }
        boolean start = false;
        for (int i = 0; i < args.length; i++) {
            String a = args[i].toLowerCase();
            if (a.equals("stop")) {
                if (!SparMod.stop()) throw new CommandException("There is no match running.");
                return;
            }
            if (a.equals("forget")) { Menu.forget(); p.addChatMessage(new ChatComponentText("The bots forgot what they learned.")); return; }
            if (a.equals("start") || a.equals("watch") || a.equals("2v2")) {
                start = true;
                Settings.mode = a.equals("watch") ? Settings.Mode.WATCH : a.equals("2v2") ? Settings.Mode.DUO : Settings.Mode.FIGHT;
            }
            else if (a.equals("ping") || a.equals("botping")) {
                if (++i >= args.length) throw new CommandException("Say how many ms, like /spar " + a + " 100");
                int ms = parseInt(args[i], 0, Settings.MAX_PING);
                if (a.equals("ping")) Settings.playerPing = ms; else Settings.BOT.ping = ms;
            }
            else if (a.equals("arena") || a.equals("hide")) {
                if (++i >= args.length || !args[i].toLowerCase().matches("on|off")) throw new CommandException("Say on or off, like /spar " + a + " on");
                boolean on = args[i].equalsIgnoreCase("on");
                if (a.equals("arena")) Settings.arena = on; else Settings.hide = on;
            }
            else if (a.equals("fps")) {
                if (++i >= args.length) throw new CommandException("Say how many, like /spar fps 60");
                Settings.BOT.fps = parseInt(args[i], Settings.MIN_FPS, Settings.MAX_FPS);
            }
            else if (a.equals("cps")) {
                if (i + 1 < args.length && args[i + 1].equalsIgnoreCase("auto")) { i++; Settings.BOT.customCps = false; }
                else if (i + 3 < args.length) {
                    int[] v = new int[3];
                    for (int n = 0; n < 3; n++) v[n] = parseInt(args[++i], 1, Settings.MAX_CPS);
                    if (v[0] < v[1] || v[1] < v[2]) throw new CommandException("Go from fast to slow, like /spar cps 18 14 10");
                    Settings.BOT.burst = v[0]; Settings.BOT.regular = v[1]; Settings.BOT.low = v[2];
                    Settings.BOT.customCps = true;
                }
                else throw new CommandException("Give burst, regular and long fight, like /spar cps 18 14 10, or /spar cps auto");
            }
            else if (a.matches("\\d+")) Settings.BOT.skill = parseInt(a, 0, 100);
            else if (LEVELS.contains(a)) Settings.BOT.skill = VALUES[LEVELS.indexOf(a)];
            else {
                Kit k = null;
                for (Kit each : Kit.values()) if (each.name().equalsIgnoreCase(a)) k = each;
                if (k == null) throw new CommandException("I don't know \"" + a + "\". Type /spar for the menu.");
                if (k != Settings.kit && SparMod.match != null) start = true;
                Settings.kit = k;
            }
        }
        if (start) SparMod.start(p);
        else p.addChatMessage(new ChatComponentText("Bot difficulty " + Skill.name(Settings.BOT.skill) + ", bot ping " + Settings.BOT.ping
            + " ms, bot FPS " + Settings.BOT.fps + ", bot CPS " + Menu.cpsText(Settings.BOT) + ", your ping " + Settings.playerPing + " ms, kit " + Settings.kit.name().toLowerCase() + ", endless arena " + (Settings.arena ? "on" : "off") + ", hide fight " + (Settings.hide ? "on" : "off")));
    }

    @Override public List<String> addTabCompletionOptions(ICommandSender s, String[] args, BlockPos pos) {
        List<String> all = new ArrayList<String>(Arrays.asList("start", "watch", "2v2", "stop", "ping", "botping", "fps", "cps", "auto", "arena", "hide", "forget", "on", "off"));
        all.addAll(LEVELS);
        for (Kit k : Kit.values()) all.add(k.name().toLowerCase());
        return getListOfStringsMatchingLastWord(args, all);
    }
}
