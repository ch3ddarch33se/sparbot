package sparbot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Remembers every block as it was before the round changed it, and puts them all back. */
final class Undo {
    private record Was(BlockState state, CompoundTag data) { }

    private static final int FAR = 96; // blocks further from the fight are none of its business
    private final ServerLevel level;
    private final BlockPos middle;
    private final Map<BlockPos, Was> was = new LinkedHashMap<>();
    private boolean busy;

    Undo(ServerLevel level, BlockPos middle) { this.level = level; this.middle = middle; }

    void before(BlockPos pos) {
        if (busy || !level.getServer().isSameThread() || was.containsKey(pos) || Math.abs(pos.getX() - middle.getX()) > FAR || Math.abs(pos.getZ() - middle.getZ()) > FAR) return;
        BlockEntity e = level.getBlockEntity(pos);
        was.put(pos.immutable(), new Was(level.getBlockState(pos), e == null ? null : e.saveWithFullMetadata(level.registryAccess())));
    }

    /** Puts everything back. Nothing drops, falls or flows while it does. */
    void restore() {
        busy = true;
        int quiet = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;
        List<Map.Entry<BlockPos, Was>> all = new ArrayList<>(was.entrySet());
        for (Map.Entry<BlockPos, Was> b : all) {
            if (level.getBlockEntity(b.getKey()) instanceof Clearable c) c.clearContent();
            level.setBlock(b.getKey(), b.getValue().state, quiet);
            if (b.getValue().data != null) {
                BlockEntity e = BlockEntity.loadStatic(b.getKey(), b.getValue().state, b.getValue().data, level.registryAccess());
                if (e != null) level.setBlockEntity(e);
            }
        }
        was.clear();
        busy = false;
    }

    int size() { return was.size(); }
}
