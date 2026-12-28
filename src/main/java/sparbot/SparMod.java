package sparbot;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;

/**
 * Everything here runs inside your own singleplayer or LAN world. When you join someone else's server that
 * world does not exist, so there is no bot, no command and nothing for the mod to do.
 */
@Mod(modid = "sparbot", name = "SparBot", version = "1.0.0", clientSideOnly = true,
     acceptedMinecraftVersions = "[1.8.9]", acceptableRemoteVersions = "*")
public class SparMod {
    static volatile Match match;

    @Mod.EventHandler
    public void init(FMLInitializationEvent e) {
        MinecraftForge.EVENT_BUS.register(new Events());
        MinecraftForge.EVENT_BUS.register(new Screen());
    }

    @Mod.EventHandler
    public void starting(FMLServerStartingEvent e) {
        match = null;
        if (!e.getServer().isDedicatedServer()) e.registerServerCommand(new SparCommand());
    }

    @Mod.EventHandler
    public void stopping(FMLServerStoppingEvent e) { stop(); }

    static void start(EntityPlayerMP player) {
        stop();
        match = new Match(player, Settings.kit, Settings.watch);
    }

    static boolean stop() {
        if (match == null) return false;
        Match m = match;
        match = null;
        m.end();
        return true;
    }
}
