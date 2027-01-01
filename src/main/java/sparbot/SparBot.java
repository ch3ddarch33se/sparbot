package sparbot;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.PiercingWeapon;
import net.minecraft.world.item.component.UseEffects;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import sparbot.Brain.Move;

/**
 * The bot. It is a normal player to the game and gets no special treatment: it sees you late, turns at a human speed, needs
 * the item in its hand and its crosshair on the target, and does one thing at a time.
 */
final class SparBot extends ServerPlayer {
    /** You, as it saw you at one moment. */
    private record Look(Vec3 pos, Vec3 vel, boolean ground, boolean blocking, boolean aiming, boolean charging, boolean axe, boolean swung, float health) { }

    final Settings.Fighter set;
    final Brain brain;
    final Stats stats = new Stats();
    final ServerPlayer viewer;
    Match match;
    ServerPlayer target;
    Vec3 pushed; // knockback waiting to be taken
    boolean active;

    private final Random rand = new Random();
    private final Look[] looks = new Look[64];
    private final List<Boolean> can = new ArrayList<>();
    private Skill skill = new Skill(Skill.AVERAGE);
    private int lookCount;
    private float keyForward, keyLeft;
    private boolean keyJump, keySneak;
    private double wanderYaw, wanderPitch;
    private int swapWait, placeWait, bagWait, moveTicks, strafeTicks, resprint, stuckTicks, shieldTicks;
    private int strafe = 1;
    private Runnable bagDone;
    private Move move = Move.MELEE;
    private Vec3 lastPos = Vec3.ZERO;
    private BlockPos ownBase, anchor, digging;
    private static final double CRIT = 0.4; // share of hits it jumps for
    private int digTicks, critWait, hesitate, pathTicks;
    private List<BlockPos> path = List.of();
    private boolean critNext;
    private int counter;

    static final class Stats {
        int hits, taken, pops, crystals, anchors, carts, clutches, smashes, blocks;
        double given, best;
        final double[] by = new double[Move.values().length];
    }

    SparBot(ServerPlayer viewer, Settings.Fighter set, String name) {
        super(viewer.level().getServer(), viewer.level(), new com.mojang.authlib.GameProfile(UUIDUtil.createOfflinePlayerUUID("SparBot:" + name), name), ClientInformation.createDefault());
        this.viewer = viewer;
        this.set = set;
        this.brain = new Brain(name, !name.equals("Red") && !name.equals("Blue"));
        new BotLink(viewer.level().getServer(), this);
        Ver.mute(this); // it earns none, and nobody gets told
    }

    // ---- being a player without a player ----

    @Override public boolean isClientAuthoritative() { return false; }
    /** Only you see it. */
    @Override public boolean broadcastToPlayer(ServerPlayer player) { return player == viewer && super.broadcastToPlayer(player); }

    @Override public void tick() {
        if (pushed != null) { setDeltaMovement(pushed); pushed = null; }
        Vec3 old = position();
        keyForward = keyLeft = 0;
        keyJump = keySneak = false;
        skill = new Skill(set.skill);
        if (active && isAlive() && target != null) think();
        else if (isUsingItem()) stopUsingItem();
        setShiftKeyDown(keySneak);
        if (tickCount % 10 == 0) level().getChunkSource().move(this);
        super.tick();
        doTick();
        connection.resetPosition();
        Vec3 moved = position().subtract(old);
        setKnownMovement(moved);
        checkMovementStatistics(moved.x, moved.y, moved.z); // sprinting and jumping make it hungry
    }

    /** Keys to movement, the way your own game does it. */
    @Override protected void applyInput() {
        double len = Math.hypot(keyForward, keyLeft);
        float f = len < 0.01 ? 0 : (float) (0.98 / len);
        if (isUsingItem()) f *= useItem.getOrDefault(DataComponents.USE_EFFECTS, UseEffects.DEFAULT).speedMultiplier();
        if (isCrouching()) f *= (float) getAttributeValue(Attributes.SNEAKING_SPEED);
        xxa = keyLeft * f;
        zza = keyForward * f;
        setJumping(keyJump);
    }

    void resetState() {
        lookCount = swapWait = placeWait = bagWait = moveTicks = stuckTicks = shieldTicks = resprint = digTicks = 0;
        bagDone = null;
        launched = jumpNext = lunging = false;
        scoopTicks = leaveTicks = 0;
        if (fishing != null) fishing.discard();
        path = List.of();
        ownBase = anchor = digging = null;
        pushed = null;
        move = Move.MELEE;
        setSprinting(false);
        if (isFallFlying()) stopFallFlying();
        gameMode.handleBlockBreakAction(blockPosition(), net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, Direction.UP, level().getMaxY(), 0);
    }

    // ---- seeing ----

    /** Ticks between something happening and the bot acting on it: its reaction, its ping and half a frame. */
    private int delay() { return Math.clamp(Math.round((skill.reaction + set.ping + 500f / set.fps) / 50f), 1, 40); }

    private void look() {
        boolean using = target.isUsingItem();
        ItemStack held = target.getUseItem();
        looks[lookCount++ & 63] = new Look(target.position(), target.getKnownMovement(), target.onGround(), using && held.has(DataComponents.BLOCKS_ATTACKS),
            using && (held.is(Items.BOW) || held.is(Items.TRIDENT)) || CrossbowItem.isCharged(target.getMainHandItem()), using && held.has(DataComponents.KINETIC_WEAPON),
            target.getMainHandItem().is(ItemTags.AXES), target.getAttackStrengthScale(0) < 0.5, target.getHealth() + target.getAbsorptionAmount());
    }

    private Look seen() { return looks[Math.max(0, lookCount - 1 - delay()) & 63]; }

    /** Where it thinks you are now. */
    private Vec3 guess(int ahead) {
        Look l = seen();
        double t = delay() * skill.guess + ahead;
        Vec3 v = l.vel;
        double y = l.pos.y + (l.ground ? 0 : Math.clamp(v.y * t - 0.04 * t * t, -4.0, 2.0));
        Vec3 g = new Vec3(l.pos.x + v.x * t, y, l.pos.z + v.z * t);
        BlockPos under = BlockPos.containing(g);
        return !l.ground && solid(under) ? new Vec3(g.x, l.pos.y, g.z) : g;
    }

    private AABB box(Vec3 at) { return target.getDimensions(target.getPose()).makeBoundingBox(at); }
    private double flat(Vec3 v) { return Math.hypot(v.x - getX(), v.z - getZ()); }
    private double dist(Vec3 v) { return box(v).distanceToSqr(getEyePosition()) <= 0 ? 0 : Math.sqrt(box(v).distanceToSqr(getEyePosition())); }

    // ---- aiming ----

    /** Turns towards a point like a hand on a mouse: a share of the way each tick, up to a limit, never perfectly. */
    private double aim(Vec3 at) {
        Vec3 d = at.subtract(getEyePosition());
        return aim((float) Math.toDegrees(Math.atan2(-d.x, d.z)), (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z))));
    }

    private double aim(float yaw, float pitch) {
        wanderYaw = wanderYaw * 0.9 + rand.nextGaussian() * skill.aimError * 0.35;
        wanderPitch = wanderPitch * 0.9 + rand.nextGaussian() * skill.aimError * 0.2;
        double y = Mth.wrapDegrees(yaw - getYRot()), p = pitch - getXRot(), left = Math.hypot(y, p);
        double wy = Mth.wrapDegrees(yaw + wanderYaw - getYRot()), wp = pitch + wanderPitch - getXRot(), go = Math.hypot(wy, wp);
        double step = go < 0.001 ? 0 : Math.min(1, Math.min(Math.max(go * skill.turn, Math.min(go, 2)), skill.flick) / go);
        setYRot((float) (getYRot() + wy * step));
        setXRot((float) Math.clamp(getXRot() + wp * step, -90.0, 90.0));
        setYHeadRot(getYRot());
        return left;
    }

    /** The block its crosshair is on, within normal reach. */
    private BlockHitResult looking() {
        Vec3 eye = getEyePosition();
        BlockHitResult r = level().clip(new ClipContext(eye, eye.add(getLookAngle().scale(blockInteractionRange())), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, this));
        return r.getType() == HitResult.Type.MISS ? null : r;
    }

    /** What an attack would hit right now, with this item in hand. */
    private Entity pointed() {
        HitResult r = Ver.range(this).getClosesetHit(this, 1, e -> e != this && e.isPickable() && !(e instanceof Projectile) && !e.isSpectator());
        return r instanceof EntityHitResult e ? e.getEntity() : null;
    }

    // ---- items ----

    private ItemStack at(int slot) { return getInventory().getItem(slot); }

    private int hotbar(Predicate<ItemStack> p) {
        for (int i = 0; i < 9; i++) if (!at(i).isEmpty() && p.test(at(i))) return i;
        return -1;
    }

    private int anywhere(Predicate<ItemStack> p) {
        for (int i = 0; i < 36; i++) if (!at(i).isEmpty() && p.test(at(i))) return i;
        return -1;
    }

    private boolean has(Predicate<ItemStack> p) { return anywhere(p) >= 0; }

    /** Takes this slot in hand. True once it has been there long enough to use. */
    private boolean hold(int slot) {
        if (getInventory().getSelectedSlot() != slot) {
            if (isUsingItem()) stopUsingItem();
            getInventory().setSelectedSlot(slot);
            swapWait = skill.swap;
        }
        return swapWait <= 0;
    }

    /** Gets something ready in the hotbar, digging through the inventory for it if it must. -1 while it is not there. */
    private int ready(Predicate<ItemStack> p) {
        int slot = hotbar(p);
        if (slot >= 0) return slot;
        int from = anywhere(p);
        if (from >= 0) bag(() -> {
            int to = worst();
            ItemStack old = at(to);
            getInventory().setItem(to, at(from));
            getInventory().setItem(from, old);
        });
        return -1;
    }

    /** The hotbar slot it misses least. */
    private int worst() {
        int best = 8;
        double low = 99;
        for (int i = 0; i < 9; i++) {
            ItemStack s = at(i);
            double v = s.isEmpty() ? 0 : value(s);
            for (int j = 0; j < i; j++) if (ItemStack.isSameItem(at(j), s)) v = Math.min(v, 1);
            if (v < low) { low = v; best = i; }
        }
        return best;
    }

    private double value(ItemStack s) {
        if (melee(s) || s.is(Items.MACE) || spear(s)) return 9;
        if (s.is(Items.END_CRYSTAL) || s.is(Items.OBSIDIAN) || s.is(Items.RESPAWN_ANCHOR) || s.is(Items.GLOWSTONE) || s.is(Items.WIND_CHARGE)) return 7;
        if (totem(s) || apple(s) || s.is(Items.WATER_BUCKET) || s.is(Items.BUCKET) || s.is(Items.FIREWORK_ROCKET) || s.has(DataComponents.GLIDER)) return 6;
        return s.has(DataComponents.POTION_CONTENTS) || s.is(Items.ENDER_PEARL) || s.is(Items.BOW) || s.is(Items.CROSSBOW) || s.is(Items.COBWEB) ? 4 : 2;
    }

    /** Opens its inventory. It can't move, turn or hit until that is done. */
    private void bag(Runnable then) {
        if (bagWait > 0) return;
        if (isUsingItem()) stopUsingItem();
        bagWait = skill.bag;
        bagDone = then;
    }

    private static boolean melee(ItemStack s) { return s.is(ItemTags.SWORDS) || s.is(ItemTags.AXES) || s.is(Items.TRIDENT); }
    private static boolean spear(ItemStack s) { return s.has(DataComponents.KINETIC_WEAPON); }
    private static boolean totem(ItemStack s) { return s.has(DataComponents.DEATH_PROTECTION); }
    private static boolean shield(ItemStack s) { return s.has(DataComponents.BLOCKS_ATTACKS); }
    private static boolean bad(ItemStack s) {
        if (!s.is(Items.SPLASH_POTION) && !s.is(Items.LINGERING_POTION)) return false;
        int n = 0;
        for (MobEffectInstance e : s.getOrDefault(DataComponents.POTION_CONTENTS, net.minecraft.world.item.alchemy.PotionContents.EMPTY).getAllEffects()) n += e.getEffect().value().isBeneficial() ? -1 : 1;
        return n > 0;
    }
    private static boolean apple(ItemStack s) { return s.is(Items.GOLDEN_APPLE) || s.is(Items.ENCHANTED_GOLDEN_APPLE); }
    private static boolean food(ItemStack s) { return s.has(DataComponents.FOOD) && !apple(s) && !s.is(Items.ROTTEN_FLESH) && !s.is(Items.SPIDER_EYE) && !s.is(Items.PUFFERFISH) && !s.is(Items.POISONOUS_POTATO) && !s.is(Items.CHORUS_FRUIT) && !s.is(Items.CHICKEN); }
    private static boolean brick(ItemStack s) {
        return s.getItem() instanceof BlockItem b && b.getBlock().defaultBlockState().isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
            && !s.is(Items.TNT) && !s.is(Items.RESPAWN_ANCHOR) && !(b.getBlock() instanceof net.minecraft.world.level.block.FallingBlock);
    }

    private double power(ItemStack s) {
        double[] sum = {1};
        s.forEachModifier(EquipmentSlot.MAINHAND, (attribute, mod) -> { if (attribute.is(Attributes.ATTACK_DAMAGE)) sum[0] += mod.amount(); });
        return sum[0];
    }

    /** Its best plain weapon: a sword if it has one, otherwise whatever hits hardest. */
    private int weapon() {
        int best = -1;
        double top = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack s = at(i);
            if (s.isEmpty() || spear(s)) continue;
            double v = power(s) + (s.is(ItemTags.SWORDS) ? 20 : s.is(Items.MACE) ? 3 : 0);
            if (v > top) { top = v; best = i; }
        }
        return Math.max(0, best);
    }

    // ---- using things ----

    private void swingFor(InteractionResult r, InteractionHand hand, ItemStack before) {
        if (r instanceof InteractionResult.Success s && Ver.swings(s)) { Ver.swing(this, hand, before, false); resetAttackStrengthTicker(); }
    }

    private InteractionResult use(InteractionHand hand) {
        ItemStack s = getItemInHand(hand), before = s.copy();
        InteractionResult r = gameMode.useItem(this, level(), s, hand);
        swingFor(r, hand, before);
        return r;
    }

    private boolean click(BlockHitResult on) {
        ItemStack before = getMainHandItem().copy();
        InteractionResult r = gameMode.useItemOn(this, level(), getMainHandItem(), InteractionHand.MAIN_HAND, on);
        swingFor(r, InteractionHand.MAIN_HAND, before);
        return r.consumesAction();
    }

    private void hit(Entity e) {
        ItemStack s = getMainHandItem();
        PiercingWeapon stab = s.get(DataComponents.PIERCING_WEAPON);
        if (cannotAttackWithItem(s, 0)) return;
        if (stab != null) { stab.attack(this, EquipmentSlot.MAINHAND); return; }
        attack(e);
        Ver.swing(this, InteractionHand.MAIN_HAND, s, true);
        resetAttackStrengthTicker();
    }

    // ---- moving ----

    private boolean solid(BlockPos p) { return !level().getBlockState(p).getCollisionShape(level(), p).isEmpty(); }
    private boolean open(BlockPos p) { return level().getBlockState(p).canBeReplaced(); }

    /** Is there ground to land on that way, without a long fall or lava? */
    private boolean ground(double x, double z) {
        for (int y = 1; y > -5; y--) {
            BlockPos p = BlockPos.containing(x, getY() + y, z);
            if (level().getFluidState(p).is(FluidTags.LAVA) || level().getBlockState(p).is(BlockTags.FIRE)) return isOnFire() && hasEffect(MobEffects.FIRE_RESISTANCE);
            if (y <= 0 && solid(p)) return true;
        }
        return false;
    }

    /** Presses the keys that take it this way, whichever way it is facing. */
    private void walk(double dx, double dz, boolean sprint) {
        double len = Math.hypot(dx, dz);
        if (len < 0.01) return;
        dx /= len; dz /= len;
        if (onGround() && !isFallFlying() && !ground(getX() + dx * 0.9, getZ() + dz * 0.9)) { // round the edge if it can
            if (ground(getX() - dz * 0.9, getZ() + dx * 0.9)) { double t = dx; dx = -dz; dz = t; }
            else if (ground(getX() + dz * 0.9, getZ() - dx * 0.9)) { double t = dx; dx = dz; dz = -t; }
            else return;
        }
        double yaw = Math.toRadians(getYRot()), fx = -Math.sin(yaw), fz = Math.cos(yaw);
        double f = dx * fx + dz * fz, l = dx * fz - dz * fx; // left is +x in the game's own terms
        keyForward = f > 0.38 ? 1 : f < -0.38 ? -1 : 0;
        keyLeft = l > 0.38 ? 1 : l < -0.38 ? -1 : 0;
        boolean may = sprint && keyForward > 0 && getFoodData().getFoodLevel() > 6 && !(horizontalCollision && !minorHorizontalCollision) && !keySneak && resprint <= 0
            && (!isUsingItem() || useItem.getOrDefault(DataComponents.USE_EFFECTS, UseEffects.DEFAULT).canSprint());
        setSprinting(may);
        if ((horizontalCollision && !minorHorizontalCollision && onGround()) || isInWater() || isInLava()) keyJump = true;
    }

    private void toward(Vec3 v, boolean sprint) {
        if (--pathTicks <= 0) {
            boolean direct = Math.abs(v.y - getY()) < 1.2 && level().clip(new ClipContext(position().add(0, 0.6, 0), v.add(0, 0.6, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS;
            path = direct ? List.of() : route(v);
            pathTicks = 8 + rand.nextInt(5);
        }
        while (!path.isEmpty() && Math.abs(path.get(0).getX() + 0.5 - getX()) < 0.45 && Math.abs(path.get(0).getZ() + 0.5 - getZ()) < 0.45) path = path.subList(1, path.size());
        if (path.isEmpty()) { walk(v.x - getX(), v.z - getZ(), sprint); return; }
        BlockPos next = path.get(0);
        walk(next.getX() + 0.5 - getX(), next.getZ() + 0.5 - getZ(), sprint && path.size() > 3);
        if (next.getY() > getY() + 0.6 && onGround()) keyJump = true;
    }

    private boolean stand(BlockPos p) {
        return !solid(p) && !solid(p.above()) && solid(p.below()) && !level().getFluidState(p).is(FluidTags.LAVA) && !level().getBlockState(p).is(BlockTags.FIRE) && !level().getBlockState(p).is(Blocks.COBWEB);
    }

    /** The way there on foot: round walls, up single blocks, down short drops. Ends as near as it can get. */
    private List<BlockPos> route(Vec3 to) {
        BlockPos start = blockPosition(), goal = BlockPos.containing(to), near = start;
        Map<BlockPos, BlockPos> from = new HashMap<>();
        Map<BlockPos, Integer> cost = new HashMap<>();
        PriorityQueue<Map.Entry<BlockPos, Integer>> open = new PriorityQueue<>(Map.Entry.comparingByValue());
        cost.put(start, 0);
        open.add(Map.entry(start, 0));
        for (int n = 0; n < 500 && !open.isEmpty(); n++) {
            BlockPos at = open.poll().getKey();
            if (at.distManhattan(goal) < near.distManhattan(goal)) near = at;
            if (near.distManhattan(goal) <= 1) break;
            for (Direction d : Direction.Plane.HORIZONTAL) for (int up = 1; up >= -3; up--) {
                BlockPos to2 = at.relative(d).above(up);
                if (up == 1 && solid(at.above(2)) || !stand(to2)) continue;
                if (up < 0 && solid(at.relative(d).above())) break;
                int c = cost.get(at) + 10 + Math.abs(up) * 5;
                if (c < cost.getOrDefault(to2, 99999)) { cost.put(to2, c); from.put(to2, at); open.add(Map.entry(to2, c + 10 * to2.distManhattan(goal))); }
                break;
            }
        }
        List<BlockPos> way = new ArrayList<>();
        for (BlockPos p = near; p != null && !p.equals(start); p = from.get(p)) way.add(0, p);
        return way;
    }

    /** Straight in is easy to hit, so it comes in at an angle and changes sides. */
    private void approach(Vec3 v, double dist) {
        if (dist > 7 && !(seen().aiming && dist > 8) || dist < 3.2 || rand.nextDouble() > skill.strafe || !path.isEmpty()) { toward(v, true); return; }
        if (--strafeTicks <= 0) { strafe = -strafe; strafeTicks = 6 + rand.nextInt(16); }
        double x = v.x - getX(), z = v.z - getZ();
        walk(x - z * strafe * 0.7, z + x * strafe * 0.7, true);
    }
    private void away(Vec3 v) { walk(getX() - v.x, getZ() - v.z, true); }

    private void around(Vec3 v) {
        if (--strafeTicks <= 0) { strafe = -strafe; strafeTicks = 8 + rand.nextInt(24); }
        if (rand.nextDouble() < skill.strafe) walk((getZ() - v.z) * strafe, (v.x - getX()) * strafe, false);
    }

    // ---- thinking ----

    private void think() {
        look();
        if (scoopTicks > 0) scoopTicks--;
        if (swapWait > 0) swapWait--;
        if (placeWait > 0) placeWait--;
        if (resprint > 0) resprint--;
        if (bagWait > 0) {
            if (--bagWait == 0 && bagDone != null) { bagDone.run(); bagDone = null; }
            return;
        }
        if (lookCount <= delay()) return;
        Vec3 foe = guess(0);
        double dist = dist(foe);
        if (clutch(foe) || scoop() || survive(foe, dist)) return;
        if (isFallFlying() || move == Move.SMASH && !onGround()) moveTicks = Math.max(moveTicks, 2); // no changing its mind in the air
        if (--moveTicks <= 0) choose(dist);
        if (unstick(foe, dist)) { return; }
        switch (move) {
            case CRYSTAL -> crystal(foe, dist);
            case ANCHOR -> anchor(foe, dist);
            case SMASH -> smash(foe, dist);
            case SPEAR -> spear(foe, dist);
            case SHOOT -> shoot(foe, dist);
            case TRAP -> trap(foe, dist);
            case BLAST -> blast(foe, dist);
            case ROD -> rod(foe, dist);
            case GUARD -> guard(foe, dist);
            case RETREAT -> { aim(foe.add(0, 1.2, 0)); away(foe); }
            default -> fight(foe, dist);
        }
    }

    private void choose(double dist) {
        boolean[] ok = new boolean[Move.values().length];
        boolean blocks = getInventory().countItem(Items.OBSIDIAN) > 0;
        ok[Move.MELEE.ordinal()] = true;
        ok[Move.GUARD.ordinal()] = shield(getOffhandItem()) && dist < 8;
        ok[Move.CRYSTAL.ordinal()] = has(s -> s.is(Items.END_CRYSTAL)) && (blocks || near(guess(0))) && level().getDifficulty() != Difficulty.PEACEFUL;
        ok[Move.ANCHOR.ordinal()] = (anchors() || beds()) && level().getDifficulty() != Difficulty.PEACEFUL;
        ok[Move.BLAST.ordinal()] = (carts() || tnt()) && dist < 8 && level().getDifficulty() != Difficulty.PEACEFUL;
        ok[Move.ROD.ordinal()] = dist > 4 && dist < 12 && has(s -> s.is(Items.FISHING_ROD));
        ok[Move.SMASH.ordinal()] = has(s -> s.is(Items.MACE)) && (has(s -> s.is(Items.WIND_CHARGE)) || wings()) && dist < 24;
        ok[Move.SPEAR.ordinal()] = has(SparBot::spear);
        ok[Move.SHOOT.ordinal()] = (dist > 6 || onlyShoots()) && (has(s -> s.is(Items.BOW) || s.is(Items.CROSSBOW)) && (has(s -> s.is(ItemTags.ARROWS)) || hotbar(CrossbowItem::isCharged) >= 0) || has(s -> s.is(Items.TRIDENT)));
        boolean ground = has(s -> s.is(Items.COBWEB) || s.is(Items.LAVA_BUCKET)), bad = has(SparBot::bad);
        ok[Move.TRAP.ordinal()] = dist < 4.5 && ground || dist < 9 && bad;
        throwBad = bad && (dist >= 4.5 || !ground || rand.nextBoolean());
        ok[Move.RETREAT.ordinal()] = false;
        int range = dist < 4.5 ? 0 : dist < 10 ? 1 : 2;
        Move next = onlyShoots() && ok[Move.SHOOT.ordinal()] ? Move.SHOOT : rand.nextDouble() < 0.5 + 0.5 * skill.items ? brain.next(match.kit, range, ok, set.skill / 100.0, rand) : match.kit.own() != null && ok[match.kit.own().ordinal()] ? match.kit.own() : Move.MELEE;
        if (next != move) { if (isUsingItem()) stopUsingItem(); if (fishing != null) fishing.discard(); launched = false; anchor = null; }
        move = next;
        moveTicks = move == Move.TRAP ? 25 : move == Move.SHOOT ? 40 : 60;
    }

    // ---- staying alive ----

    private boolean wantTotem() {
        return getHealth() + getAbsorptionAmount() < 11 || match.kit == Kit.CRYSTAL || match.kit == Kit.ANCHOR || match.kit == Kit.ELYTRA || match.kit == Kit.EVERYTHING
            || !has(SparBot::shield) && !shield(getOffhandItem());
    }

    /** Totems, healing, potions and getting out of trouble. True while that is all it can do. */
    private boolean survive(Vec3 foe, double dist) {
        ItemStack off = getOffhandItem();
        if (!totem(off) && wantTotem() && has(SparBot::totem) && !(isUsingItem() && getUsedItemHand() == InteractionHand.MAIN_HAND && useItemRemaining < 6)) {
            int slot = hotbar(SparBot::totem);
            if (slot >= 0) { // the swap-hands key
                if (hold(slot)) { swapHands(); note("put a fresh totem in its other hand"); }
                away(foe);
                return true;
            }
            int from = anywhere(SparBot::totem);
            bag(() -> { ItemStack t = at(from), o = getOffhandItem(); getInventory().setItem(Inventory.SLOT_OFFHAND, t); getInventory().setItem(from, o); });
            note("dug out another totem");
            return true;
        }
        if (off.isEmpty() && has(SparBot::shield) && dist > 5) { // the shield goes in the other hand
            int slot = ready(SparBot::shield);
            if (slot >= 0 && hold(slot)) swapHands();
            if (slot >= 0) return true;
        }
        for (int i = 0; i < 4; i++) if (at(36 + i).isEmpty() && dist > 6) { // spare armor
            EquipmentSlot want = new EquipmentSlot[]{EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD}[i];
            int from = anywhere(s -> s.get(DataComponents.EQUIPPABLE) != null && s.get(DataComponents.EQUIPPABLE).slot() == want), to = 36 + i;
            if (from >= 0 && from < 9) { away(foe); if (hold(from)) use(InteractionHand.MAIN_HAND); return true; } // right click puts it on
            if (from >= 0) { bag(() -> { getInventory().setItem(to, at(from)); getInventory().setItem(from, ItemStack.EMPTY); }); return true; }
        }
        boolean eating = isUsingItem() && getUsedItemHand() == InteractionHand.MAIN_HAND && (useItem.has(DataComponents.FOOD) || useItem.has(DataComponents.POTION_CONTENTS));
        if (eating) { aim(foe.add(0, 1.2, 0)); away(foe); return true; }
        BlockPos feet = blockPosition();
        if (level().getBlockState(feet).is(Blocks.COBWEB) || level().getBlockState(feet.above()).is(Blocks.COBWEB)) {
            BlockPos web = level().getBlockState(feet).is(Blocks.COBWEB) ? feet : feet.above();
            if (dist > 3) { dig(web); return true; }
        }
        if (isInLava() || isOnFire() && has(s -> s.is(Items.WATER_BUCKET))) {
            int water = hotbar(s -> s.is(Items.WATER_BUCKET));
            if (water >= 0 && !isInWater() && onGround()) {
                if (hold(water) && aim(getYRot(), 88) < 12) { this.water = blockPosition(); if (use(InteractionHand.MAIN_HAND).consumesAction()) { scoopTicks = 30; note("put itself out with water"); } }
                return true;
            }
            if (isInLava()) { away(foe); keyJump = true; return true; }
        }
        float most = getMaxHealth(), hp = getHealth();
        boolean low = hp <= most * 0.5;
        if (isFallFlying() || !onGround() && fallDistance > 1.5) return false;
        // splash potions at its own feet
        int pot = potion(low, dist);
        if (pot >= 0 && placeWait <= 0 && (low || rand.nextDouble() < skill.items * 0.3 || getInventory().getSelectedSlot() == pot)) {
            if (at(pot).is(Items.POTION)) { if (hold(pot)) { use(InteractionHand.MAIN_HAND); note("drank a potion"); } }
            else if (hold(pot) && aim(getYRot(), 88) < 14) { use(InteractionHand.MAIN_HAND); placeWait = 6; note(low ? "threw healing at its feet" : "threw a potion at its feet to be stronger"); }
            away(foe);
            return true;
        }
        boolean golden = low && getAbsorptionAmount() < 1 || hp < most * 0.75 && dist > 7 && !hasEffect(MobEffects.REGENERATION);
        boolean hungry = getFoodData().getFoodLevel() <= 6 || getFoodData().getFoodLevel() < 16 && dist > 9;
        if ((golden && has(SparBot::apple) || hungry && has(s -> food(s) || apple(s))) && rand.nextDouble() < 0.1 + skill.items * 0.5) {
            boolean g = golden && has(SparBot::apple) || !has(SparBot::food);
            int slot = ready(g ? SparBot::apple : SparBot::food);
            if (slot >= 0 && hold(slot)) { use(InteractionHand.MAIN_HAND); if (isUsingItem()) note(g ? "backed off to eat a golden apple" : "ate, as it can't sprint or heal when hungry"); }
            if (slot >= 0) away(foe);
            return true;
        }
        return false;
    }

    private void swapHands() {
        ItemStack off = getOffhandItem();
        getInventory().setItem(Inventory.SLOT_OFFHAND, getMainHandItem());
        getInventory().setSelectedItem(off);
        stopUsingItem();
        swapWait = skill.swap;
    }

    private int potion(boolean low, double dist) {
        int best = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack s = at(i);
            boolean drink = s.is(Items.POTION);
            if (!s.is(Items.SPLASH_POTION) && !s.is(Items.LINGERING_POTION) && !(drink && dist > 8)) continue;
            double v = 0;
            for (MobEffectInstance e : s.get(DataComponents.POTION_CONTENTS).getAllEffects()) v += want(e, low);
            if (v <= 0) continue;
            if (i < 9) return i;
            if (best < 0) best = i;
        }
        if (best >= 0 && (low || dist > 8)) { Predicate<ItemStack> same = same(at(best)); ready(same); }
        return -1;
    }

    private static Predicate<ItemStack> same(ItemStack like) { return s -> ItemStack.isSameItemSameComponents(s, like); }

    private double want(MobEffectInstance e, boolean low) {
        Holder<MobEffect> h = e.getEffect();
        if (!h.value().isBeneficial()) return -9;
        if (h.is(MobEffects.INSTANT_HEALTH)) return low ? 5 : 0;
        if (hasEffect(h)) return 0;
        if (h.is(MobEffects.REGENERATION)) return getHealth() < getMaxHealth() * 0.75 ? 2 : 0;
        if (h.is(MobEffects.FIRE_RESISTANCE)) return isOnFire() ? 3 : 0;
        return h.is(MobEffects.STRENGTH) || h.is(MobEffects.SPEED) || h.is(MobEffects.RESISTANCE) ? 2 : 0;
    }

    /** Falls behind walls and into craters happen. It jumps, builds up or digs its way out. */
    private boolean unstick(Vec3 foe, double dist) {
        boolean sees = sees(foe);
        if (sees && (position().distanceToSqr(lastPos) > 1.5 || dist < 3.2) || isFallFlying() || !sees && position().distanceToSqr(lastPos) > 6) { lastPos = position(); stuckTicks = 0; return false; }
        if (++stuckTicks < 20) return false;
        if (stuckTicks > 160) { stuckTicks = 0; return false; }
        int block = hotbar(SparBot::brick);
        if (foe.y > getY() + 0.8 && block >= 0 && !solid(blockPosition().above(2))) { // up on its own blocks
            aim(getYRot(), 88);
            BlockPos under = blockPosition().below();
            if (onGround()) keyJump = true;
            else if (getDeltaMovement().y < 0.1 && open(under) && hold(block) && getXRot() > 70) {
                BlockHitResult on = looking();
                if (on != null && on.getDirection() == Direction.UP) { click(on); note("built itself out of a hole"); }
            }
            return true;
        }
        Direction way = Direction.getApproximateNearest(foe.x - getX(), 0, foe.z - getZ());
        BlockPos front = blockPosition().relative(way);
        int up = foe.y > getY() + 0.8 ? 1 : 0;
        BlockPos[] in = up == 1 ? new BlockPos[]{blockPosition().above(2), front.above(), front.above(2)}
            : foe.y < getY() - 0.8 ? new BlockPos[]{front.above(), front, front.below(), blockPosition().below()} : new BlockPos[]{front.above(), front};
        for (BlockPos p : in)
            if (solid(p) && level().getBlockState(p).getDestroySpeed(level(), p) >= 0) { dig(p); return true; }
        walk(way.getStepX(), way.getStepZ(), false);
        keyJump = up == 1;
        return true;
    }

    private void dig(BlockPos p) {
        BlockState state = level().getBlockState(p);
        int best = getInventory().getSelectedSlot();
        for (int i = 0; i < 9; i++) if (at(i).getDestroySpeed(state) > at(best).getDestroySpeed(state)) best = i;
        if (!hold(best)) return;
        aim(Vec3.atCenterOf(p));
        BlockHitResult on = looking();
        if (on == null || on.getBlockPos().distManhattan(p) > 1) { digging = null; return; }
        BlockPos hit = on.getBlockPos();
        var act = net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK;
        if (!hit.equals(digging)) { digging = hit; digTicks = 0; gameMode.handleBlockBreakAction(hit, act, on.getDirection(), level().getMaxY(), 0); }
        Ver.swing(this, InteractionHand.MAIN_HAND, getMainHandItem(), true);
        if (++digTicks * level().getBlockState(hit).getDestroyProgress(this, level(), hit) >= 1) {
            note(level().getBlockState(hit).is(Blocks.COBWEB) ? "cut itself out of a cobweb" : "dug through a block in the way");
            gameMode.handleBlockBreakAction(hit, net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, on.getDirection(), level().getMaxY(), 0);
            digging = null;
        }
    }

    // ---- sword, axe and shield ----

    private float charge() { return getAttackStrengthScale(0.5f); }

    /** Raises the shield while its own weapon recovers, and against arrows and charges. */
    private boolean block(double dist) {
        ItemStack off = getOffhandItem();
        if (!shield(off) || getCooldowns().isOnCooldown(off)) return false;
        Look l = seen();
        boolean danger = l.aiming && dist > 4 || l.charging || !l.ground && l.vel.y < -0.4 && dist < 6 || dist < 3.6 && charge() < 0.75 && !(l.axe && rand.nextDouble() < 0.7);
        if (danger && shieldTicks <= 0 && rand.nextDouble() < skill.shield * 0.4) shieldTicks = 8 + rand.nextInt(8);
        if (shieldTicks > 0) shieldTicks--;
        if (shieldTicks > 0 && !isUsingItem()) { use(InteractionHand.OFF_HAND); note("raised its shield"); }
        if (shieldTicks <= 0 && isBlockingHand()) stopUsingItem();
        return shieldTicks > 0;
    }

    private boolean isBlockingHand() { return isUsingItem() && getUsedItemHand() == InteractionHand.OFF_HAND; }

    private void fight(Vec3 foe, double dist) {
        pearl(foe, dist);
        int slot = weapon();
        int axe = hotbar(s -> s.is(ItemTags.AXES));
        boolean smashShield = seen().blocking && axe >= 0 && dist < 5;
        if (smashShield) slot = axe;
        boolean ready = hold(slot);
        aim(foe.add(0, dist < 2 ? 1.1 : 1.35, 0));
        boolean blocking = block(dist);
        boolean charged = charge() >= skill.charge;
        int until = (int) Math.ceil((1 - charge()) * getCurrentItemAttackStrengthDelay());
        // out of reach while the weapon recovers, back in as it is ready
        if (until > 5 && dist < 3.3 && (onGround() || !critNext) && rand.nextDouble() < skill.strafe) { double x = getX() - foe.x, z = getZ() - foe.z; walk(x - z * strafe * 0.6, z + x * strafe * 0.6, false); }
        else if (dist > 2.6) approach(foe, dist);
        else around(foe);
        // jump so the hit lands while falling, which is a critical hit
        if (onGround() && dist < 5 && until >= 5 && until <= 8 && critNext && !smashShield) keyJump = true;
        if (charged && hesitate > 0) hesitate--;
        if (!ready || !charged || hesitate > 0 || getInventory().getSelectedSlot() != slot) return;
        boolean rising = !onGround() && getDeltaMovement().y > -0.05 && !isInWater();
        if (critNext && !smashShield && rising && ++critWait < 5) return; // the critical comes on the way down
        if (blocking && dist < 3.2) { stopUsingItem(); shieldTicks = 0; return; }
        if (isUsingItem()) return;
        if (fallDistance > 0 && !onGround() && critNext) setSprinting(false); // no criticals while sprinting
        if (pointed() != target) return;
        boolean crit = fallDistance > 0 && !onGround() && !isSprinting();
        hit(target);
        critWait = 0;
        critNext = rand.nextDouble() < skill.strafe * CRIT;
        hesitate = rand.nextInt(2 + (int) (5 * (1 - skill.strafe)));
        resprint = 1 + (int) ((1 - skill.strafe) * 8);
        note(smashShield ? "knocked the shield away with its axe" : crit ? "landed a critical hit on the way down" : "hit with its weapon");
    }

    private void guard(Vec3 foe, double dist) {
        // the moment to hit back is right after you swing
        if (dist > 9 || getCooldowns().isOnCooldown(getOffhandItem()) || dist < 3.3 && charge() >= skill.charge && (seen().swung || rand.nextInt(30) == 0)) counter = 8;
        if (counter-- > 0) { fight(foe, dist); return; }
        if (!hold(weapon())) return;
        aim(foe.add(0, 1.3, 0));
        if (!isUsingItem() && rand.nextDouble() < skill.shield) { use(InteractionHand.OFF_HAND); note("raised its shield"); }
        if (dist > 3.2) toward(foe, true); else if (dist < 2) away(foe); else around(foe);
    }

    /** Closes a long gap with a pearl. */
    private boolean pearl(Vec3 foe, double dist) {
        int slot = hotbar(s -> s.is(Items.ENDER_PEARL));
        if (slot < 0 || dist < 12 || dist > 45 || getCooldowns().isOnCooldown(at(slot)) || getHealth() < 9 || rand.nextDouble() > skill.items * 0.1 && getInventory().getSelectedSlot() != slot) return false;
        if (toss(slot, foe, 1.5, 0.03)) note("threw a pearl to get there");
        return true;
    }

    // ---- throwing and shooting ----

    /** The angle that lands a shot this far away and this much higher, or NaN if it can't get there. */
    private static float arc(double far, double high, double speed, double fall) {
        double lo = -80, hi = 45;
        for (int n = 0; n < 18; n++) { double mid = (lo + hi) / 2; if (fly(far, mid, speed, fall) < high) lo = mid; else hi = mid; }
        return Math.abs(fly(far, hi, speed, fall) - high) > 1.5 ? Float.NaN : (float) -hi;
    }

    private static double fly(double far, double angle, double speed, double fall) {
        double a = Math.toRadians(angle), x = 0, y = 0, vx = speed * Math.cos(a), vy = speed * Math.sin(a);
        for (int t = 0; t < 100; t++) {
            if (x + vx >= far) return y + vy * (far - x) / vx;
            x += vx; y += vy; vx *= 0.99; vy = vy * 0.99 - fall;
        }
        return -99;
    }

    private boolean lineUp(Vec3 at, double speed, double fall) {
        float pitch = arc(flat(at), at.y - getEyeY() + 0.1, speed, fall);
        if (Float.isNaN(pitch)) pitch = -40;
        return aim((float) Math.toDegrees(Math.atan2(getX() - at.x, at.z - getZ())), pitch) < 2.5 + skill.aimError;
    }

    private boolean toss(int slot, Vec3 at, double speed, double fall) {
        boolean ready = hold(slot);
        if (!lineUp(at, speed, fall) || !ready) return false;
        return use(InteractionHand.MAIN_HAND).consumesAction();
    }

    /** A bow or crossbow with arrows and nothing else to fight with: a bow duel. */
    private boolean onlyShoots() {
        return has(s -> s.is(Items.BOW) || s.is(Items.CROSSBOW)) && (has(s -> s.is(ItemTags.ARROWS)) || hotbar(CrossbowItem::isCharged) >= 0)
            && !has(s -> s.is(ItemTags.SWORDS) || s.is(ItemTags.AXES) || s.is(Items.MACE) || s.is(Items.TRIDENT) || spear(s)
                || s.is(Items.END_CRYSTAL) || s.is(Items.RESPAWN_ANCHOR) || s.is(Items.TNT_MINECART) || s.is(Items.TNT));
    }

    private void shoot(Vec3 foe, double dist) {
        int slot = ready(s -> s.is(Items.BOW) || s.is(Items.CROSSBOW) || s.is(Items.TRIDENT));
        if (slot < 0) return;
        boolean only = onlyShoots();
        if (dist < 5 && !only) { moveTicks = 0; if (isUsingItem()) stopUsingItem(); return; }
        ItemStack s = at(slot);
        boolean cross = s.is(Items.CROSSBOW), trident = s.is(Items.TRIDENT);
        double speed = cross ? 3.15 : trident ? 2.5 : 3;
        Vec3 lead = guess((int) Math.min(12, dist / speed * skill.guess)).add(0, 1.1, 0);
        boolean ready = hold(slot), on = lineUp(lead, speed, 0.05);
        if (only && !sees(foe)) approach(foe, dist); else if (only && dist < 7) away(foe); else around(foe);
        if (!ready) return;
        if (cross && CrossbowItem.isCharged(s)) { if (on && sees(foe)) { use(InteractionHand.MAIN_HAND); note("fired its crossbow"); } return; }
        if (!isUsingItem()) { use(InteractionHand.MAIN_HAND); if (!isUsingItem()) moveTicks = 0; return; }
        int drawn = getTicksUsingItem();
        if (cross ? drawn >= CrossbowItem.getChargeDuration(s, this) : drawn >= (trident ? 11 : 21) && (on || only && drawn >= 27) && sees(foe)) { releaseUsingItem(); if (!cross) note(trident ? "threw its trident" : "shot a full bow"); }
    }

    private boolean sees(Vec3 foe) {
        return level().clip(new ClipContext(getEyePosition(), foe.add(0, 1.4, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS;
    }

    // ---- crystals and anchors ----

    /** How open this body is to a blast here, from 0 to 1. A block at the middle of the blast does not count: it is gone by then. */
    private float open(Vec3 blast, AABB box) {
        BlockPos self = BlockPos.containing(blast);
        int free = 0, all = 0;
        for (double x = 0; x <= 1; x += 0.5) for (double y = 0; y <= 1; y += 0.25) for (double z = 0; z <= 1; z += 0.5) {
            Vec3 from = new Vec3(Mth.lerp(x, box.minX, box.maxX), Mth.lerp(y, box.minY, box.maxY), Mth.lerp(z, box.minZ, box.maxZ));
            BlockHitResult r = level().clip(new ClipContext(from, blast, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
            all++;
            if (r.getType() == HitResult.Type.MISS || r.getBlockPos().equals(self)) free++;
        }
        return (float) free / all;
    }

    /** The health a blast would cost, after armor. */
    private float cost(LivingEntity who, Vec3 at, AABB box, Vec3 blast, float power) {
        double far = Math.sqrt(at.distanceToSqr(blast)) / (power * 2);
        if (far > 1) return 0;
        double p = (1 - far) * open(blast, box);
        float d = (float) ((p * p + p) / 2 * 7 * power * 2 + 1);
        d = switch (level().getDifficulty()) { case PEACEFUL -> 0; case EASY -> Math.min(d / 2 + 1, d); case HARD -> d * 1.5f; default -> d; };
        DamageSource src = damageSources().explosion(this, this);
        d = CombatRules.getDamageAfterAbsorb(who, d, src, who.getArmorValue(), (float) who.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        return CombatRules.getDamageAfterMagicAbsorb(d, EnchantmentHelper.getDamageProtection(level(), who, src));
    }

    /** What a blast is worth: what it does to you, less what it does to itself. Below 0 it is not worth it. */
    private double worth(Vec3 foe, Vec3 blast, float power) {
        float you = cost(target, foe, box(foe), blast, power);
        if (you < 2.5) return -1;
        float me = cost(this, position(), getBoundingBox(), blast, power), hp = getHealth() + getAbsorptionAmount();
        boolean safe = totem(getOffhandItem()) && skill.items > 0.3;
        if (me >= hp - 1 && !(safe && you >= seen().health)) return -1;
        return you * (you >= seen().health ? 2 : 1) - me * (hp < 10 ? 1.2 : 0.8);
    }

    private boolean free(BlockPos p, double tall) { return level().getEntities((Entity) null, new AABB(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + tall, p.getZ() + 1), e -> !e.isSpectator()).isEmpty(); }

    private boolean reach(Vec3 p) { return getEyePosition().distanceTo(p) < blockInteractionRange() - 0.05; }

    private interface Worth { double of(BlockPos p); }

    /** The best spot around you, out of the closest few that fit. */
    private BlockPos spot(Vec3 foe, Predicate<BlockPos> fits, Worth worth) {
        BlockPos c = BlockPos.containing(foe);
        List<BlockPos> all = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-4, -3, -4), c.offset(4, 2, 4))) if (reach(Vec3.atCenterOf(p)) && fits.test(p)) all.add(p.immutable());
        all.sort(Comparator.comparingDouble(p -> Vec3.atCenterOf(p).distanceToSqr(foe)));
        BlockPos best = null;
        double top = 0;
        for (int i = 0; i < Math.min(all.size(), 20); i++) { double v = worth.of(all.get(i)); if (v > top) { top = v; best = all.get(i); } }
        return best;
    }

    private static Vec3 above(BlockPos p) { return new Vec3(p.getX() + 0.5, p.getY() + 1, p.getZ() + 0.5); }

    private boolean holds(BlockPos p) { return (level().getBlockState(p).is(Blocks.OBSIDIAN) || level().getBlockState(p).is(Blocks.BEDROCK)) && level().isEmptyBlock(p.above()); }

    /** Is there obsidian or bedrock near you already, whoever put it there? */
    private boolean near(Vec3 foe) {
        BlockPos c = BlockPos.containing(foe);
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-4, -3, -4), c.offset(4, 2, 4))) if (holds(p)) return true;
        return false;
    }

    /** Somewhere a crystal can go right now. */
    private BlockPos base(Vec3 foe) {
        return spot(foe, p -> holds(p) && free(p.above(), 2) && face(p) != null,
            p -> worth(foe, above(p), 6));
    }

    /** A side of this block it can see and click. */
    private BlockHitResult face(BlockPos p) {
        VoxelShape shape = level().getBlockState(p).getShape(level(), p);
        if (shape.isEmpty()) return null;
        AABB b = shape.bounds().move(p);
        Vec3 eye = getEyePosition(), mid = b.getCenter();
        BlockHitResult best = null;
        for (Direction d : Direction.values()) {
            Vec3 on = mid.add(d.getStepX() * b.getXsize() / 2, d.getStepY() * b.getYsize() / 2, d.getStepZ() * b.getZsize() / 2);
            if (eye.subtract(on).dot(new Vec3(d.getStepX(), d.getStepY(), d.getStepZ())) <= 0 || !reach(on)) continue;
            BlockHitResult r = level().clip(new ClipContext(eye, on.add(on.subtract(eye).normalize().scale(0.05)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, this));
            if (r.getType() != HitResult.Type.MISS && r.getBlockPos().equals(p) && (best == null || d == Direction.UP)) best = new BlockHitResult(on, r.getDirection(), p, false);
        }
        return best;
    }

    /** Clicking this does something of its own: a bed, an anchor, a chest. Not something to build against. */
    private boolean opens(BlockPos p) {
        BlockState s = level().getBlockState(p);
        return s.is(Blocks.RESPAWN_ANCHOR) || s.getBlock() instanceof BedBlock || s.getMenuProvider(level(), p) != null;
    }

    /** The side of a neighbour to click so a block ends up here. */
    private BlockHitResult against(BlockPos p) {
        for (Direction d : new Direction[]{Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP}) {
            BlockPos n = p.relative(d);
            if (open(n) || opens(n)) continue;
            Direction side = d.getOpposite();
            Vec3 on = Vec3.atCenterOf(n).add(side.getStepX() * 0.5, side.getStepY() * 0.5, side.getStepZ() * 0.5);
            if (!reach(on)) continue;
            BlockHitResult r = level().clip(new ClipContext(getEyePosition(), on.add(on.subtract(getEyePosition()).normalize().scale(0.05)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, this));
            if (r.getType() != HitResult.Type.MISS && r.getBlockPos().equals(n) && r.getDirection() == side) return new BlockHitResult(on, side, n, false);
        }
        return null;
    }

    /** Puts its crosshair on this side of this block and clicks once it is there. */
    private boolean press(int slot, BlockHitResult on) {
        boolean ready = hold(slot);
        aim(on.getLocation());
        BlockHitResult now = looking();
        if (!ready || placeWait > 0 || now == null || !now.getBlockPos().equals(on.getBlockPos()) || now.getDirection() != on.getDirection()) return false;
        placeWait = skill.place;
        return click(now);
    }

    private boolean fits(BlockPos p) { return open(p) && free(p, 1) && level().getFluidState(p).isEmpty() && against(p) != null; }

    private void keepRange(Vec3 foe, double dist) {
        if (dist > 3.8) toward(foe, true); else if (dist < 2.4) away(foe); else around(foe);
    }

    /** A part of this box it can see and hit from here. */
    private Vec3 point(AABB b) {
        Vec3 eye = getEyePosition();
        for (double y : new double[]{0.5, 0.85, 0.15}) for (double x : new double[]{0.5, 0.1, 0.9}) for (double z : new double[]{0.5, 0.1, 0.9}) {
            Vec3 p = new Vec3(Mth.lerp(x, b.minX, b.maxX), Mth.lerp(y, b.minY, b.maxY), Mth.lerp(z, b.minZ, b.maxZ));
            Vec3 near = b.clip(eye, p).orElse(p);
            if (eye.distanceToSqr(near) < 8.7 && level().clip(new ClipContext(eye, near, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS) return p;
        }
        return null;
    }

    private void crystal(Vec3 foe, double dist) {
        // a crystal that is there and worth it: break it
        EndCrystal pop = null;
        Vec3 aimAt = null;
        double top = 0;
        for (EndCrystal c : level().getEntitiesOfClass(EndCrystal.class, getBoundingBox().inflate(5))) {
            boolean mine = ownBase != null && c.blockPosition().below().equals(ownBase);
            if (c.tickCount < (mine ? 1 + set.ping / 50 : delay()) || c.getBoundingBox().distanceToSqr(getEyePosition()) > 9) continue;
            Vec3 at = point(c.getBoundingBox());
            double v = at == null ? 0 : worth(foe, c.position(), 6);
            if (v > top) { top = v; pop = c; aimAt = at; }
        }
        if (pop != null) {
            aim(aimAt);
            keepRange(foe, dist);
            if (isUsingItem()) stopUsingItem();
            if (placeWait <= 0 && pointed() == pop) { hit(pop); placeWait = skill.place; stats.crystals++; note("broke a crystal next to the other one"); }
            return;
        }
        BlockPos on = dist < 7 ? base(foe) : null;
        if (on != null) {
            int slot = ready(s -> s.is(Items.END_CRYSTAL));
            BlockHitResult side = face(on);
            if (slot >= 0 && side != null && press(slot, side)) { ownBase = on; note("placed a crystal"); }
            keepRange(foe, dist);
            return;
        }
        BlockPos put = dist < 7 && has(s -> s.is(Items.OBSIDIAN)) ? spot(foe, p -> fits(p) && level().isEmptyBlock(p.above()) && free(p.above(), 2), p -> worth(foe, above(p), 6)) : null;
        if (put != null) {
            int slot = ready(s -> s.is(Items.OBSIDIAN));
            BlockHitResult side = against(put);
            if (slot >= 0 && side != null && press(slot, side)) note("placed obsidian for a crystal");
            keepRange(foe, dist);
            return;
        }
        if (dist < 3 && sees(foe) || dist > 6) fight(foe, dist);
        else { aim(foe.add(0, 1, 0)); toward(foe, true); } // look for an angle
    }

    private void anchor(Vec3 foe, double dist) {
        boolean bed = anchor != null && level().getBlockState(anchor).getBlock() instanceof BedBlock;
        if (anchor != null && (bed || level().getBlockState(anchor).is(Blocks.RESPAWN_ANCHOR))) {
            boolean charged = bed || level().getBlockState(anchor).getValue(RespawnAnchorBlock.CHARGE) > 0;
            BlockHitResult side = face(anchor);
            double worth = side == null ? -1 : worth(foe, Vec3.atCenterOf(anchor), 5);
            if (worth <= 0 && ++digTicks > 30) { anchor = null; digTicks = 0; }
            if (side != null && (worth > 0 || !charged)) {
                int slot = charged ? weapon() : ready(s -> s.is(Items.GLOWSTONE));
                match.blaster = this;
                boolean done = slot >= 0 && press(slot, side);
                match.blaster = null;
                if (done) {
                    note(bed ? "blew up a bed next to the other one" : charged ? "set off an anchor next to the other one" : "charged an anchor");
                    if (charged) { stats.anchors++; anchor = null; }
                }
                keepRange(foe, dist);
                return;
            }
            if (anchor != null) { aim(Vec3.atCenterOf(anchor)); keepRange(foe, dist); return; }
        } else anchor = null;
        boolean beds = !anchors();
        BlockPos put = dist < 7 ? spot(foe, p -> fits(p) && (!beds || open(p.relative(getDirection()))), p -> worth(foe, Vec3.atCenterOf(p), 5)) : null;
        if (put == null) { fight(foe, dist); return; }
        int slot = ready(s -> beds ? s.is(ItemTags.BEDS) : s.is(Items.RESPAWN_ANCHOR));
        BlockHitResult side = against(put);
        if (slot >= 0 && side != null && press(slot, side)) { anchor = put; digTicks = 0; note(beds ? "placed a bed" : "placed an anchor"); }
        keepRange(foe, dist);
    }

    // ---- mace, wind charges and elytra ----

    private boolean launched, jumpNext;

    private boolean wings() {
        boolean on = at(38).has(DataComponents.GLIDER) && hotbar(SparBot::plate) >= 0, off = plate(at(38)) && has(s -> s.has(DataComponents.GLIDER));
        return (on || off) && has(s -> s.is(Items.FIREWORK_ROCKET)); // without a chestplate to swap to there is no way out of a glide
    }

    private static boolean plate(ItemStack s) { return slot(s) == EquipmentSlot.CHEST && !s.has(DataComponents.GLIDER); }
    private static EquipmentSlot slot(ItemStack s) { return s.has(DataComponents.EQUIPPABLE) ? s.get(DataComponents.EQUIPPABLE).slot() : null; }

    private void smash(Vec3 foe, double dist) {
        int mace = hotbar(s -> s.is(Items.MACE));
        if (mace < 0) { ready(s -> s.is(Items.MACE)); return; }
        if (isFallFlying()) { dive(foe, dist); return; }
        if (!onGround()) {
            boolean ready = hold(mace);
            aim(foe.add(0, 1, 0));
            if (flat(foe) > 0.6) toward(foe, true);
            // hit as late as it dares: every block fallen adds damage
            double left = getY() - foe.y;
            if (ready && fallDistance > 1.5 && pointed() == target && (left < 2.6 || rand.nextDouble() > skill.guess)) {
                double fell = fallDistance;
                hit(target);
                stats.smashes++;
                stats.best = Math.max(stats.best, fell);
                note("smashed with the mace after a fall");
            } else if (at(38).has(DataComponents.GLIDER) && has(s -> s.is(Items.FIREWORK_ROCKET)) && launched && getDeltaMovement().y < 0 && fallDistance < 1.5 && getY() < foe.y + 8) tryToStartFallFlying();
            return;
        }
        if (jumpNext) { jumpNext = false; keyJump = true; hold(mace); toward(foe, true); return; }
        if (launched) { launched = false; moveTicks = Math.min(moveTicks, 10); }
        if (wings() && dist > 4) {
            int wings = at(38).has(DataComponents.GLIDER) ? -1 : ready(s -> s.has(DataComponents.GLIDER));
            if (wings >= 0) { // right click swaps it with the chestplate, no inventory needed, so it keeps running
                aim(foe.add(0, 1, 0));
                toward(foe, true);
                if (hold(wings)) { use(InteractionHand.MAIN_HAND); note("swapped its chestplate for the elytra"); }
                return;
            }
            int rocket = hotbar(s -> s.is(Items.FIREWORK_ROCKET));
            if (rocket >= 0) { hold(rocket); aim((float) Math.toDegrees(Math.atan2(getX() - foe.x, foe.z - getZ())), -55); keyJump = true; launched = true; return; }
        }
        int wind = hotbar(s -> s.is(Items.WIND_CHARGE));
        if (wind < 0) { ready(s -> s.is(Items.WIND_CHARGE)); if (!has(s -> s.is(Items.WIND_CHARGE))) fight(foe, dist); return; }
        if (dist > 7) { toward(foe, true); aim(foe.add(0, 1.2, 0)); hold(wind); return; }
        boolean ready = hold(wind);
        double off = aim((float) Math.toDegrees(Math.atan2(getX() - foe.x, foe.z - getZ())), 86);
        toward(foe, true);
        if (!ready || off > 14 || getCooldowns().isOnCooldown(at(wind))) return;
        use(InteractionHand.MAIN_HAND);
        launched = jumpNext = true; // it goes off a moment later, as the jump starts
        note("launched itself with a wind charge");
    }

    /** Up on a rocket, over you, down, out of the elytra and into the smash. */
    private void dive(Vec3 foe, double dist) {
        double high = getY() - foe.y;
        float yaw = (float) Math.toDegrees(Math.atan2(getX() - foe.x, foe.z - getZ()));
        double off = getY() - level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, getBlockX(), getBlockZ());
        if (high < 16 && off < 35 && getDeltaMovement().y > -0.6 && fallDistance < 3) {
            aim(yaw, flat(foe) < 6 ? -80 : -55);
            int rocket = hotbar(s -> s.is(Items.FIREWORK_ROCKET));
            if (rocket >= 0 && hold(rocket) && getXRot() < -35 && getDeltaMovement().length() < 0.9 && placeWait <= 0) { use(InteractionHand.MAIN_HAND); placeWait = 20; note("flew up on a rocket"); }
            return;
        }
        aim(foe.add(0, 0.5, 0));
        if (high > 11 || flat(foe) > 5) return;
        int chest = hotbar(SparBot::plate); // the same right click in the air: gliding stops, falling starts
        if (chest >= 0 && hold(chest)) { use(InteractionHand.MAIN_HAND); note("swapped its elytra for the chestplate to smash"); }
    }

    // ---- spear ----

    private boolean lunging;
    private int leaveTicks;
    private static boolean lunge(ItemStack s) { return s.getEnchantments().keySet().stream().anyMatch(e -> e.is(Enchantments.LUNGE)); }

    private void spear(Vec3 foe, double dist) {
        int slot = ready(SparBot::spear);
        if (slot < 0) return;
        boolean ready = hold(slot);
        aim(foe.add(0, 1.15, 0));
        boolean charging = isUsingItem() && spear(useItem);
        if (charging) {
            int delay = useItem.get(DataComponents.KINETIC_WEAPON).delayTicks();
            if (getTicksUsingItem() < delay && dist < 5 && onGround()) { away(foe); setSprinting(false); return; } // not lowered yet: keep the distance
            toward(foe, true);
            if (onGround() && isSprinting() && dist > 3 && rand.nextDouble() < skill.strafe) keyJump = true; // faster, so it hits harder
            if (dist < 1.6 || getTicksUsingItem() > 90) { releaseUsingItem(); note(lunging ? "lunged in and charged with the spear" : "charged with the spear"); lunging = false; }
            return;
        }
        if (!ready) { toward(foe, true); return; }
        // the big one: jump, stab to lunge, then charge while still flying at you
        boolean far = dist > 7 && dist < 14 && sees(foe) && getFoodData().getFoodLevel() > 6 && lunge(at(slot));
        if (far && charge() >= 1 && rand.nextDouble() < skill.items) {
            toward(foe, true);
            if (onGround()) { keyJump = true; return; }
            hit(null);
            lunging = true;
            return;
        }
        if (lunging && !onGround()) { use(InteractionHand.MAIN_HAND); return; }
        lunging = false;
        if (dist > 3.4) { toward(foe, true); if (dist < 13 && !(far && charge() < 1 && charge() > 0.5)) use(InteractionHand.MAIN_HAND); return; }
        // too close for a charge: stab, then make room again, best of all by lunging away
        if (leaveTicks <= 0 && charge() >= 0.8 && getFoodData().getFoodLevel() > 9 && lunge(at(slot)) && rand.nextDouble() < skill.items * 0.08) leaveTicks = 14;
        if (leaveTicks > 0) {
            leaveTicks--;
            away(foe);
            if (aim((float) Math.toDegrees(Math.atan2(foe.x - getX(), getZ() - foe.z)), 0) < 25 && charge() >= 1) {
                if (onGround()) { keyJump = true; return; }
                hit(null);
                leaveTicks = 0;
                note("lunged away to make room for a charge");
            }
            return;
        }
        if (charge() >= 1 && pointed() == target) { hit(target); note("stabbed with the spear"); }
        if (dist < 3.6) away(foe); else if (charge() > 0.7) toward(foe, false); else around(foe);
    }

    // ---- landing in water ----

    private int scoopTicks;
    private BlockPos water;
    private boolean throwBad;

    /** Falling too far with a water bucket: switch to it, look down, pour at the last moment. */
    private boolean clutch(Vec3 foe) {
        if (onGround() || isInWater() || isFallFlying() || fallDistance < 2.5 || getDeltaMovement().y > -0.5) return false;
        int slot = hotbar(s -> s.is(Items.WATER_BUCKET));
        if (slot < 0 || level().environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, blockPosition())) return false;
        double drop = 0;
        BlockPos.MutableBlockPos p = blockPosition().mutable();
        while (drop < 16 && !solid(p)) {
            if (!level().getFluidState(p).isEmpty()) return false; // soft enough already
            p.move(Direction.DOWN);
            drop = getY() - p.getY() - 1;
        }
        double all = fallDistance + drop, safe = getAttributeValue(Attributes.SAFE_FALL_DISTANCE);
        if (drop >= 16 || all < safe + 3) return false;
        // over the other one with the mace: the hit takes the fall away, so that comes first
        if (move == Move.SMASH && flat(foe) < 2.6 && getY() > foe.y - 0.5) return false;
        boolean ready = hold(slot);
        aim(getYRot(), 90);
        BlockHitResult on = looking();
        if (!ready || on == null || on.getDirection() != Direction.UP || rand.nextDouble() > 0.2 + skill.items) return true;
        BlockPos into = on.getBlockPos().above();
        if (use(InteractionHand.MAIN_HAND).consumesAction()) { water = into; scoopTicks = 30; stats.clutches++; note("landed in its own water"); }
        return true;
    }

    /** Takes the water back, so it can do it again. */
    private boolean scoop() {
        if (scoopTicks <= 0 || water == null) return false;
        int slot = hotbar(s -> s.is(Items.BUCKET));
        if (slot < 0 || !level().getFluidState(water).isSource() || !reach(Vec3.atCenterOf(water))) { if (onGround() || isInWater()) scoopTicks = 0; return false; }
        if (!onGround() && !isInWater()) return true;
        boolean ready = hold(slot);
        if (aim(Vec3.atBottomCenterOf(water).add(0, 0.3, 0)) < 12 && ready && use(InteractionHand.MAIN_HAND).consumesAction()) scoopTicks = 0;
        return true;
    }

    // ---- TNT, minecarts and the rod ----

    private boolean anchors() { return has(s -> s.is(Items.RESPAWN_ANCHOR)) && has(s -> s.is(Items.GLOWSTONE)) && !RespawnAnchorBlock.canSetSpawn(level(), blockPosition()); }
    private boolean beds() { return has(s -> s.is(ItemTags.BEDS)) && Ver.bedsExplode(level(), blockPosition()); }
    private static boolean fireBow(ItemStack s) { return s.is(Items.BOW) && s.getEnchantments().keySet().stream().anyMatch(e -> e.is(Enchantments.FLAME)); }
    private boolean carts() { return has(s -> s.is(Items.TNT_MINECART)) && has(s -> s.is(ItemTags.RAILS)) && has(SparBot::fireBow) && has(s -> s.is(ItemTags.ARROWS)); }
    private boolean tnt() { return has(s -> s.is(Items.TNT)) && has(SparBot::lighter); }
    private static boolean lighter(ItemStack s) { return s.is(Items.FLINT_AND_STEEL) || s.is(Items.FIRE_CHARGE); }

    private void blast(Vec3 foe, double dist) {
        // a cart that is there and worth it: a burning arrow sets it off at once
        MinecartTNT cart = null;
        double top = 0;
        for (MinecartTNT c : level().getEntitiesOfClass(MinecartTNT.class, getBoundingBox().inflate(6))) {
            Vec3 mid = c.getBoundingBox().getCenter();
            if (c.isPrimed() || level().clip(new ClipContext(getEyePosition(), mid, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() != HitResult.Type.MISS) continue;
            double v = worth(foe, c.position(), 4);
            if (v > top) { top = v; cart = c; }
        }
        if (cart != null && has(SparBot::fireBow) && has(s -> s.is(ItemTags.ARROWS))) {
            int bow = ready(SparBot::fireBow);
            if (bow < 0) return;
            boolean ready = hold(bow), on = lineUp(cart.getBoundingBox().getCenter(), 0.96, 0.05);
            keepRange(foe, dist);
            if (!ready) return;
            if (!isUsingItem()) use(InteractionHand.MAIN_HAND);
            else if (getTicksUsingItem() >= 8 && on) { releaseUsingItem(); stats.carts++; note("set off a TNT minecart with a burning arrow"); }
            return;
        }
        if (isUsingItem()) stopUsingItem();
        if (dist < 7 && carts()) {
            BlockPos rail = spot(foe, p -> level().getBlockState(p).getBlock() instanceof BaseRailBlock && free(p, 1) && face(p) != null, p -> worth(foe, Vec3.atBottomCenterOf(p), 4));
            if (rail != null) {
                int slot = ready(s -> s.is(Items.TNT_MINECART));
                BlockHitResult side = face(rail);
                if (slot >= 0 && side != null && press(slot, side)) note("put a TNT minecart on a rail");
                keepRange(foe, dist);
                return;
            }
            BlockPos put = spot(foe, p -> fits(p) && level().getBlockState(p.below()).isFaceSturdy(level(), p.below(), Direction.UP), p -> worth(foe, Vec3.atBottomCenterOf(p), 4));
            if (put != null) {
                int slot = ready(s -> s.is(ItemTags.RAILS));
                BlockHitResult side = against(put);
                if (slot >= 0 && side != null) press(slot, side);
                keepRange(foe, dist);
                return;
            }
        } else if (dist < 7 && tnt()) {
            BlockPos there = spot(foe, p -> level().getBlockState(p).is(Blocks.TNT) && face(p) != null, p -> 1);
            BlockPos put = there != null ? there : spot(foe, this::fits, p -> 5 - Vec3.atCenterOf(p).distanceTo(foe));
            if (put != null) {
                int slot = ready(there != null ? SparBot::lighter : s -> s.is(Items.TNT));
                BlockHitResult side = there != null ? face(put) : against(put);
                if (slot >= 0 && side != null && press(slot, side) && there != null) { note("lit TNT next to the other one"); move = Move.RETREAT; moveTicks = 30; return; }
                keepRange(foe, dist);
                return;
            }
        }
        fight(foe, dist);
    }

    /** Hooks you and pulls you in. */
    private void rod(Vec3 foe, double dist) {
        int slot = ready(s -> s.is(Items.FISHING_ROD));
        if (slot < 0) return;
        boolean ready = hold(slot), on = lineUp(foe.add(0, 1, 0), 1.2, 0.03);
        around(foe);
        if (!ready) return;
        if (fishing == null) { if (dist < 3.5) moveTicks = 0; else if (on && sees(foe)) use(InteractionHand.MAIN_HAND); return; }
        boolean caught = fishing.getHookedIn() == target;
        if (!caught && fishing.tickCount < 16) return;
        use(InteractionHand.MAIN_HAND);
        if (caught) note("pulled the other one in with a fishing rod");
        moveTicks = 0;
    }

    // ---- webs, lava and bad potions ----

    private void trap(Vec3 foe, double dist) {
        if (throwBad) {
            int pot = ready(SparBot::bad);
            if (pot < 0) { if (!has(SparBot::bad)) moveTicks = 0; return; }
            around(foe);
            if (toss(pot, foe.add(0, 0.3, 0), 0.6, 0.05)) { note("threw a harmful potion"); moveTicks = 0; }
            return;
        }
        int slot = ready(s -> s.is(Items.COBWEB) || s.is(Items.LAVA_BUCKET));
        BlockPos p = BlockPos.containing(foe.x, foe.y + 0.1, foe.z);
        if (slot < 0 || dist > 4.6 || opens(p.below()) || !open(p) || !level().getFluidState(p).isEmpty() || !seen().ground || level().getBlockState(p).is(Blocks.COBWEB)) { moveTicks = 0; fight(foe, dist); return; }
        BlockHitResult on = new BlockHitResult(Vec3.atBottomCenterOf(p), Direction.UP, p.below(), false);
        boolean ready = hold(slot);
        aim(on.getLocation());
        keepRange(foe, dist);
        BlockHitResult now = looking();
        if (!ready || placeWait > 0 || now == null || !now.getBlockPos().equals(p.below()) || now.getDirection() != Direction.UP) return;
        placeWait = skill.place;
        boolean web = at(slot).is(Items.COBWEB);
        if (web ? click(now) : use(InteractionHand.MAIN_HAND).consumesAction()) { note(web ? "trapped the other one in a cobweb" : "poured lava under the other one"); moveTicks = 0; }
    }

    // ---- for the review after a round ----

    private void note(String text) { Match.note(this, text); }
    Move move() { return move; }
}
