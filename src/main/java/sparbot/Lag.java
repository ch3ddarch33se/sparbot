package sparbot;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
import net.minecraft.entity.player.EntityPlayerMP;

/** Holds back every packet between your game and your own world, half the ping each way, as a real connection would. */
class Lag extends ChannelDuplexHandler {
    private static final String NAME = "sparbot_ping";

    private static final class Held {
        final Object msg; final ChannelPromise promise; final long due;
        Held(Object msg, ChannelPromise promise, long due) { this.msg = msg; this.promise = promise; this.due = due; }
    }

    private final ArrayDeque<Held> in = new ArrayDeque<Held>(), out = new ArrayDeque<Held>();
    private volatile int ms;

    static void set(EntityPlayerMP p, int ping) {
        Channel c = p.playerNetServerHandler.netManager.channel();
        if (c == null || !c.isOpen()) return;
        Lag lag = (Lag) c.pipeline().get(NAME);
        if (lag == null) {
            if (ping == 0) return;
            c.pipeline().addFirst(NAME, lag = new Lag());
        }
        lag.ms = ping;
    }

    @Override public void channelRead(ChannelHandlerContext ctx, Object msg) {
        if (ms == 0 && in.isEmpty()) ctx.fireChannelRead(msg);
        else hold(ctx, in, msg, null);
    }

    @Override public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
        if (ms == 0 && out.isEmpty()) ctx.write(msg, promise);
        else hold(ctx, out, msg, promise);
    }

    private void hold(final ChannelHandlerContext ctx, final ArrayDeque<Held> queue, Object msg, ChannelPromise promise) {
        long now = System.nanoTime(), due = now + ms * 500000L;
        if (!queue.isEmpty()) due = Math.max(due, queue.getLast().due); // packets never overtake each other
        queue.add(new Held(msg, promise, due));
        ctx.executor().schedule(new Runnable() {
            @Override public void run() {
                while (!queue.isEmpty() && queue.getFirst().due <= System.nanoTime()) {
                    Held h = queue.removeFirst();
                    if (h.promise == null) ctx.fireChannelRead(h.msg);
                    else ctx.writeAndFlush(h.msg, h.promise);
                }
            }
        }, due - now + 1000, TimeUnit.NANOSECONDS);
    }
}
