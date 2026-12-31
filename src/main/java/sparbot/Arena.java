package sparbot;

import java.io.File;
import java.util.ArrayList;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EnumCreatureType;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.network.play.server.S1FPacketSetExperience;
import net.minecraft.util.BlockPos;
import net.minecraft.world.Teleporter;
import net.minecraft.world.World;
import net.minecraft.world.WorldProvider;
import net.minecraft.world.WorldServer;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.biome.WorldChunkManagerHell;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkPrimer;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.AnvilChunkLoader;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.gen.ChunkProviderFlat;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.common.DimensionManager;

/** An endless flat world of its own, so nothing you built is touched. It is never saved: it is fresh every time. */
public class Arena extends WorldProvider {
    private static final int BOTTOM = 60, TOP = 63; // the ground, bedrock to grass
    private static int id = 118;

    /** Runs once every other mod has taken its dimension numbers. */
    static void register() {
        while (DimensionManager.isDimensionRegistered(id) || !DimensionManager.registerProviderType(id, Arena.class, false)) id++;
        DimensionManager.registerDimension(id, id);
    }

    static boolean is(World w) { return w.provider instanceof Arena; }

    /** Where you were before, to put you back afterwards. */
    static class Home {
        final int dimension;
        final double x, y, z;
        final float yaw, pitch;
        Home(int dimension, double x, double y, double z, float yaw, float pitch) {
            this.dimension = dimension; this.x = x; this.y = y; this.z = z; this.yaw = yaw; this.pitch = pitch;
        }
    }

    static Home enter(EntityPlayerMP p) {
        Home home = new Home(p.dimension, p.posX, p.posY, p.posZ, p.rotationYaw, p.rotationPitch);
        WorldServer w = p.mcServer.worldServerForDimension(id);
        ChunkProviderServer chunks = (ChunkProviderServer) w.getChunkProvider();
        if (!(chunks.chunkLoader instanceof Nothing)) chunks.chunkLoader = new Nothing(w.getChunkSaveLocation());
        w.setAllowedSpawnTypes(false, false);
        move(p, new Home(id, Math.floor(w.getWorldBorder().getCenterX()) + 0.5, TOP + 1, Math.floor(w.getWorldBorder().getCenterZ()) + 0.5, 0, 0));
        return home;
    }

    static void leave(EntityPlayerMP p, Home home) { move(p, home); }

    /** For someone who logs in here without a match, which can only happen after a crash. */
    static void rescue(EntityPlayerMP p) {
        WorldServer w = p.mcServer.worldServerForDimension(0);
        BlockPos at = w.getTopSolidOrLiquidBlock(w.getSpawnPoint());
        move(p, new Home(0, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0));
    }

    private static void move(EntityPlayerMP p, final Home to) {
        p.mountEntity(null);
        final WorldServer w = p.mcServer.worldServerForDimension(to.dimension);
        if (p.dimension != to.dimension) {
            p.mcServer.getConfigurationManager().transferPlayerToDimension(p, to.dimension, new Teleporter(w) {
                @Override public void placeInPortal(Entity e, float yaw) { e.setLocationAndAngles(to.x, to.y, to.z, to.yaw, to.pitch); }
                @Override public boolean placeInExistingPortal(Entity e, float yaw) { return true; }
                @Override public boolean makePortal(Entity e) { return true; }
                @Override public void removeStalePortalLocations(long time) { }
            });
            if (!w.playerEntities.contains(p)) w.spawnEntityInWorld(p); // the game skips this when you come from the End
        }
        p.motionX = p.motionY = p.motionZ = 0;
        p.fallDistance = 0;
        p.playerNetServerHandler.setPlayerLocation(to.x, to.y, to.z, to.yaw, to.pitch);
        p.sendPlayerAbilities();
        p.playerNetServerHandler.sendPacket(new S1FPacketSetExperience(p.experience, p.experienceTotal, p.experienceLevel));
    }

    private static IBlockState ground(int y) {
        return y == BOTTOM ? Blocks.bedrock.getDefaultState() : y < TOP ? Blocks.dirt.getDefaultState() : y == TOP ? Blocks.grass.getDefaultState() : Blocks.air.getDefaultState();
    }

    /** Back to flat, empty ground between rounds, whatever was built, dug, blown up, spilled or dropped. */
    static void clean(World w) {
        for (Chunk c : new ArrayList<Chunk>(((ChunkProviderServer) w.getChunkProvider()).loadedChunks)) {
            ExtendedBlockStorage[] parts = c.getBlockStorageArray();
            for (int part = parts.length - 1; part >= BOTTOM >> 4; part--) {
                if (parts[part] == null || parts[part].isEmpty()) continue;
                for (int y = part * 16 + 15; y >= Math.max(BOTTOM, part * 16); y--) {
                    IBlockState want = ground(y);
                    for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++)
                        if (parts[part].get(x, y & 15, z) != want) w.setBlockState(new BlockPos(c.xPosition * 16 + x, y, c.zPosition * 16 + z), want, 2);
                }
            }
        }
        for (Entity e : new ArrayList<Entity>(w.loadedEntityList)) if (!(e instanceof EntityPlayer)) e.setDead();
    }

    // ---- the world itself: always noon, no weather, no mobs ----

    @Override protected void registerWorldChunkManager() { worldChunkMgr = new WorldChunkManagerHell(BiomeGenBase.plains, 0); }
    @Override public IChunkProvider createChunkGenerator() { return new Flat(worldObj); }
    @Override public String getDimensionName() { return "SparBot Arena"; }
    @Override public String getInternalNameSuffix() { return "_sparbot"; }
    @Override public String getSaveFolder() { return "sparbot_arena"; }
    @Override public float calculateCelestialAngle(long time, float partial) { return 0; }
    @Override public int getAverageGroundLevel() { return TOP + 1; }
    @Override public double getVoidFogYFactor() { return 1; }
    @Override public boolean canCoordinateBeSpawn(int x, int z) { return true; }
    @Override public boolean canDoLightning(Chunk c) { return false; }
    @Override public boolean canDoRainSnowIce(Chunk c) { return false; }
    @Override public void calculateInitialWeather() { }
    @Override public void updateWeather() { worldObj.setRainStrength(0); worldObj.setThunderStrength(0); }
    @Override public void setAllowedSpawnTypes(boolean hostile, boolean peaceful) { super.setAllowedSpawnTypes(false, false); }

    /** Saves nothing and finds nothing saved. Forge needs it to be this kind of loader. */
    private static class Nothing extends AnvilChunkLoader {
        Nothing(File folder) { super(folder); }
        @Override public boolean chunkExists(World w, int x, int z) { return false; }
        @Override public Chunk loadChunk(World w, int x, int z) { return null; }
        @Override public void saveChunk(World w, Chunk c) { }
        @Override public void saveExtraChunkData(World w, Chunk c) { }
        @Override public void chunkTick() { }
        @Override public void saveExtraData() { }
    }

    private static class Flat extends ChunkProviderFlat {
        private final World world;
        Flat(World world) { super(world, 0, false, ""); this.world = world; }

        @Override public Chunk provideChunk(int cx, int cz) {
            ChunkPrimer blocks = new ChunkPrimer();
            for (int y = BOTTOM; y <= TOP; y++) for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) blocks.setBlockState(x, y, z, ground(y));
            Chunk c = new Chunk(world, blocks, cx, cz);
            java.util.Arrays.fill(c.getBiomeArray(), (byte) BiomeGenBase.plains.biomeID);
            c.generateSkylightMap();
            c.setTerrainPopulated(true); // no trees, ores or buildings, from the game or from other mods
            c.setLightPopulated(true);
            return c;
        }
        @Override public java.util.List<BiomeGenBase.SpawnListEntry> getPossibleCreatures(EnumCreatureType type, BlockPos pos) { return null; }
    }
}
