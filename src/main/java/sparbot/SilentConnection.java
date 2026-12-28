package sparbot;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.network.play.server.S27PacketExplosion;
import net.minecraft.server.MinecraftServer;

/** The bot has no real client, so packets sent to it stop here. Knockback is the one it has to react to. */
class SilentConnection extends NetHandlerPlayServer {
    private final SparBot bot;

    SilentConnection(MinecraftServer server, SparBot bot) {
        super(server, manager(), bot);
        this.bot = bot;
    }

    private static NetworkManager manager() {
        NetworkManager m = new NetworkManager(EnumPacketDirection.SERVERBOUND);
        new EmbeddedChannel(m); // gives the manager a channel, which other mods may look at
        return m;
    }

    @Override public void update() { }

    @Override public void sendPacket(Packet packet) {
        if (packet instanceof S12PacketEntityVelocity) {
            S12PacketEntityVelocity v = (S12PacketEntityVelocity) packet;
            if (v.getEntityID() == bot.getEntityId())
                bot.knock(false, v.getMotionX() / 8000.0, v.getMotionY() / 8000.0, v.getMotionZ() / 8000.0);
        } else if (packet instanceof S27PacketExplosion) {
            S27PacketExplosion x = (S27PacketExplosion) packet;
            bot.knock(true, x.func_149149_c(), x.func_149144_d(), x.func_149147_e());
        }
    }
}
