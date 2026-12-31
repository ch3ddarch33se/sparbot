package sparbot;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.util.BlockPos;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

/**
 * Remembers the ground around the fighters, so that lava, water, fire and explosions leave no trace after a round.
 * Blocks that you break, and anything other players change, are left as they are.
 */
final class Undo {
    private static final int AROUND = 3; // chunks
    private final World world;
    private final Map<ChunkCoordIntPair, char[][]> was = new HashMap<ChunkCoordIntPair, char[][]>();

    Undo(World world) { this.world = world; }

    void near(Entity e) {
        int x = (int) Math.floor(e.posX) >> 4, z = (int) Math.floor(e.posZ) >> 4;
        for (int i = x - AROUND; i <= x + AROUND; i++) for (int j = z - AROUND; j <= z + AROUND; j++) {
            ChunkCoordIntPair at = new ChunkCoordIntPair(i, j);
            if (was.containsKey(at) || !world.isBlockLoaded(new BlockPos(i * 16, 64, j * 16), false)) continue;
            ExtendedBlockStorage[] parts = world.getChunkFromChunkCoords(i, j).getBlockStorageArray();
            char[][] copy = new char[parts.length][];
            for (int k = 0; k < parts.length; k++) copy[k] = parts[k] == null ? null : parts[k].getData().clone();
            was.put(at, copy);
        }
    }

    private static int spot(BlockPos p) { return (p.getY() & 15) << 8 | (p.getZ() & 15) << 4 | p.getX() & 15; }

    /** What was there before the fight, or null if it was too far away to be remembered. */
    IBlockState before(BlockPos p) {
        char[][] c = was.get(new ChunkCoordIntPair(p.getX() >> 4, p.getZ() >> 4));
        if (c == null || p.getY() < 0 || p.getY() > 255) return null;
        IBlockState s = c[p.getY() >> 4] == null ? null : Block.BLOCK_STATE_IDS.getByValue(c[p.getY() >> 4][spot(p)]);
        return s == null ? Blocks.air.getDefaultState() : s;
    }

    /** This change is meant to stay. */
    void keep(BlockPos p, IBlockState now) {
        char[][] c = was.get(new ChunkCoordIntPair(p.getX() >> 4, p.getZ() >> 4));
        if (c == null || p.getY() < 0 || p.getY() > 255) return;
        if (c[p.getY() >> 4] == null) c[p.getY() >> 4] = new char[4096];
        c[p.getY() >> 4][spot(p)] = (char) Block.BLOCK_STATE_IDS.get(now);
    }

    int restore() {
        int n = 0;
        for (Map.Entry<ChunkCoordIntPair, char[][]> e : was.entrySet()) {
            Chunk c = world.getChunkFromChunkCoords(e.getKey().chunkXPos, e.getKey().chunkZPos);
            for (int part = 0; part < 16; part++) {
                ExtendedBlockStorage now = c.getBlockStorageArray()[part];
                char[] old = e.getValue()[part];
                if (now == null && old == null) continue;
                for (int i = 0; i < 4096; i++) {
                    char a = old == null ? 0 : old[i], b = now == null ? 0 : now.getData()[i];
                    if (a == b) continue;
                    IBlockState want = a == 0 ? null : Block.BLOCK_STATE_IDS.getByValue(a), have = b == 0 ? null : Block.BLOCK_STATE_IDS.getByValue(b);
                    if (want == null) want = Blocks.air.getDefaultState();
                    BlockPos p = new BlockPos(c.xPosition * 16 + (i & 15), part * 16 + (i >> 8), c.zPosition * 16 + (i >> 4 & 15));
                    // chests, signs and machines keep what is in them: explosions spare them, see Events
                    if (want.getBlock().hasTileEntity(want) || have != null && have.getBlock().hasTileEntity(have)) continue;
                    world.setBlockState(p, want, 2);
                    n++;
                }
            }
        }
        return n;
    }
}
