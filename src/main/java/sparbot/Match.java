package sparbot;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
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
    final boolean watch;
    final Kit kit;
    final World world;
    int oneWins, twoWins;
    private final WorldSettings.GameType mode;
    private final ItemStack[] gear = new ItemStack[40]; // what you started with, for the mirror kit
    private final Vec3 oneSpot, twoSpot;
    private final float yaw;
    private final Map<BlockPos, Block> placed = new LinkedHashMap<BlockPos, Block>();
    private int countdown, oneHits, twoHits;
    private boolean fighting;

    Match(EntityPlayerMP host, Kit kit, boolean watch) {
        this.host = host;
        this.kit = kit;
        this.watch = watch;
        this.world = host.worldObj;
        this.mode = host.theItemInWorldManager.getGameType();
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
            host.setGameType(WorldSettings.GameType.SPECTATOR);
        } else {
            yaw = host.rotationYaw;
            oneSpot = at;
            twoSpot = findSpot(at, sx, sz, apart, at);
            one = host;
            two = new SparBot(host, Settings.BOT, "SparBot");
            host.setGameType(WorldSettings.GameType.SURVIVAL);
        }
        reset();
        for (EntityPlayerMP p : new EntityPlayerMP[]{one, two}) if (p instanceof SparBot) {
            host.playerNetServerHandler.sendPacket(new S38PacketPlayerListItem(S38PacketPlayerListItem.Action.ADD_PLAYER, p));
            world.spawnEntityInWorld(p);
        }
        say(EnumChatFormatting.GREEN + (watch ? "Red against Blue" : "Sparring") + ", " + kit.name().toLowerCase() + ": " + kit.info + ". /spar stop to end.");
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
    }

    private void reset() {
        fighting = false;
        countdown = 60;
        oneHits = twoHits = 0;
        clearPlaced();
        for (EntityPlayerMP p : new EntityPlayerMP[]{one, two}) {
            kit.give(p);
            if (kit == Kit.MIRROR) {
                for (int i = 0; i < 40; i++) p.inventory.setInventorySlotContents(i, ItemStack.copyItemStack(gear[i]));
                p.inventoryContainer.detectAndSendChanges();
            }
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
    }

    void tick() {
        if (host.worldObj != world || host.isDead || one.isDead || two.isDead) { SparMod.stop(); return; }
        Lag.set(host, watch ? 0 : Settings.playerPing);
        if (countdown > 0) {
            if (countdown % 20 == 0) say(EnumChatFormatting.YELLOW + "" + countdown / 20);
            if (--countdown == 0) {
                fighting = true;
                two.setActive(true);
                if (watch) {
                    ((SparBot) one).setActive(true);
                    ((SparBot) one).stats.reset();
                    two.stats.reset();
                }
                say(EnumChatFormatting.GREEN + "Fight!");
            }
            return;
        }
        double floor = Math.min(oneSpot.yCoord, twoSpot.yCoord);
        if (kit == Kit.SUMO) {
            if (out(one)) finish(false);
            else if (out(two)) finish(true);
        } else if (two.posY < floor - 40) finish(true);
        else if (watch && one.posY < floor - 40) finish(false);
    }

    private boolean out(EntityPlayer p) {
        double cx = (oneSpot.xCoord + twoSpot.xCoord) / 2, cz = (oneSpot.zCoord + twoSpot.zCoord) / 2;
        return Math.hypot(p.posX - cx, p.posZ - cz) > RING || p.posY < Math.min(oneSpot.yCoord, twoSpot.yCoord) - 2;
    }

    boolean fighting() { return fighting; }
    boolean has(Object e) { return e == one || e == two; }

    void hit(EntityPlayer victim) {
        boolean byOne = victim == two;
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
        if (oneWon) oneWins++; else twoWins++;
        String score = EnumChatFormatting.GRAY + "  hits " + oneHits + "-" + twoHits + "  rounds " + oneWins + "-" + twoWins;
        if (watch) {
            SparBot winner = oneWon ? (SparBot) one : two, loser = oneWon ? two : (SparBot) one;
            say(Coach.color(winner.getName()) + winner.getName() + " won" + score);
            for (String s : Coach.review(winner, loser)) say(s);
        } else {
            say((oneWon ? EnumChatFormatting.GREEN + "You won" : EnumChatFormatting.RED + "The bot won") + score
                + (oneWon ? "" : "  bot health " + String.format("%.1f", two.getHealth() / 2)));
        }
        reset();
    }

    void placed(BlockPos pos, Block block) { placed.put(pos, block); }

    void end() {
        clearPlaced();
        Lag.set(host, 0);
        for (EntityPlayerMP p : new EntityPlayerMP[]{one, two}) if (p instanceof SparBot) {
            ((SparBot) p).setActive(false);
            ((SparBot) p).resetState();
            world.removeEntity(p);
            host.playerNetServerHandler.sendPacket(new S38PacketPlayerListItem(S38PacketPlayerListItem.Action.REMOVE_PLAYER, p));
        }
        host.setGameType(mode);
        host.clearActivePotions();
        host.setHealth(host.getMaxHealth());
        say(EnumChatFormatting.GREEN + "Match over. Rounds " + oneWins + "-" + twoWins + ".");
    }

    void say(String text) { host.addChatMessage(new ChatComponentText(text)); }
}
