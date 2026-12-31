package sparbot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.util.MovementInput;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityInteractEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerUseItemEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/** Holds you still between rounds: no moving, hitting, using, placing or breaking. Looking and your inventory still work. */
public class Freeze {
    private static final class Still extends MovementInput {
        final MovementInput was;
        Still(MovementInput was) { this.was = was; }
    }

    private static boolean frozen() {
        Match m = SparMod.match;
        return m != null && m.frozen();
    }

    private static void stop(Event e, Entity who) {
        if (frozen() && (who.worldObj.isRemote || SparMod.match.has(who))) e.setCanceled(true);
    }

    @SubscribeEvent public void tick(TickEvent.ClientTickEvent e) {
        EntityPlayerSP p = Minecraft.getMinecraft().thePlayer;
        if (e.phase != TickEvent.Phase.START || p == null) return;
        if (frozen()) {
            if (!(p.movementInput instanceof Still)) p.movementInput = new Still(p.movementInput);
            p.motionX = p.motionZ = 0;
            p.setSprinting(false);
            GameSettings keys = Minecraft.getMinecraft().gameSettings;
            for (KeyBinding k : new KeyBinding[]{keys.keyBindAttack, keys.keyBindUseItem}) {
                KeyBinding.setKeyBindState(k.getKeyCode(), false);
                while (k.isPressed()) { } // forget clicks made while frozen
            }
        } else if (p.movementInput instanceof Still) p.movementInput = ((Still) p.movementInput).was;
    }

    @SubscribeEvent public void mouse(MouseEvent e) {
        if ((e.button == 0 || e.button == 1) && e.buttonstate && frozen()) e.setCanceled(true);
    }

    /** Between rounds nothing hurts or pushes anyone. */
    @SubscribeEvent(priority = EventPriority.HIGH) public void attack(LivingAttackEvent e) {
        Match m = SparMod.match;
        if (m == null || !m.has(e.entity)) return;
        Entity by = e.source.getEntity();
        if (!m.fighting() || m.isOut(e.entity) || (by != e.entity && m.has(by) && !m.enemies(by, e.entity))) e.setCanceled(true); // no hurting your own side
    }

    @SubscribeEvent public void hit(AttackEntityEvent e) { stop(e, e.entityPlayer); }
    @SubscribeEvent public void entity(EntityInteractEvent e) { stop(e, e.entityPlayer); }
    @SubscribeEvent public void block(PlayerInteractEvent e) { stop(e, e.entityPlayer); }
    @SubscribeEvent public void use(PlayerUseItemEvent.Start e) { stop(e, e.entityPlayer); }
    @SubscribeEvent public void dig(PlayerEvent.BreakSpeed e) { stop(e, e.entityPlayer); }
    @SubscribeEvent public void broke(BlockEvent.BreakEvent e) { stop(e, e.getPlayer()); }
}
