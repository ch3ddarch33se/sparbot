package sparbot;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLLoadCompleteEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;

/**
 * Everything here runs inside your own singleplayer or LAN world. When you join someone else's server that
 * world does not exist, so there is no bot, no command and nothing for the mod to do.
 */
@Mod(modid = "sparbot", name = "SparBot", version = "1.1.0", clientSideOnly = true,
     acceptedMinecraftVersions = "[1.8.9]", acceptableRemoteVersions = "*")
public class SparMod {
    static volatile Match match;

    @Mod.EventHandler
    public void init(FMLInitializationEvent e) {
        MinecraftForge.EVENT_BUS.register(new Events());
        MinecraftForge.EVENT_BUS.register(new Screen());
        MinecraftForge.EVENT_BUS.register(new Freeze());
    }

    @Mod.EventHandler
    public void loaded(FMLLoadCompleteEvent e) {
        Arena.register();
        CustomKit.load();
        Brain.load();
    }

    @Mod.EventHandler
    public void starting(FMLServerStartingEvent e) {
        match = null;
        if (!e.getServer().isDedicatedServer()) e.registerServerCommand(new SparCommand());
    }

    @Mod.EventHandler
    public void stopping(FMLServerStoppingEvent e) { stop(); }

    static void start(EntityPlayerMP player) {
        Match old = match;
        match = null;
        Arena.Home home = null;
        if (old != null) {
            boolean stay = Settings.arena && old.home != null && old.host == player && Arena.is(player.worldObj);
            if (stay) home = old.home; // restarting in the arena
            old.end(!stay);
        }
        if (Settings.arena && home == null) home = Arena.enter(player);
        match = new Match(player, Settings.kit, Settings.mode, home);
    }

    static boolean stop() {
        if (match == null) return false;
        Match m = match;
        match = null;
        m.end(true);
        return true;
    }
}
