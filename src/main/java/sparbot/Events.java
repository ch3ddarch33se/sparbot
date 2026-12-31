package sparbot;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.item.EntityFallingBlock;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityTNTPrimed;
import net.minecraft.entity.item.EntityXPOrb;
import net.minecraft.entity.monster.EntityEndermite;
import net.minecraft.entity.passive.EntityChicken;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityFishHook;
import net.minecraft.entity.projectile.EntityThrowable;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ExplosionEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/** In every handler: no match means do nothing, and a match can only exist in your own world. */
public class Events {
    private static boolean inMatch(Object e) {
        Match m = SparMod.match;
        return m != null && m.has(e);
    }

    @SubscribeEvent public void tick(TickEvent.ServerTickEvent e) {
        spawner = null;
        if (e.phase == TickEvent.Phase.END && SparMod.match != null) SparMod.match.tick();
    }

    /** Tells the bots how that went, which is all they learn from. */
    static void felt(EntityPlayer by, EntityPlayer victim, float damage) {
        double worth = pushing ? 0.15 : Math.min(1.5, 0.4 + damage / 10);
        if (by instanceof SparBot) ((SparBot) by).feel(worth);
        if (victim instanceof SparBot) ((SparBot) victim).feel(-worth);
    }

    static boolean pushing;
    static EntityPlayerMP spawner; // who is using an item right now, to know whose mob comes out

    /**
     * Your own world ignores hits of 0 damage on players, so rods, snowballs and eggs do nothing. 1.8 servers let
     * them through: no damage, but normal knockback, and the hook stays in. This does the same during a match.
     */
    @SubscribeEvent public void push(LivingAttackEvent e) {
        Entity by = e.source.getSourceOfDamage();
        if (pushing || e.ammount != 0 || !(by instanceof EntityFishHook || by instanceof EntityThrowable)) return;
        if (e.entity.worldObj.isRemote || !inMatch(e.entity) || !inMatch(e.source.getEntity()) || e.source.getEntity() == e.entity || !SparMod.match.fighting()) return;
        push(e, by);
    }

    static void push(LivingAttackEvent e, Entity by) {
        e.setCanceled(true);
        pushing = true;
        try {
            boolean hit = e.entity.attackEntityFrom(e.source, 0.0001f); // hurt() takes the damage off again
            if (hit && by instanceof EntityFishHook) ((EntityFishHook) by).caughtEntity = e.entity;
        } finally { pushing = false; }
    }

    @SubscribeEvent(priority = EventPriority.LOW) public void hurt(LivingHurtEvent e) {
        if (!inMatch(e.entity)) return;
        Match m = SparMod.match;
        if (!m.fighting()) { e.setCanceled(true); return; }
        boolean fromOther = m.enemies(e.source.getEntity(), e.entity);
        if (m.kit.noDamage() || pushing) e.ammount = 0;
        if (m.kit == Kit.COMBO && fromOther) e.entityLiving.hurtResistantTime = 13; // hittable again after 3 ticks
        if (fromOther) felt((EntityPlayer) e.source.getEntity(), (EntityPlayer) e.entity, pushing ? 0 : e.ammount);
        m.sore((EntityPlayerMP) e.entity, pushing ? 1.5f : m.kit.noDamage() && fromOther ? 3 : e.ammount);
        if (fromOther && !pushing) m.hit((EntityPlayer) e.entity);
    }

    /** Nobody really dies in a match, the round just resets. */
    @SubscribeEvent(priority = EventPriority.HIGHEST) public void death(LivingDeathEvent e) {
        if (!inMatch(e.entity)) return;
        e.setCanceled(true);
        e.entityLiving.setHealth(e.entityLiving.getMaxHealth());
        SparMod.match.down((EntityPlayerMP) e.entity);
    }

    @SubscribeEvent public void pickup(EntityItemPickupEvent e) { if (e.entityPlayer instanceof SparBot) e.setCanceled(true); }

    /** Swaps whatever the bot fires for a copy that only you can see. */
    @SubscribeEvent public void join(EntityJoinWorldEvent e) {
        if (SparMod.match == null || e.world.isRemote) return;
        Match m = SparMod.match;
        if (e.world == m.world && (m.fighting() || e.entity instanceof EntityXPOrb)) made(m, e.entity);
        if (m.cloak != null) m.cloak.joined(e.entity);
        Entity copy = null;
        for (EntityPlayerMP p : m.fighters()) if (copy == null && p instanceof SparBot) copy = Hidden.copy(e.entity, (SparBot) p);
        if (copy == null) return;
        e.setCanceled(true);
        e.world.spawnEntityInWorld(copy);
    }

    /** Remembers what the fight brings into the world, to take it away after the round. */
    private static void made(Match m, Entity e) {
        EntityPlayerMP by = null;
        if (e instanceof EntityPlayer || e instanceof EntityThrowable || e instanceof EntityFishHook || e instanceof EntityArrow) return;
        if (e instanceof EntityItem || e instanceof EntityXPOrb || e instanceof EntityFallingBlock || e instanceof EntityTNTPrimed) {
            String from = e instanceof EntityItem ? ((EntityItem) e).getThrower() : null;
            if (m.undo != null && (from == null || from.equals(m.host.getName()))) by = close(m, e, 24);
        } else if (spawner != null && spawner.getDistanceToEntity(e) < 8) by = spawner;
        else if (e instanceof EntityChicken || e instanceof EntityEndermite) { // from an egg or a pearl
            for (Object o : e.worldObj.getEntitiesWithinAABB(EntityThrowable.class, e.getEntityBoundingBox().expand(2, 2, 2)))
                if (m.has(((EntityThrowable) o).getThrower())) by = (EntityPlayerMP) ((EntityThrowable) o).getThrower();
        }
        if (by != null) m.made.put(e, by);
    }

    private static EntityPlayerMP close(Match m, Entity e, double most) {
        EntityPlayerMP best = null;
        for (EntityPlayerMP p : m.fighters()) if (p.getDistanceToEntity(e) < (best == null ? most : best.getDistanceToEntity(e))) best = p;
        return best;
    }

    /** Your own mob eggs, boats and the like count as part of the fight too. */
    @SubscribeEvent(priority = EventPriority.LOWEST) public void using(PlayerInteractEvent e) {
        if (!e.world.isRemote && !(e.entityPlayer instanceof SparBot) && inMatch(e.entityPlayer) && SparMod.match.fighting() && e.action != PlayerInteractEvent.Action.LEFT_CLICK_BLOCK) {
            spawner = (EntityPlayerMP) e.entityPlayer;
        }
    }

    private static Cloak cloak(World w) {
        Match m = SparMod.match;
        return m != null && !w.isRemote && w == m.world ? m.cloak : null;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST) public void broke(BlockEvent.BreakEvent e) {
        Match m = SparMod.match; // broken by hand: stays broken
        if (m != null && e.world == m.world && m.undo != null && !e.isCanceled() && e.state.equals(m.undo.before(e.pos))) m.undo.keep(e.pos, net.minecraft.init.Blocks.air.getDefaultState());
        if (cloak(e.world) != null && inMatch(e.getPlayer())) cloak(e.world).block(e.pos, e.state);
    }

    @SubscribeEvent public void bucket(FillBucketEvent e) {
        Cloak c = cloak(e.world);
        if (c == null || !inMatch(e.entityPlayer) || e.target == null || e.target.getBlockPos() == null) return;
        BlockPos p = e.target.getBlockPos(), next = p.offset(e.target.sideHit);
        c.block(p, e.world.getBlockState(p));
        c.block(next, e.world.getBlockState(next));
    }

    @SubscribeEvent public void spread(BlockEvent.NeighborNotifyEvent e) { if (cloak(e.world) != null) cloak(e.world).spread(e.pos, e.state); }

    @SubscribeEvent public void boom(ExplosionEvent.Detonate e) {
        Match m = SparMod.match;
        if (m != null && e.world == m.world && m.undo != null) // chests and the like survive, or what is in them would be lost
            for (java.util.Iterator<BlockPos> i = e.getAffectedBlocks().iterator(); i.hasNext();) if (e.world.getTileEntity(i.next()) != null) i.remove();
        Cloak c = cloak(e.world);
        if (c != null && (inMatch(e.explosion.getExplosivePlacedBy()) || c.near(new BlockPos(e.explosion.getPosition())))) for (BlockPos p : e.getAffectedBlocks()) c.block(p, e.world.getBlockState(p));
    }

    /** While hidden, mobs do not notice either side. */
    @SubscribeEvent public void target(LivingSetAttackTargetEvent e) {
        if (e.target != null && e.entityLiving instanceof EntityLiving && cloak(e.entity.worldObj) != null && inMatch(e.target) && !SparMod.match.made.containsKey(e.entity)) ((EntityLiving) e.entityLiving).setAttackTarget(null);
    }

    /** While hidden, the fight and everyone else cannot hurt each other. */
    @SubscribeEvent(priority = EventPriority.HIGHEST) public void outsider(LivingAttackEvent e) {
        Entity by = e.source.getEntity();
        if (by != null && cloak(e.entity.worldObj) != null && ours(by) != ours(e.entity)) e.setCanceled(true);
    }

    private static boolean ours(Entity e) { return inMatch(e) || SparMod.match.made.containsKey(e); }

    @SubscribeEvent public void place(BlockEvent.PlaceEvent e) {
        Match m = SparMod.match;
        if (m != null && e.world == m.world && m.undo != null && !inMatch(e.player)) m.undo.keep(e.pos, e.placedBlock);
        if (inMatch(e.player) && cloak(e.world) != null) {
            if (e instanceof BlockEvent.MultiPlaceEvent) for (BlockSnapshot s : ((BlockEvent.MultiPlaceEvent) e).getReplacedBlockSnapshots()) cloak(e.world).block(s.pos, s.getReplacedBlock());
            else cloak(e.world).block(e.pos, e.blockSnapshot.getReplacedBlock());
        }
        if (inMatch(e.player) && e instanceof BlockEvent.MultiPlaceEvent) { // beds and doors
            for (BlockSnapshot s : ((BlockEvent.MultiPlaceEvent) e).getReplacedBlockSnapshots())
                if (s.getReplacedBlock().getBlock().getMaterial() == net.minecraft.block.material.Material.air) m.placed(s.pos, e.world.getBlockState(s.pos).getBlock());
        } else if (inMatch(e.player) && e.blockSnapshot.getReplacedBlock().getBlock().getMaterial() == net.minecraft.block.material.Material.air)
            SparMod.match.placed(e.pos, e.placedBlock.getBlock());
    }

    @SubscribeEvent public void login(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.player instanceof EntityPlayerMP && Arena.is(e.player.worldObj)) Arena.rescue((EntityPlayerMP) e.player);
    }

    @SubscribeEvent public void logout(PlayerEvent.PlayerLoggedOutEvent e) { if (SparMod.match != null && e.player == SparMod.match.host) SparMod.stop(); }
}
