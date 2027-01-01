package sparbot;

import io.netty.channel.ChannelFutureListener;
import java.util.Set;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;

/** Stands in for a connection. The bot lives in your own game, so nothing is ever sent anywhere. */
final class BotLink extends ServerGamePacketListenerImpl {
    private final SparBot bot;

    BotLink(MinecraftServer server, SparBot bot) {
        super(server, new Nowhere(), bot, CommonListenerCookie.createInitial(bot.getGameProfile(), false));
        this.bot = bot;
    }

    @Override public void send(Packet<?> packet, ChannelFutureListener listener) {
        // the game hands players their knockback as a packet and leaves moving to their own computer
        if (bot != null && packet instanceof ClientboundSetEntityMotionPacket) bot.pushed = bot.getDeltaMovement();
    }

    @Override public void tick() { }
    @Override public boolean hasClientLoaded() { return true; }
    @Override public void disconnect(DisconnectionDetails details) { }
    @Override public void teleport(PositionMoveRotation to, Set<Relative> relatives) { bot.teleportSetPosition(to, relatives); resetPosition(); }

    private static final class Nowhere extends Connection {
        Nowhere() { super(PacketFlow.SERVERBOUND); }
        @Override public void send(Packet<?> packet, ChannelFutureListener listener, boolean flush) { }
        @Override public boolean isConnected() { return true; }
        @Override public boolean isMemoryConnection() { return true; }
        @Override public void setReadOnly() { }
        @Override public void handleDisconnection() { }
        @Override public void disconnect(DisconnectionDetails details) { }
        @Override public void flushChannel() { }
        @Override public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> protocol, T listener) { }
    }
}
