package sparbot;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/** What the mixins call. Does nothing unless a match is on in that world. */
public final class Hooks {
    private Hooks() { }

    public static void block(Level level, BlockPos pos) {
        Match m = SparMod.match;
        if (m != null && level == m.level) m.undo.before(pos);
    }

    /** True from the moment a kit is handed out until your own items are back. */
    public static boolean sparring(ServerPlayer p) { return p instanceof SparBot || busy != null && p.getUUID().equals(busy); }
    static volatile java.util.UUID busy;

    public static void leaving(ServerPlayer p) {
        Match m = SparMod.match;
        if (m != null && m.host == p) SparMod.stop();
    }

    public static void fresh(ServerLevel level, Entity e) {
        Match m = SparMod.match;
        if (m != null && level == m.level) m.fresh(e);
    }
}
