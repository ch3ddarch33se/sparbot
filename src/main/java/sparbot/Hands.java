package sparbot;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.*;
import net.minecraft.block.material.Material;
import net.minecraft.entity.item.EntityTNTPrimed;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.*;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.*;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.World;
import sparbot.Brain.Trick;
import sparbot.Gear.Use;

/**
 * How a bot plays whatever is in its inventory. It has to do it like you: put the item in its hotbar, take it in hand,
 * bring its crosshair onto the block or along the arc, and then click, within normal reach.
 */
final class Hands {
    private final SparBot bot;
    private Trick job;
    private int jobTicks, step, shots, rest, potWait, wait;
    private BlockPos cell, water, cake;
    private EnumFacing from; // the side of you that the bot is on
    private boolean sipping, covered, tryFall;
    private int fall, scoop, cakeTicks, mobs;

    Hands(SparBot bot) { this.bot = bot; }

    void reset() {
        job = null;
        jobTicks = step = shots = rest = potWait = wait = fall = scoop = cakeTicks = mobs = 0;
        cell = water = cake = null;
        sipping = covered = false;
        arrange();
    }

    private World world() { return bot.worldObj; }
    private ItemStack at(int slot) { return bot.inventory.getStackInSlot(slot); }
    private Use use(int slot) { return Gear.use(at(slot), world()); }

    /** The hotbar slot with something for this, or -1. */
    int slot(Use u) {
        for (int i = 0; i < 9; i++) if (use(i) == u) return i;
        return -1;
    }

    private int slot(Block b) {
        for (int i = 0; i < 9; i++) if (at(i) != null && Block.getBlockFromItem(at(i).getItem()) == b) return i;
        return -1;
    }

    // ---- sorting its inventory ----

    private static final Use[] ORDER = {Use.ROD, Use.BOW, Use.HEAL, Use.APPLE, Use.BLOCK, Use.PEARL, Use.BUFF, Use.LAVA, Use.WEB, Use.HARM, Use.THROW, Use.TNT,
        Use.LIGHTER, Use.WATER, Use.FOOD, Use.TOOL, Use.MOB, Use.POWER, Use.CACTUS, Use.BED, Use.MILK, Use.LADDER, Use.COVER, Use.CAKE};

    /** Before "Fight!" it puts on its best armor and sorts its hotbar, as you can. */
    private void arrange() {
        for (int part = 0; part < 4; part++) {
            int best = -1;
            for (int i = 0; i < 36; i++) if (fits(i, part) && Gear.armor(at(i)) > Gear.armor(best < 0 ? bot.inventory.armorInventory[part] : at(best))) best = i;
            if (best >= 0) wear(best, part);
        }
        List<Integer> top = new ArrayList<Integer>();
        int weapon = 0;
        for (int i = 1; i < 36; i++) if (Gear.damage(at(i)) > Gear.damage(at(weapon))) weapon = i;
        if (Gear.damage(at(weapon)) > 0) top.add(weapon);
        for (Use u : ORDER) for (int i = 0; i < 36; i++) {
            if (use(i) != u || top.contains(i)) continue;
            boolean same = false;
            for (int j : top) same |= use(j) == u && (u != Use.BUFF || at(j).getMetadata() == at(i).getMetadata());
            if (!same) top.add(i);
        }
        for (int i = 0; i < 36; i++) if (use(i) == Use.HEAL && !top.contains(i)) top.add(Math.min(top.size(), 9), i);
        for (int i = 0; i < 36; i++) if (!top.contains(i)) top.add(i);
        ItemStack[] now = bot.inventory.mainInventory.clone();
        for (int i = 0; i < 36; i++) bot.inventory.mainInventory[i] = now[top.get(i)];
        bot.inventory.currentItem = 0;
    }

    private boolean fits(int slot, int part) { return use(slot) == Use.ARMOR && 3 - ((ItemArmor) at(slot).getItem()).armorType == part; }

    private void wear(int slot, int part) {
        ItemStack old = bot.inventory.armorInventory[part];
        bot.inventory.armorInventory[part] = at(slot);
        bot.inventory.setInventorySlotContents(slot, old);
    }

    /** Opens its inventory and puts this in the hotbar. That takes time, and it can't move or hit meanwhile. */
    void fetch(int slot) {
        int put = -1;
        for (int i = 0; i < 9 && put < 0; i++) if (at(i) == null) put = i;
        for (int i = 8; i >= 0 && put < 0; i--) if (use(i) == Use.NONE || use(i) == Use.ARMOR || use(i) == Use.AMMO) put = i;
        for (int i = 8; i > 0 && put < 0; i--) for (int j = 0; j < i; j++) if (use(j) == use(i) && use(i) != Use.WEAPON) put = i;
        if (put < 0) put = bot.weapon() == 8 ? 7 : 8;
        ItemStack old = at(put);
        bot.inventory.setInventorySlotContents(put, at(slot));
        bot.inventory.setInventorySlotContents(slot, old);
        bot.busy();
    }

    /** Refills what ran out in its hotbar, when there is a moment for it. */
    private boolean restock(double dist) {
        if (--wait > 0) return false;
        wait = 15;
        for (int part = 0; part < 4; part++) if (bot.inventory.armorInventory[part] == null)
            for (int i = 0; i < 36; i++) if (fits(i, part)) { wear(i, part); bot.busy(); Coach.note(bot, "put on spare armor"); return true; }
        double have = 0, spare = 0;
        int better = -1;
        for (int i = 0; i < 36; i++) {
            double d = Gear.damage(at(i));
            if (i < 9) have = Math.max(have, d); else if (d > spare) { spare = d; better = i; }
        }
        if (spare > have + 1 && have < 2) { fetch(better); return true; } // its weapon broke
        if (dist < 6 && !bot.stuck()) return false;
        for (Use u : ORDER) {
            if (u == Use.CAKE || u == Use.MILK || slot(u) >= 0) continue;
            boolean room = false; // only over something it has twice, or that is no use
            for (int i = 0; i < 9; i++) room |= at(i) == null || use(i) == Use.NONE || use(i) == Use.AMMO;
            if (room || u == Use.BLOCK && bot.stuck()) for (int i = 9; i < 36; i++) if (use(i) == u) { fetch(i); return true; }
        }
        return false;
    }

    // ---- clicking ----

    private boolean fine(BlockPos p) { return world().getBlockState(p).getBlock().isReplaceable(world(), p); }
    private boolean firm(BlockPos p) { return world().getBlockState(p).getBlock().getMaterial().blocksMovement() && !fine(p); }

    /** Right-clicks this side of a block, once the item is in hand and its crosshair is there. */
    private boolean click(int slot, BlockPos on, EnumFacing side) {
        bot.setSneaking(opens(on)); // or it would open the chest instead
        boolean ready = bot.hold(slot);
        bot.aim(on.getX() + 0.5 + side.getFrontOffsetX() * 0.5, on.getY() + 0.5 + side.getFrontOffsetY() * 0.5, on.getZ() + 0.5 + side.getFrontOffsetZ() * 0.5, false);
        MovingObjectPosition hit = bot.looking();
        if (!ready || hit == null || bot.placeCooldown > 0) return false;
        BlockPos p = hit.getBlockPos();
        boolean plant = p.equals(on.offset(side)) && fine(p); // tall grass in the way is replaced, as for you
        if (!plant && (!p.equals(on) || hit.sideHit != side)) return false;
        if (at(slot).getItem() instanceof ItemBucket) { bot.use(); bot.swingItem(); bot.placeCooldown = 4; return true; }
        bot.place(slot, p, hit.sideHit, hit);
        return true;
    }

    private boolean opens(BlockPos p) {
        Block b = world().getBlockState(p).getBlock();
        return b.hasTileEntity(world().getBlockState(p)) || b instanceof BlockWorkbench || b instanceof BlockAnvil || b instanceof BlockDoor || b instanceof BlockFenceGate
            || b instanceof BlockTrapDoor || b instanceof BlockBed || b instanceof BlockLever || b instanceof BlockButton || b instanceof BlockCake;
    }

    /** Right-clicks something standing there: a bed, a lever, a cake. */
    private boolean touch(BlockPos p) {
        bot.setSneaking(false);
        bot.aim(p.getX() + 0.5, p.getY() + 0.2, p.getZ() + 0.5, false);
        MovingObjectPosition hit = bot.looking();
        if (hit == null || !hit.getBlockPos().equals(p) || bot.placeCooldown > 0) return false;
        bot.place(bot.inventory.currentItem, p, hit.sideHit, hit);
        return true;
    }

    /** Is the top of this block within reach and in plain sight? */
    private boolean clear(BlockPos on) {
        Vec3 eye = bot.eyes(), top = new Vec3(on.getX() + 0.5, on.getY() + 1, on.getZ() + 0.5);
        if (eye.distanceTo(top) > 4.3 || eye.yCoord < top.yCoord + 0.3) return false;
        MovingObjectPosition hit = world().rayTraceBlocks(eye, top.addVector(0, -0.05, 0), false, false, false);
        return hit != null && (hit.getBlockPos().equals(on) || hit.getBlockPos().equals(on.up()) && fine(on.up()));
    }

    private BlockPos floor(double x, double y, double z) {
        BlockPos p = new BlockPos(x, y + 0.01, z);
        for (int i = 0; i < 3; i++, p = p.down()) if (firm(p.down())) return p.down();
        return null;
    }

    /** The angle to throw something at, or NaN if it won't get that far. Potions leave the hand 20 degrees higher. */
    private float arc(double dist, double height, double speed, double fall, float higher) {
        double lo = -80, hi = 45;
        for (int n = 0; n < 18; n++) {
            double mid = (lo + hi) / 2, y = fly(dist, mid, speed, fall);
            if (y < height) lo = mid; else hi = mid;
        }
        return Math.abs(fly(dist, hi, speed, fall) - height) > 1.5 ? Float.NaN : (float) -hi + higher;
    }

    private static double fly(double dist, double angle, double speed, double fall) {
        double a = Math.toRadians(angle), x = 0, y = 0, vx = speed * Math.cos(a), vy = speed * Math.sin(a);
        for (int t = 0; t < 80; t++) {
            if (x + vx >= dist) return y + vy * (dist - x) / vx;
            x += vx; y += vy; vx *= 0.99; vy = vy * 0.99 - fall;
        }
        return -99;
    }

    private boolean toss(int slot, Vec3 to, double speed, double fall, float higher) {
        double dx = to.xCoord - bot.posX, dz = to.zCoord - bot.posZ;
        float pitch = arc(Math.hypot(dx, dz), to.yCoord - (bot.posY + bot.getEyeHeight() - 0.1), speed, fall, higher);
        if (Float.isNaN(pitch)) pitch = -35 + higher;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        boolean ready = bot.hold(slot);
        bot.turn(yaw, pitch, true);
        double off = 3 + bot.skill().aimError;
        if (!ready || Math.abs(MathHelper.wrapAngleTo180_float(yaw - bot.rotationYaw)) > off || Math.abs(pitch - bot.rotationPitch) > off) return false;
        bot.use();
        bot.swingItem();
        return true;
    }

    // ---- staying alive ----

    /** Falling, burning, or something about to blow up next to it. */
    boolean emergency(Vec3 at) {
        double items = bot.skill().items;
        if (bot.motionY < -0.6 && bot.fallDistance > 2.5 && !bot.onGround) {
            if (fall++ == 0) tryFall = bot.getRNG().nextDouble() < items;
            if (tryFall && fall > bot.delay() && land(at)) return true;
        } else fall = 0;
        if (scoop > 0 && water != null) { // takes its water back
            scoop--;
            int empty = slot(Use.BUCKET);
            if (world().getBlockState(water).getBlock().getMaterial() != Material.water || empty < 0 || bot.getDistanceSqToCenter(water) > 16) scoop = 0;
            else if (!bot.isBurning()) {
                boolean ready = bot.hold(empty);
                bot.aim(water.getX() + 0.5, water.getY() + 0.5, water.getZ() + 0.5, false);
                if (ready && bot.rotationPitch > 45) { bot.use(); bot.swingItem(); }
                return true;
            }
        }
        int bucket = slot(Use.WATER);
        if (bucket >= 0 && !world().provider.doesWaterVaporize() && bot.onGround && !bot.isInWater() && (bot.isBurning() && !bot.isPotionActive(Potion.fireResistance) || webbed() != null)
                && (bot.inventory.currentItem == bucket || bot.getRNG().nextDouble() < items * 0.2)) {
            BlockPos under = floor(bot.posX, bot.posY, bot.posZ);
            if (under != null) {
                if (click(bucket, under, EnumFacing.UP)) { water = under.up(); scoop = 40; Coach.note(bot, "put water under itself and took it back"); }
                return true;
            }
        }
        BlockPos web = webbed();
        if (web != null && Math.hypot(at.xCoord - bot.posX, at.zCoord - bot.posZ) > 3.2) { bot.cut(web); return true; }
        return flee();
    }

    private BlockPos webbed() {
        BlockPos feet = new BlockPos(bot.posX, bot.posY + 0.1, bot.posZ);
        return world().getBlockState(feet).getBlock() == Blocks.web ? feet : world().getBlockState(feet.up()).getBlock() == Blocks.web ? feet.up() : null;
    }

    private boolean land(Vec3 at) {
        BlockPos p = new BlockPos(bot.posX, bot.posY, bot.posZ);
        int down = 0;
        while (down < 40 && p.getY() - down > 0 && !firm(p.down(down))) down++;
        if (down >= 40 || p.getY() - down <= 0) { // nothing below: a pearl is all that helps
            int pearl = slot(Use.PEARL);
            if (pearl < 0 || job == Trick.PEARL && rest > 0) return false;
            if (toss(pearl, at, 1.5, 0.03, 0)) { tryFall = false; Coach.note(bot, "saved itself with a pearl"); }
            return true;
        }
        int soft = world().provider.doesWaterVaporize() ? -1 : slot(Use.WATER);
        if (soft < 0) soft = slot(Use.WEB);
        if (soft < 0) soft = slot(Blocks.slime_block);
        if (soft < 0) return false;
        BlockPos on = p.down(down);
        boolean pour = use(soft) == Use.WATER;
        if (bot.getEntityBoundingBox().minY - on.getY() - 1 > 9) { bot.hold(soft); bot.turn(bot.rotationYaw, 90, false); return true; }
        if (click(soft, on, EnumFacing.UP)) {
            tryFall = false;
            if (pour) { water = on.up(); scoop = 40; }
            Coach.note(bot, "broke its fall");
        }
        return true;
    }

    /** Runs from lit TNT and hissing creepers. */
    private boolean flee() {
        double x = 0, z = 0;
        for (Object o : world().getEntitiesWithinAABB(net.minecraft.entity.Entity.class, bot.getEntityBoundingBox().expand(6, 4, 6))) {
            net.minecraft.entity.Entity e = (net.minecraft.entity.Entity) o;
            if (!(e instanceof EntityTNTPrimed && ((EntityTNTPrimed) e).fuse < 60 || e instanceof EntityCreeper && ((EntityCreeper) e).getCreeperState() > 0) || e.ticksExisted <= bot.delay()) continue;
            x += bot.posX - e.posX; z += bot.posZ - e.posZ;
        }
        double len = Math.hypot(x, z);
        if (len < 0.01) return false;
        job = null;
        if (!bot.ground(bot.posX + x / len * 0.9, bot.posZ + z / len * 0.9)) return false;
        bot.walk(bot.posX + x / len * 3, bot.posZ + z / len * 3, bot.isCollidedHorizontally);
        bot.setSprinting(bot.getFoodStats().getFoodLevel() > 6);
        return true;
    }

    // ---- eating, drinking and potions for itself ----

    private boolean has(Potion p, int amplifier) {
        PotionEffect e = bot.getActivePotionEffect(p);
        return e != null && e.getAmplifier() >= amplifier && e.getDuration() > 40;
    }

    /** How much it wants this now. 0 is not at all. */
    private double want(ItemStack s, double dist, boolean low, boolean hurt) {
        Item i = s.getItem();
        int food = bot.getFoodStats().getFoodLevel();
        double hungry = food <= 6 ? 7 : food <= 14 && dist > 8 ? 2 : hurt && food < 18 && dist > 8 ? 3 : 0;
        switch (Gear.use(s, world())) {
            case HEAL: case BUFF:
                double sum = 0;
                for (PotionEffect e : Gear.effects(s)) sum += want(e, dist, low, hurt);
                return Gear.splash(s) || sum >= 5 || dist > 6 ? sum : 0; // a drink takes a while
            case APPLE:
                if (s.getMetadata() == 1) return low ? 9 : !has(Potion.resistance, 0) && (dist > 5 || hurt) ? 8 : 0;
                return low && bot.getAbsorptionAmount() == 0 ? 5 : hurt && dist > 6 && !has(Potion.regeneration, 0) ? 3 : hungry > 5 ? 4 : 0;
            case MILK:
                double bad = 0;
                for (Object o : bot.getActivePotionEffects()) {
                    PotionEffect e = (PotionEffect) o;
                    if (e.getDuration() < 80) continue;
                    if (Gear.bad(e)) bad += e.getPotionID() == Potion.poison.id || e.getPotionID() == Potion.wither.id ? 5 : 3;
                    else bad -= 4;
                }
                return dist > 4 ? bad : 0;
            case FOOD:
                if (hungry == 0 || i == Items.spider_eye || i == Items.poisonous_potato || i instanceof ItemFishFood && s.getMetadata() == 3) return 0;
                if (i == Items.rotten_flesh || i == Items.chicken) return food <= 6 ? 1 : 0; // may make it sick
                return hungry + ((ItemFood) i).getHealAmount(s) * 0.05;
            default: return 0;
        }
    }

    private double want(PotionEffect e, double dist, boolean low, boolean hurt) {
        int id = e.getPotionID(), amp = e.getAmplifier();
        if (Gear.bad(e)) return -5;
        if (id == Potion.heal.id) return low ? 10 : 0;
        if (id == Potion.fireResistance.id) return has(Potion.fireResistance, 0) ? 0 : bot.isBurning() || bot.isInLava() ? 7 : 1;
        if (id == Potion.waterBreathing.id) return bot.getAir() < 100 && !has(Potion.waterBreathing, 0) ? 6 : 0;
        if (id == Potion.saturation.id) return bot.getFoodStats().getFoodLevel() < 16 ? 3 : 0;
        if (has(Potion.potionTypes[id], amp)) return 0;
        if (id == Potion.regeneration.id) return low ? 6 : hurt ? 5 : 0;
        if (id == Potion.damageBoost.id) return 4.5;
        if (id == Potion.moveSpeed.id || id == Potion.resistance.id) return 4;
        if (id == Potion.absorption.id || id == Potion.healthBoost.id) return 3;
        return id == Potion.jump.id || id == Potion.invisibility.id ? 0.5 : 0;
    }

    /** Heals, eats and takes potions. True while it is at it. */
    boolean care(Vec3 at, double dist) {
        if (potWait > 0) potWait--;
        if (sipping) {
            if (bot.isUsingItem()) { bot.retreat(at, dist); return true; }
            sipping = false;
        }
        if (cake != null) return cake(at, dist);
        if (job != null || !bot.idle()) return false;
        float most = bot.getMaxHealth();
        boolean low = bot.healthSeen() <= most * 0.45f && bot.getHealth() <= most * 0.6f, hurt = bot.healthSeen() < most * 0.75f;
        int best = -1;
        double top = 0;
        for (int i = 0; i < 9; i++) if (at(i) != null && !(potWait > 0 && Gear.splash(at(i)))) {
            double v = want(at(i), dist, low, hurt);
            if (v > top) { top = v; best = i; }
        }
        if (best < 0) {
            if (low && potWait == 0) for (int i = 9; i < 36; i++) if (at(i) != null && want(at(i), dist, true, true) > 0) {
                fetch(i);
                Coach.note(bot, "had to stop and refill its hotbar, which is a free hit for the other one");
                return true;
            }
            int slot = slot(Use.CAKE), food = bot.getFoodStats().getFoodLevel();
            if (slot >= 0 && bot.onGround && (food <= 6 || food <= 14 && dist > 8)) return bake(slot, at, dist);
            return bot.onGround && restock(dist);
        }
        boolean pot = Gear.splash(at(best));
        double keen = bot.skill().items * 0.3;
        if (bot.inventory.currentItem != best && !(pot && low) && bot.getRNG().nextDouble() > keen) return false;
        if (pot) {
            if (!bot.onGround && !low) return false;
            boolean ready = bot.hold(best);
            bot.turn(bot.rotationYaw, 88, false); // it has to look down first
            bot.setSprinting(false);
            if (!ready || bot.rotationPitch < 70) return true;
            Coach.note(bot, low ? "threw a health pot at its feet before getting too low" : "threw a potion at its feet to be stronger");
            bot.use();
            potWait = Math.max(6, bot.skill().reaction * 3 / 50);
            return true;
        }
        if (low && !covered && dist > 2.6 && dist < 7 && bot.onGround && wall() >= 0 && bot.getRNG().nextDouble() < bot.skill().items) {
            covered = true;
            start(Trick.COVER, at);
            return true;
        }
        if (!bot.hold(best)) { bot.retreat(at, dist); return true; }
        Use u = use(best);
        bot.use();
        sipping = bot.isUsingItem();
        if (sipping) { covered = false; Coach.note(bot, u == Use.APPLE ? "backed off to eat a golden apple" : u == Use.FOOD ? "ate, as it can't sprint or heal when hungry" : "backed off to drink"); }
        return sipping;
    }

    private boolean bake(int slot, Vec3 at, double dist) {
        double len = Math.max(0.01, dist);
        BlockPos on = floor(bot.posX - (at.xCoord - bot.posX) / len * 1.3, bot.posY, bot.posZ - (at.zCoord - bot.posZ) / len * 1.3);
        if (on == null || !clear(on) || !fine(on.up())) return false;
        if (cakeTicks++ > 40) { cakeTicks = 0; wait = 40; return false; }
        if (click(slot, on, EnumFacing.UP)) { cake = on.up(); cakeTicks = 0; }
        return true;
    }

    private boolean cake(Vec3 at, double dist) {
        if (++cakeTicks > 60 || dist < 3.5 || world().getBlockState(cake).getBlock() != Blocks.cake || !bot.canEat(false)) { cake = null; cakeTicks = 0; return false; }
        touch(cake);
        return true;
    }

    // ---- tricks against you ----

    boolean busy() { return job != null; }

    private int wall() { int s = slot(Use.COVER); return s >= 0 ? s : slot(Use.BLOCK); }

    private static EnumFacing toward(double dx, double dz) {
        return Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? EnumFacing.EAST : EnumFacing.WEST) : dz > 0 ? EnumFacing.SOUTH : EnumFacing.NORTH;
    }

    private void start(Trick t, Vec3 at) {
        job = t;
        jobTicks = step = shots = 0;
        from = toward(bot.posX - at.xCoord, bot.posZ - at.zCoord);
        BlockPos under = floor(at.xCoord, at.yCoord, at.zCoord);
        cell = under == null ? null : under.up();
        if (t == Trick.TNT || t == Trick.BED || t == Trick.CACTUS) cell = beside(under);
        if (t == Trick.COVER) {
            EnumFacing to = from.getOpposite();
            BlockPos on = floor(bot.posX + to.getFrontOffsetX(), bot.posY, bot.posZ + to.getFrontOffsetZ());
            cell = on == null ? null : on.up();
        }
    }

    /** The place next to you, on the bot's side. */
    private BlockPos beside(BlockPos under) {
        if (under == null) return null;
        BlockPos next = under.offset(from);
        return firm(next) && fine(next.up()) ? next.up() : null;
    }

    private void stop(int pause) { job = null; rest = pause; }

    private boolean possible(Trick t, Vec3 at, double dist, boolean sees, BlockPos under) {
        SparBot b = bot;
        boolean near = under != null && dist > 2.7 && b.hurtTime == 0 && b.opening(dist) && fine(under.up()) && clear(under); // at any other time it only costs hits
        Block there = under == null ? Blocks.air : world().getBlockState(under.up()).getBlock();
        switch (t) {
            case HARM: return slot(Use.HARM) >= 0 && sees && dist > 3 && dist < 5.5 && !sick();
            case THROW: return slot(Use.THROW) >= 0 && sees && dist > 5 && dist < 14;
            case PEARL: return slot(Use.PEARL) >= 0 && sees && b.getHealth() > 7 && (dist > 11 || b.stuck() || dist > 4 && b.gap(at) && slot(Use.BLOCK) < 0);
            case LAVA: return slot(Use.LAVA) >= 0 && near && there.getMaterial() != Material.lava && !b.target.isPotionActive(Potion.fireResistance);
            case FIRE: return slot(Use.LIGHTER) >= 0 && near && there.getMaterial() == Material.air && !b.target.isBurning() && !b.target.isPotionActive(Potion.fireResistance);
            case WEB: return slot(Use.WEB) >= 0 && near && there != Blocks.web;
            case TNT: return slot(Use.TNT) >= 0 && (slot(Use.LIGHTER) >= 0 || slot(Use.POWER) >= 0) && near && dist > 2.8 && b.getHealth() > 8;
            case BED: return slot(Use.BED) >= 0 && explodes() && near && dist > 2.8 && b.getHealth() > 10;
            case CACTUS: return slot(Use.CACTUS) >= 0 && near && dist > 2.4 && (sand() >= 0 || world().getBlockState(under).getBlock() == Blocks.sand);
            case MOB: return slot(Use.MOB) >= 0 && near && mobs < 4 && world().getDifficulty() != EnumDifficulty.PEACEFUL;
            case COVER: return wall() >= 0 && sees && dist > 5 && b.onGround && b.drawing();
            default: return true;
        }
    }

    private boolean explodes() { return !world().provider.canRespawnHere() || world().getBiomeGenForCoords(new BlockPos(bot)) == net.minecraft.world.biome.BiomeGenBase.hell; }

    private int sand() {
        for (int i = 0; i < 9; i++) if (at(i) != null && Block.getBlockFromItem(at(i).getItem()) == Blocks.sand) return i;
        return -1;
    }

    /** Would another of its bad potions add nothing? */
    private boolean sick() {
        for (PotionEffect e : Gear.effects(at(slot(Use.HARM)))) if (e.getPotionID() == Potion.harm.id || !bot.target.isPotionActive(e.getPotionID())) return false;
        return true;
    }

    /** Picks a trick now and then, going by what has worked, and carries it out. True while its hands are full with it. */
    boolean play(Vec3 at, double dx, double dz, double dist, boolean sees) {
        if (job == null) {
            if (rest > 0) { rest--; return false; }
            if (!bot.idle()) return false;
            rest = 4;
            BlockPos under = floor(at.xCoord, at.yCoord, at.zCoord);
            boolean[] can = new boolean[Trick.values().length];
            boolean any = false;
            for (Trick t : Trick.values()) any |= (can[t.ordinal()] = possible(t, at, dist, sees, under)) && t != Trick.NOTHING;
            if (!any) return false;
            Trick t = bot.brain.trick(can, bot.skill().items, bot.skill().guess, bot.getRNG());
            if (t == Trick.NOTHING) { rest = 20; return false; }
            start(t, at);
        }
        if (++jobTicks > 45) { stop(20); return false; }
        boolean close = job != Trick.HARM && job != Trick.THROW && job != Trick.PEARL && job != Trick.COVER;
        if (close && step == 0 && (dist < 2.3 || jobTicks > 14)) { stop(10); return false; } // you are on it already: better to hit back
        if (close || job == Trick.HARM) backOff(dist);
        if (cell == null && job != Trick.HARM && job != Trick.THROW && job != Trick.PEARL) { stop(10); return false; }
        return work(at, dx, dz, dist);
    }

    /** Keeps its distance while its hands are full, and never stands still. */
    private void backOff(double dist) {
        double yaw = Math.toRadians(bot.rotationYaw), x = Math.sin(yaw), z = -Math.cos(yaw);
        if (dist < 3.6 && bot.ground(bot.posX + x * 1.2, bot.posZ + z * 1.2) && !danger(bot.posX + x, bot.posZ + z)) bot.moveForward = -1;
        else if (dist > 4.2 && !danger(bot.posX - x, bot.posZ - z) && bot.ground(bot.posX - x * 1.2, bot.posZ - z * 1.2)) bot.moveForward = 1;
    }

    private boolean work(Vec3 at, double dx, double dz, double dist) {
        Vec3 v = bot.speedSeen();
        double lead = dist / 1.4 * bot.skill().guess;
        BlockPos on = cell == null ? null : cell.down();
        int s;
        switch (job) {
            case HARM:
                s = slot(Use.HARM);
                if (s < 0 || dist > 7) { stop(5); return false; }
                if (toss(s, new Vec3(at.xCoord, at.yCoord + 0.3, at.zCoord), 0.5, 0.05, 20)) { Coach.note(bot, "threw a bad potion at the other one"); stop(30); }
                return true;
            case THROW:
                s = slot(Use.THROW);
                if (s < 0 || dist < 4.2) { stop(5); return false; }
                if (jobTicks % 5 != 0 || !toss(s, new Vec3(at.xCoord + v.xCoord * lead, at.yCoord + 1, at.zCoord + v.zCoord * lead), 1.5, 0.03, 0)) { if (jobTicks % 5 != 0) bot.hold(s); }
                else if (++shots == 3) { Coach.note(bot, "threw things to knock the other one back before going in"); stop(15); }
                bot.move(dist, dx, dz);
                return true;
            case PEARL:
                s = slot(Use.PEARL);
                if (s < 0) { stop(5); return false; }
                double short_ = Math.max(0, 1 - 1.5 / Math.max(1.6, dist));
                if (toss(s, new Vec3(bot.posX + dx * short_, at.yCoord + 0.2, bot.posZ + dz * short_), 1.5, 0.03, 0)) { Coach.note(bot, "threw a pearl to get there"); stop(50); }
                return true;
            case LAVA: case WEB: case FIRE: case MOB:
                s = slot(job == Trick.LAVA ? Use.LAVA : job == Trick.WEB ? Use.WEB : job == Trick.FIRE ? Use.LIGHTER : Use.MOB);
                if (jobTicks % 8 == 0) { BlockPos under = floor(at.xCoord, at.yCoord, at.zCoord); if (under != null) cell = under.up(); } // you moved on
                if (s < 0 || !clear(cell.down())) { stop(8); return false; }
                if (click(s, cell.down(), EnumFacing.UP)) {
                    if (job == Trick.MOB) mobs++;
                    Coach.note(bot, job == Trick.LAVA ? "poured lava under the other one" : job == Trick.WEB ? "trapped the other one in a cobweb" : job == Trick.FIRE ? "lit the ground under the other one" : "spawned a mob on the other one");
                    stop(25);
                }
                return true;
            case TNT: return blow(on);
            case BED:
                s = slot(Use.BED);
                if (step == 0) { if (s < 0) { stop(8); return false; } if (click(s, on, EnumFacing.UP)) { step = 1; if (world().getBlockState(cell).getBlock() != Blocks.bed) stop(20); } }
                else if (touch(cell)) { Coach.note(bot, "blew up a bed"); stop(40); }
                return true;
            case CACTUS:
                boolean sandy = world().getBlockState(on).getBlock() == Blocks.sand;
                s = sandy ? slot(Use.CACTUS) : sand();
                if (s < 0) { stop(10); return false; }
                if (click(s, on, EnumFacing.UP)) { if (sandy) { Coach.note(bot, "put a cactus next to the other one"); stop(30); } else cell = cell.up(); }
                return true;
            case COVER:
                s = wall();
                if (s < 0 || !firm(on)) { stop(10); return false; }
                if (click(s, on, EnumFacing.UP)) {
                    if (step++ == 0 && use(s) != Use.FOOD && firm(cell)) { on = cell; cell = cell.up(); }
                    else step = 2;
                    if (step >= 2) { Coach.note(bot, "put blocks in between to take cover"); stop(15); }
                }
                return true;
            default: stop(20); return false;
        }
    }

    /** TNT next to you, lit by hand or by redstone next to it, then away from it. */
    private boolean blow(BlockPos on) {
        int s;
        if (step == 0) {
            s = slot(Use.TNT);
            if (s < 0) { stop(10); return false; }
            if (click(s, on, EnumFacing.UP)) step = 1;
            return true;
        }
        if (world().getBlockState(cell).getBlock() != Blocks.tnt) { Coach.note(bot, "lit TNT next to the other one and backed off"); stop(60); return false; }
        s = slot(Use.LIGHTER);
        if (s >= 0) {
            bot.setSneaking(false);
            boolean ready = bot.hold(s);
            bot.aim(cell.getX() + 0.5, cell.getY() + 0.7, cell.getZ() + 0.5, false);
            MovingObjectPosition hit = bot.looking();
            if (ready && hit != null && hit.getBlockPos().equals(cell) && bot.placeCooldown == 0) bot.place(s, cell, hit.sideHit, hit);
            return true;
        }
        BlockPos power = cell.offset(from);
        if (step == 2) { if (touch(power)) step = 3; return true; }
        s = slot(Use.POWER);
        if (s < 0 || !firm(power.down()) || step == 3) { stop(10); return false; }
        if (click(s, power.down(), EnumFacing.UP)) step = 2; // a lever or button still has to be pressed
        return true;
    }

    // ---- climbing ----

    private BlockPos shaft;
    private EnumFacing up;

    /** Puts ladders or vines up the wall next to it and climbs them. */
    boolean climb(BlockPos feet) {
        int slot = slot(Use.LADDER);
        if (shaft == null || shaft.getX() != feet.getX() || shaft.getZ() != feet.getZ()) up = null;
        shaft = feet;
        if (up == null) { // the wall furthest from its body, or it stands in the way of its own ladder
            double most = -9;
            for (EnumFacing f : EnumFacing.Plane.HORIZONTAL) {
                double room = f.getFrontOffsetX() * (feet.getX() + 0.5 - bot.posX) + f.getFrontOffsetZ() * (feet.getZ() + 0.5 - bot.posZ);
                if (firm(feet.offset(f)) && firm(feet.up().offset(f)) && room > most) { most = room; up = f; }
            }
        }
        EnumFacing way = up;
        if (way == null || slot < 0 && !rung(feet)) return false;
        for (int i = 2; i >= 0; i--) { // from the top, as its body is in the way of the lower ones at first
            BlockPos p = feet.up(i);
            if (rung(p)) world().getBlockState(p).getBlock().getSelectedBoundingBox(world(), p); // looks at it, which is when the game learns how thin a ladder is
            if (rung(p) || !firm(p.offset(way))) continue;
            if (slot < 0 || !fine(p)) break;
            click(slot, p.offset(way), way.getOpposite());
            return true;
        }
        bot.setSneaking(false);
        BlockPos to = feet.offset(way);
        bot.walk(to.getX() + 0.5, to.getZ() + 0.5, false);
        Coach.note(bot, "climbed out on ladders");
        return true;
    }

    private boolean rung(BlockPos p) { Block b = world().getBlockState(p).getBlock(); return b == Blocks.ladder || b == Blocks.vine; }

    /** Would it get hurt or stuck by stepping there? */
    boolean danger(double x, double z) {
        for (int i = -1; i < 2; i++) {
            BlockPos p = new BlockPos(x, bot.posY + 0.1 + i, z);
            Block b = world().getBlockState(p).getBlock();
            if (i == -1 && firm(p)) continue;
            if (b == Blocks.web || b == Blocks.cactus) return true;
            if ((b.getMaterial() == Material.lava || b.getMaterial() == Material.fire) && !bot.isPotionActive(Potion.fireResistance)) return true;
        }
        return false;
    }
}
