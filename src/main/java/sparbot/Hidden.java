package sparbot;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityFishHook;
import net.minecraft.entity.projectile.EntityPotion;
import net.minecraft.entity.projectile.EntityEgg;
import net.minecraft.entity.projectile.EntitySnowball;
import net.minecraft.entity.projectile.EntityThrowable;
import net.minecraft.entity.item.EntityEnderPearl;
import net.minecraft.util.DamageSource;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

/** Copies of the bot's projectiles that are only ever sent to the person sparring. */
final class Hidden {
    private Hidden() { }

    /** Returns a hidden copy, or null if this is not something the bot fired. */
    static Entity copy(Entity e, SparBot bot) {
        Entity copy;
        if (e instanceof Arrow || e instanceof Hook || e instanceof Potion || e instanceof Snow || e instanceof Egg || e instanceof Pearl) return null;
        if (e instanceof EntityArrow && ((EntityArrow) e).shootingEntity == bot) copy = new Arrow(e.worldObj, bot);
        else if (e instanceof EntityFishHook && ((EntityFishHook) e).angler == bot) copy = new Hook(e.worldObj, bot);
        else if (e instanceof EntityPotion && ((EntityPotion) e).getThrower() == bot) copy = new Potion(e.worldObj, bot);
        else if (e instanceof EntityThrowable && ((EntityThrowable) e).getThrower() == bot) {
            if (e instanceof EntityEnderPearl) copy = new Pearl(e.worldObj, bot);
            else if (e instanceof EntitySnowball) copy = new Snow(e.worldObj, bot);
            else if (e instanceof EntityEgg) copy = new Egg(e.worldObj, bot);
            else return null;
        }
        else return null;
        NBTTagCompound tag = new NBTTagCompound();
        e.writeToNBT(tag);
        tag.removeTag("UUIDMost");
        tag.removeTag("UUIDLeast");
        copy.readFromNBT(tag);
        return copy;
    }

    static class Arrow extends EntityArrow {
        private final EntityPlayerMP viewer;
        Arrow(World w, SparBot bot) { super(w); viewer = bot.viewer; shootingEntity = bot; }
        @Override public boolean isSpectatedByPlayer(EntityPlayerMP p) { return p == viewer; }
    }

    static class Hook extends EntityFishHook {
        private final EntityPlayerMP viewer;
        Hook(World w, SparBot bot) { super(w); viewer = bot.viewer; angler = bot; bot.fishEntity = this; }
        @Override public boolean isSpectatedByPlayer(EntityPlayerMP p) { return p == viewer; }
    }

    static class Snow extends EntitySnowball {
        private final EntityPlayerMP viewer;
        Snow(World w, SparBot bot) { super(w, bot); viewer = bot.viewer; }
        @Override public boolean isSpectatedByPlayer(EntityPlayerMP p) { return p == viewer; }
    }

    static class Egg extends EntityEgg {
        private final EntityPlayerMP viewer;
        Egg(World w, SparBot bot) { super(w, bot); viewer = bot.viewer; }
        @Override public boolean isSpectatedByPlayer(EntityPlayerMP p) { return p == viewer; }
    }

    /** The normal pearl only moves players with a real connection. */
    static class Pearl extends EntityEnderPearl {
        private final SparBot bot;
        Pearl(World w, SparBot bot) { super(w, bot); this.bot = bot; }
        @Override protected void onImpact(MovingObjectPosition hit) {
            if (hit.entityHit == bot) return;
            if (hit.entityHit != null) hit.entityHit.attackEntityFrom(DamageSource.causeThrownDamage(this, bot), 0);
            setDead();
            if (!bot.isDead && bot.worldObj == worldObj) bot.pearl(posX, posY, posZ);
        }
        @Override public boolean isSpectatedByPlayer(EntityPlayerMP p) { return p == bot.viewer; }
    }

    static class Potion extends EntityPotion {
        private final EntityPlayerMP viewer;
        private final SparBot bot;
        Potion(World w, SparBot bot) { super(w); viewer = bot.viewer; this.bot = bot; }
        @Override public net.minecraft.entity.EntityLivingBase getThrower() { return bot; }
        @Override public boolean isSpectatedByPlayer(EntityPlayerMP p) { return p == viewer; }
    }
}
