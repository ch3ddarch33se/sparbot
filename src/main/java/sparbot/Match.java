package sparbot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityFishHook;
import net.minecraft.entity.projectile.EntityThrowable;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.server.S38PacketPlayerListItem;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.*;
import net.minecraft.world.World;
import net.minecraft.world.WorldSettings;

/**
 * One session: rounds, score and resets. Either you against a bot, or two bots while you watch.
 * It assumes a throwaway world, so your items are simply replaced.
 */
class Match {
    static final int BOXING_HITS = 100;
    static final double RING = 8;

    final EntityPlayerMP host;
    final EntityPlayerMP one; // you, or the red bot
    final SparBot two;
    final SparBot mate, other; // your teammate and the second enemy, only in a 2v2
    final boolean watch;
    private final List<EntityPlayerMP> fighters = new ArrayList<EntityPlayerMP>(), out = new ArrayList<EntityPlayerMP>(), leaving = new ArrayList<EntityPlayerMP>(), back = new ArrayList<EntityPlayerMP>();
    final Kit kit;
    final World world;
    final Arena.Home home; // where to go back to after the arena, or null when fighting in your own terrain
    final Cloak cloak; // null when others may see the fight. The arena needs none, you are alone there
    int oneWins, twoWins;
    private final WorldSettings.GameType before;
    private final ItemStack[] gear = new ItemStack[40]; // what you started with, for the mirror kit
    private final Vec3 oneSpot, twoSpot, mateSpot, otherSpot;
    private final float yaw;
    private final Map<BlockPos, Block> placed = new LinkedHashMap<BlockPos, Block>();
    private final Map<BlockPos, IBlockState> dug = new LinkedHashMap<BlockPos, IBlockState>();
    private int countdown, oneHits, twoHits;
    private boolean fighting;
    private int won; // 2v2: 1 when your side has won, -1 when the other has. Handled at the end of the tick

    Match(EntityPlayerMP host, Kit kit, Settings.Mode mode, Arena.Home home) {
        this.host = host;
        this.kit = kit;
        this.watch = mode == Settings.Mode.WATCH;
        this.home = home;
        this.world = host.worldObj;
        this.before = host.theItemInWorldManager.getGameType();
        for (int i = 0; i < 40; i++) gear[i] = ItemStack.copyItemStack(host.inventory.getStackInSlot(i));
        Coach.clear();

        Vec3 at = new Vec3(host.posX, host.posY, host.posZ);
        double sx = -Math.sin(Math.toRadians(host.rotationYaw)), sz = Math.cos(Math.toRadians(host.rotationYaw));
        int apart = kit == Kit.SUMO ? 6 : 8;
        if (watch) { // left and right of the spot in front of you
            yaw = host.rotationYaw - 90;
            Vec3 middle = at.addVector(sx * 9, 0, sz * 9);
            oneSpot = findSpot(middle, -sz, sx, apart / 2, at);
            twoSpot = findSpot(middle, sz, -sx, apart / 2, at);
            SparBot red = new SparBot(host, Settings.RED, "Red");
            two = new SparBot(host, Settings.BLUE, "Blue");
            red.target = two;
            two.target = red;
            one = red;
            mate = other = null;
            host.setGameType(WorldSettings.GameType.SPECTATOR);
        } else {
            yaw = host.rotationYaw;
            oneSpot = at;
            twoSpot = findSpot(at, sx, sz, apart, at);
            one = host;
            two = new SparBot(host, Settings.BOT, "SparBot");
            boolean duo = mode == Settings.Mode.DUO;
            mate = duo ? new SparBot(host, Settings.MATE, "Teammate") : null;
            other = duo ? new SparBot(host, Settings.FOE2, "SparBot2") : null;
            host.setGameType(WorldSettings.GameType.SURVIVAL);
        }
        for (EntityPlayerMP p : new EntityPlayerMP[]{one, two, mate, other}) if (p != null) {
            fighters.add(p);
            if (p instanceof SparBot) ((SparBot) p).match = this;
        }
        mateSpot = findSpot(oneSpot, sz, -sx, 3, oneSpot);
        otherSpot = findSpot(twoSpot, sz, -sx, 3, twoSpot);
        cloak = Settings.hide && home == null ? new Cloak(this) : null;
        reset();
        for (EntityPlayerMP p : fighters) if (p instanceof SparBot) {
            host.playerNetServerHandler.sendPacket(new S38PacketPlayerListItem(S38PacketPlayerListItem.Action.ADD_PLAYER, p));
            world.spawnEntityInWorld(p);
        }
        say(EnumChatFormatting.GREEN + (watch ? "Red against Blue" : mate != null ? "You and Teammate against SparBot and SparBot2" : "Sparring") + ", " + kit.name().toLowerCase() + ": " + kit.info + ". /spar stop to end.");
    }

    /** Looks for open floor in one direction, as far out as it can up to the distance given. */
    private Vec3 findSpot(Vec3 from, double sx, double sz, int far, Vec3 otherwise) {
        for (int d = far; d >= 1; d--)
            for (int up : new int[]{0, 1, -1, 2, -2, 3, -3, -4, -5, -6}) {
                BlockPos p = new BlockPos(from.xCoord + sx * d, from.yCoord + 0.01 + up, from.zCoord + sz * d);
                if (solid(p.down()) && !solid(p) && !solid(p.up())) return new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            }
        return otherwise;
    }

    private boolean solid(BlockPos p) { return world.getBlockState(p).getBlock().getMaterial().blocksMovement(); }

    private static void place(EntityPlayerMP p, Vec3 v, float yaw) {
        p.setLocationAndAngles(v.xCoord, v.yCoord, v.zCoord, yaw, 0);
        p.rotationYawHead = yaw;
        if (!(p instanceof SparBot)) p.playerNetServerHandler.setPlayerLocation(v.xCoord, v.yCoord, v.zCoord, yaw, 0);
    }

    private void clearPlaced() {
        for (Map.Entry<BlockPos, Block> e : placed.entrySet())
            if (world.getBlockState(e.getKey()).getBlock() == e.getValue()) world.setBlockToAir(e.getKey());
        placed.clear();
        for (Map.Entry<BlockPos, IBlockState> e : dug.entrySet())
            if (world.getBlockState(e.getKey()).getBlock().isReplaceable(world, e.getKey())) world.setBlockState(e.getKey(), e.getValue(), 2);
        dug.clear();
    }

    private void reset() {
        fighting = false;
        countdown = 60;
        clearOut();
        for (EntityPlayerMP p : out) {
            if (p == host) host.setGameType(WorldSettings.GameType.SURVIVAL);
            else if (p.isDead) { p.isDead = false; back.add(p); }
        }
        out.clear();
        oneHits = twoHits = 0;
        clearPlaced();
        if (home != null) Arena.clean(world);
        for (Object o : world.loadedEntityList) { // no arrow or pearl from the last round may still land
            Object from = o instanceof EntityThrowable ? ((EntityThrowable) o).getThrower() : o instanceof EntityArrow ? ((EntityArrow) o).shootingEntity
                : o instanceof EntityFishHook ? ((EntityFishHook) o).angler : null;
            if (from != null && has(from)) ((Entity) o).setDead();
        }
        for (EntityPlayerMP p : fighters) {
            kit.give(p);
            if (kit == Kit.MIRROR) {
                for (int i = 0; i < 40; i++) p.inventory.setInventorySlotContents(i, ItemStack.copyItemStack(gear[i]));
                p.inventoryContainer.detectAndSendChanges();
            }
            p.clearItemInUse();
            p.clearActivePotions();
            if (kit == Kit.COMBO) p.addPotionEffect(new PotionEffect(Potion.moveSpeed.id, 1000000, 1, false, false));
            p.extinguish();
            p.setAbsorptionAmount(0);
            p.setHealth(p.getMaxHealth());
            p.getFoodStats().setFoodLevel(20);
            p.fallDistance = 0;
            p.hurtResistantTime = 0;
            p.motionX = p.motionY = p.motionZ = 0;
            if (p instanceof SparBot) { ((SparBot) p).setActive(false); ((SparBot) p).resetState(); }
        }
        place(one, oneSpot, watch ? yaw + 180 : yaw);
        place(two, twoSpot, watch ? yaw : yaw + 180);
        if (mate != null) { place(mate, mateSpot, yaw); place(other, otherSpot, yaw + 180); }
        for (EntityPlayerMP p : back) world.spawnEntityInWorld(p);
        back.clear();
    }

    void tick() {
        if (host.worldObj != world || host.isDead) { SparMod.stop(); return; }
        clearOut();
        for (EntityPlayerMP p : fighters) if (p.isDead && !out.contains(p)) { SparMod.stop(); return; }
        if (won != 0) { boolean us = won > 0; won = 0; finish(us); return; }
        Lag.set(host, watch ? 0 : Settings.playerPing);
        if (cloak != null) cloak.tick();
        if (countdown > 0) {
            if (!watch && Math.hypot(host.posX - oneSpot.xCoord, host.posZ - oneSpot.zCoord) > 0.5) place(host, oneSpot, host.rotationYaw);
            if (countdown % 20 == 0) say(EnumChatFormatting.YELLOW + "" + countdown / 20);
            if (--countdown == 0) {
                fighting = true;
                for (EntityPlayerMP p : fighters) if (p instanceof SparBot) ((SparBot) p).setActive(true);
                if (watch) {
                    ((SparBot) one).stats.reset();
                    two.stats.reset();
                }
                say(EnumChatFormatting.GREEN + "Fight!");
            }
            return;
        }
        double floor = Math.min(oneSpot.yCoord, twoSpot.yCoord);
        if (kit == Kit.SUMO) {
            for (EntityPlayerMP p : fighters) if (fighting && !out.contains(p) && outside(p)) down(p);
        } else for (EntityPlayerMP p : fighters) if (fighting && !out.contains(p) && p.posY < floor - 40) down(p);
    }

    /** Someone died, or fell out. In a 2v2 their side plays on while the other one stands. */
    void down(EntityPlayerMP p) {
        if (mate == null) { finish(team(p) == 1); return; }
        if (!fighting || out.contains(p) || won != 0) return;
        out.add(p);
        boolean anyone = false;
        for (EntityPlayerMP f : fighters) anyone |= team(f) == team(p) && !out.contains(f);
        if (!anyone) { won = team(p) == 1 ? 1 : -1; return; }
        say(EnumChatFormatting.GRAY + (p == host ? "You are out. Watch until the round ends." : p.getName() + " is out."));
        if (p == host) host.setGameType(WorldSettings.GameType.SPECTATOR);
        else leaving.add(p);
    }

    /** Takes bots that are out off the field, at a moment when the world is not busy with them. */
    private void clearOut() {
        for (EntityPlayerMP p : leaving) {
            ((SparBot) p).setActive(false);
            world.removePlayerEntityDangerously(p);
        }
        leaving.clear();
    }

    /** 0 is your side, or Red. 1 is the other. */
    int team(Object p) { return p == two || p == other ? 1 : 0; }
    boolean isOut(Object p) { return out.contains(p); }
    boolean enemies(Object a, Object b) { return has(a) && has(b) && team(a) != team(b); }
    List<EntityPlayerMP> fighters() { return fighters; }

    private boolean outside(EntityPlayer p) {
        double cx = (oneSpot.xCoord + twoSpot.xCoord) / 2, cz = (oneSpot.zCoord + twoSpot.zCoord) / 2;
        return Math.hypot(p.posX - cx, p.posZ - cz) > RING || p.posY < Math.min(oneSpot.yCoord, twoSpot.yCoord) - 2;
    }

    boolean fighting() { return fighting; }
    /** From the end of a round until "Fight!", you can only look around and sort your inventory. */
    boolean frozen() { return !fighting && !watch; }
    boolean has(Object e) { return e != null && (e == one || e == two || e == mate || e == other); }

    void hit(EntityPlayer victim) {
        boolean byOne = team(victim) == 1;
        if (byOne) oneHits++; else twoHits++;
        if (watch) {
            SparBot.Stats by = (byOne ? (SparBot) one : two).stats, on = (byOne ? two : (SparBot) one).stats;
            if (by.hits + on.hits == 0) by.first = true;
            by.hits++;
            by.best = Math.max(by.best, ++by.combo);
            on.combo = 0;
        }
        if (kit == Kit.BOXING) {
            if (oneHits >= BOXING_HITS) finish(true);
            else if (twoHits >= BOXING_HITS) finish(false);
        }
    }

    void finish(boolean oneWon) {
        if (!fighting) { reset(); return; }
        for (EntityPlayerMP p : fighters) if (p instanceof SparBot) ((SparBot) p).roundOver(oneWon == (team(p) == 0));
        if (oneWon) oneWins++; else twoWins++;
        String score = EnumChatFormatting.GRAY + "  hits " + oneHits + "-" + twoHits + "  rounds " + oneWins + "-" + twoWins;
        if (watch) {
            SparBot winner = oneWon ? (SparBot) one : two, loser = oneWon ? two : (SparBot) one;
            say(Coach.color(winner.getName()) + winner.getName() + " won" + score);
            for (String s : Coach.review(winner, loser)) say(s);
        } else {
            say((oneWon ? EnumChatFormatting.GREEN + (mate != null ? "Your side won" : "You won") : EnumChatFormatting.RED + (mate != null ? "The other side won" : "The bot won")) + score
                + (oneWon || mate != null ? "" : "  bot health " + String.format("%.1f", two.getHealth() / 2)));
            String lesson = two.brain.lesson();
            if (lesson != null) say(EnumChatFormatting.AQUA + "Learning: " + EnumChatFormatting.GRAY + lesson);
        }
        reset();
    }

    /** A bot dug this block out to escape a hole. It goes back when the round ends. */
    void dug(BlockPos pos, IBlockState was) {
        if (cloak != null) cloak.block(pos, was);
        if (placed.remove(pos) == null && !dug.containsKey(pos)) dug.put(pos, was);
    }

    void placed(BlockPos pos, Block block) { placed.put(pos, block); }

    void end(boolean goHome) {
        clearPlaced();
        Brain.save();
        Lag.set(host, 0);
        for (EntityPlayerMP p : fighters) if (p instanceof SparBot) {
            ((SparBot) p).setActive(false);
            ((SparBot) p).resetState();
            if (!p.isDead) world.removeEntity(p);
            host.playerNetServerHandler.sendPacket(new S38PacketPlayerListItem(S38PacketPlayerListItem.Action.REMOVE_PLAYER, p));
        }
        host.setGameType(before);
        host.clearActivePotions();
        host.setHealth(host.getMaxHealth());
        if (cloak != null) cloak.end();
        if (home != null && goHome && !host.isDead) Arena.leave(host, home);
        say(EnumChatFormatting.GREEN + "Match over. Rounds " + oneWins + "-" + twoWins + ".");
    }

    void say(String text) { host.addChatMessage(new ChatComponentText(text)); }
}
