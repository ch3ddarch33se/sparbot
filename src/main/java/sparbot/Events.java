package sparbot;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.world.BlockEvent;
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
        if (e.phase == TickEvent.Phase.END && SparMod.match != null) SparMod.match.tick();
    }

    @SubscribeEvent(priority = EventPriority.LOW) public void hurt(LivingHurtEvent e) {
        if (!inMatch(e.entity)) return;
        Match m = SparMod.match;
        if (!m.fighting()) { e.setCanceled(true); return; }
        boolean fromOther = inMatch(e.source.getEntity()) && e.source.getEntity() != e.entity;
        if (m.kit.noDamage()) e.ammount = 0;
        if (m.kit == Kit.COMBO && fromOther) e.entityLiving.hurtResistantTime = 13; // hittable again after 3 ticks
        if (fromOther) m.hit((EntityPlayer) e.entity);
    }

    /** Nobody really dies in a match, the round just resets. */
    @SubscribeEvent(priority = EventPriority.HIGHEST) public void death(LivingDeathEvent e) {
        if (!inMatch(e.entity)) return;
        e.setCanceled(true);
        e.entityLiving.setHealth(e.entityLiving.getMaxHealth());
        SparMod.match.finish(e.entity == SparMod.match.two);
    }

    @SubscribeEvent public void pickup(EntityItemPickupEvent e) { if (e.entityPlayer instanceof SparBot) e.setCanceled(true); }

    /** Swaps whatever the bot fires for a copy that only you can see. */
    @SubscribeEvent public void join(EntityJoinWorldEvent e) {
        if (SparMod.match == null || e.world.isRemote) return;
        Match m = SparMod.match;
        Entity copy = Hidden.copy(e.entity, m.two);
        if (copy == null && m.watch) copy = Hidden.copy(e.entity, (SparBot) m.one);
        if (copy == null) return;
        e.setCanceled(true);
        e.world.spawnEntityInWorld(copy);
    }

    @SubscribeEvent public void place(BlockEvent.PlaceEvent e) {
        if (inMatch(e.player) && e.blockSnapshot.getReplacedBlock().getBlock().getMaterial() == net.minecraft.block.material.Material.air)
            SparMod.match.placed(e.pos, e.placedBlock.getBlock());
    }

    @SubscribeEvent public void logout(PlayerEvent.PlayerLoggedOutEvent e) { if (SparMod.match != null && e.player == SparMod.match.host) SparMod.stop(); }
}
