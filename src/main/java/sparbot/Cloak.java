package sparbot;

import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.item.EntityFallingBlock;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityTNTPrimed;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityFishHook;
import net.minecraft.entity.projectile.EntityThrowable;
import net.minecraft.init.Blocks;
import net.minecraft.network.Packet;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.*;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

/**
 * Hides the whole fight from everyone else in your world. The other players' connections are filtered, so their games
 * never hear about you, your projectiles, changed blocks or the sounds. The bots are always hidden, see SparBot.
 */
class Cloak {
    private static final String NAME = "sparbot_cloak";
    private static final double NEAR = 5; // sounds and particles carry no owner, so they are matched by place

    private final Match match;
    private final Set<Integer> ids = Collections.newSetFromMap(new ConcurrentHashMap<Integer, Boolean>());
    private final Map<BlockPos, IBlockState> blocks = new ConcurrentHashMap<BlockPos, IBlockState>(); // what the others should keep seeing
    private final List<Entity> things = new ArrayList<Entity>();
    private volatile double[][] spots = new double[0][];
    private volatile boolean on = true;

    Cloak(Match match) {
        this.match = match;
        ids.add(match.host.getEntityId());
        tick();
    }

    void tick() {
        for (EntityPlayerMP p : others()) {
            Channel c = p.playerNetServerHandler.netManager.channel();
            if (c == null || !c.isOpen() || c.pipeline().get(NAME) != null || c.pipeline().get("packet_handler") == null) continue;
            c.pipeline().addBefore("packet_handler", NAME, new Filter());
            p.playerNetServerHandler.sendPacket(new S13PacketDestroyEntities(match.host.getEntityId()));
        }
        List<double[]> now = new ArrayList<double[]>();
        for (Entity e : match.fighters()) now.add(new double[]{e.posX, e.posY, e.posZ});
        for (int i = things.size() - 1; i >= 0; i--) {
            Entity e = things.get(i);
            now.add(new double[]{e.posX, e.posY, e.posZ});
            if (e.isDead) things.remove(i);
        }
        spots = now.toArray(new double[0][]);
        for (Object o : new ArrayList<Entity>(match.world.loadedEntityList)) if (o instanceof EntityLiving) forget((EntityLiving) o);
    }

    void forget(EntityLiving mob) {
        if (match.made.containsKey(mob)) return; // spawned in the fight, so part of it
        if (match.has(mob.getAttackTarget())) mob.setAttackTarget(null);
        if (match.has(mob.getAITarget())) mob.setRevengeTarget(null);
    }

    private List<EntityPlayerMP> others() {
        List<EntityPlayerMP> all = new ArrayList<EntityPlayerMP>();
        for (Object o : match.host.mcServer.getConfigurationManager().playerEntityList) if (o != match.host) all.add((EntityPlayerMP) o);
        return all;
    }

    /** Something new in the world: is it part of the fight? */
    void joined(Entity e) {
        if (e.worldObj != match.world) return;
        BlockPos at = new BlockPos(e);
        boolean ours = match.made.containsKey(e) || (e instanceof EntityArrow ? match.has(((EntityArrow) e).shootingEntity)
            : e instanceof EntityThrowable ? match.has(((EntityThrowable) e).getThrower())
            : e instanceof EntityFishHook ? match.has(((EntityFishHook) e).angler)
            : e instanceof EntityTNTPrimed ? match.has(((EntityTNTPrimed) e).getTntPlacedBy()) || blocks.containsKey(at)
            : e instanceof EntityItem ? match.host.getName().equals(((EntityItem) e).getThrower()) || blocks.containsKey(at)
            : e instanceof EntityFallingBlock && blocks.containsKey(at));
        if (!ours) return;
        ids.add(e.getEntityId());
        things.add(e);
    }

    /** This block is about to change, or just did. Only the first look counts. */
    void block(BlockPos pos, IBlockState before) { if (!blocks.containsKey(pos)) blocks.put(new BlockPos(pos), before); }

    /** Water, lava and fire spreading from something the fight put there. They only ever replace air or small plants. */
    void spread(BlockPos pos, IBlockState now) {
        IBlockState was = match.undo == null ? null : match.undo.before(pos);
        if (was == null) was = Blocks.air.getDefaultState();
        boolean burnt = now.getBlock() == Blocks.air && was.getBlock().getMaterial() != Material.air;
        if (blocks.containsKey(pos) || !runs(now) && !burnt) return;
        for (EnumFacing f : EnumFacing.values())
            if (blocks.containsKey(pos.offset(f)) && runs(match.world.getBlockState(pos.offset(f)))) { block(pos, was); return; }
    }

    private static boolean runs(IBlockState s) { return s.getBlock().getMaterial().isLiquid() || s.getBlock().getMaterial() == Material.fire; }

    /** Shows everything as it really is again. */
    void end() {
        on = false;
        for (EntityPlayerMP p : others()) {
            Channel c = p.playerNetServerHandler.netManager.channel();
            if (c != null && c.pipeline().get(NAME) != null) c.pipeline().remove(NAME);
        }
        for (BlockPos pos : blocks.keySet()) match.world.markBlockForUpdate(pos);
        EntityPlayerMP host = match.host;
        if (host.isDead || host.worldObj != match.world) return;
        for (Object o : ((WorldServer) match.world).getEntityTracker().getTrackingPlayers(host)) {
            if (o == host) continue;
            EntityPlayerMP p = (EntityPlayerMP) o;
            p.playerNetServerHandler.sendPacket(new S0CPacketSpawnPlayer(host));
            p.playerNetServerHandler.sendPacket(new S1CPacketEntityMetadata(host.getEntityId(), host.getDataWatcher(), true));
            p.playerNetServerHandler.sendPacket(new S19PacketEntityHeadLook(host, (byte) (host.getRotationYawHead() * 256 / 360)));
            for (int i = 0; i < 5; i++) p.playerNetServerHandler.sendPacket(new S04PacketEntityEquipment(host.getEntityId(), i, host.getEquipmentInSlot(i)));
        }
    }

    // ---- the filter, one for each other player ----

    private boolean near(double x, double y, double z) {
        for (double[] s : spots) if (Math.abs(s[0] - x) < NEAR && Math.abs(s[1] - y) < NEAR && Math.abs(s[2] - z) < NEAR) return true;
        return false;
    }

    boolean near(BlockPos p) { return blocks.containsKey(p) || near(p.getX() + 0.5, p.getY(), p.getZ() + 0.5); }

    private static S23PacketBlockChange fake(BlockPos pos, IBlockState state) throws IOException {
        PacketBuffer b = new PacketBuffer(Unpooled.buffer());
        b.writeBlockPos(pos);
        b.writeVarIntToBuffer(Block.BLOCK_STATE_IDS.get(state));
        S23PacketBlockChange p = new S23PacketBlockChange();
        p.readPacketData(b);
        return p;
    }

    /** The entity a packet is about. They all start with it. */
    private static int entity(Packet<?> p) throws IOException {
        boolean plain = p instanceof S19PacketEntityStatus || p instanceof S1BPacketEntityAttach;
        PacketBuffer b = new PacketBuffer(Unpooled.buffer());
        p.writePacketData(b);
        return plain ? b.readInt() : b.readVarIntFromBuffer();
    }

    private static boolean aboutEntity(Object p) {
        return p instanceof S0CPacketSpawnPlayer || p instanceof S11PacketSpawnExperienceOrb || p instanceof S0EPacketSpawnObject || p instanceof S14PacketEntity || p instanceof S18PacketEntityTeleport
            || p instanceof S19PacketEntityHeadLook || p instanceof S19PacketEntityStatus || p instanceof S12PacketEntityVelocity || p instanceof S1CPacketEntityMetadata
            || p instanceof S04PacketEntityEquipment || p instanceof S0BPacketAnimation || p instanceof S1BPacketEntityAttach || p instanceof S1DPacketEntityEffect
            || p instanceof S1EPacketRemoveEntityEffect || p instanceof S20PacketEntityProperties || p instanceof S25PacketBlockBreakAnim || p instanceof S0DPacketCollectItem;
    }

    private class Filter extends ChannelOutboundHandlerAdapter {
        @Override public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
            if (!on) { ctx.write(msg, promise); return; }
            boolean drop = false;
            if (aboutEntity(msg)) drop = ids.contains(entity((Packet<?>) msg));
            else if (msg instanceof S23PacketBlockChange) {
                BlockPos p = ((S23PacketBlockChange) msg).getBlockPosition();
                IBlockState was = blocks.get(p);
                if (was != null) msg = fake(p, was);
            }
            else if (msg instanceof S24PacketBlockAction) drop = blocks.containsKey(((S24PacketBlockAction) msg).getBlockPosition());
            else if (msg instanceof S35PacketUpdateTileEntity) drop = blocks.containsKey(((S35PacketUpdateTileEntity) msg).getPos());
            else if (msg instanceof S28PacketEffect) drop = near(((S28PacketEffect) msg).getSoundPos());
            else if (msg instanceof S29PacketSoundEffect) { S29PacketSoundEffect s = (S29PacketSoundEffect) msg; drop = near(s.getX(), s.getY(), s.getZ()); }
            else if (msg instanceof S2APacketParticles) { S2APacketParticles s = (S2APacketParticles) msg; drop = near(s.getXCoordinate(), s.getYCoordinate(), s.getZCoordinate()); }
            else if (msg instanceof S27PacketExplosion) { S27PacketExplosion s = (S27PacketExplosion) msg; drop = near(s.getX(), s.getY(), s.getZ()); }
            if (drop) { promise.setSuccess(); return; }
            ctx.write(msg, promise);
            // these carry many blocks at once, so the hidden ones are put right straight after
            if (msg instanceof S22PacketMultiBlockChange || msg instanceof S21PacketChunkData || msg instanceof S26PacketMapChunkBulk)
                for (Map.Entry<BlockPos, IBlockState> e : blocks.entrySet()) if (covers(msg, e.getKey())) ctx.write(fake(e.getKey(), e.getValue()));
        }
    }

    private static boolean covers(Object msg, BlockPos p) {
        int x = p.getX() >> 4, z = p.getZ() >> 4;
        if (msg instanceof S21PacketChunkData) return ((S21PacketChunkData) msg).getChunkX() == x && ((S21PacketChunkData) msg).getChunkZ() == z;
        if (msg instanceof S26PacketMapChunkBulk) {
            S26PacketMapChunkBulk m = (S26PacketMapChunkBulk) msg;
            for (int i = 0; i < m.getChunkCount(); i++) if (m.getChunkX(i) == x && m.getChunkZ(i) == z) return true;
            return false;
        }
        for (S22PacketMultiBlockChange.BlockUpdateData d : ((S22PacketMultiBlockChange) msg).getChangedBlocks()) if (d.getPos().equals(p)) return true;
        return false;
    }
}
