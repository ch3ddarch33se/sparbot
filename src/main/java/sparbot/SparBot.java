package sparbot;

import com.mojang.authlib.GameProfile;
import java.util.ArrayDeque;
import java.util.UUID;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.item.*;
import net.minecraft.network.play.server.S25PacketBlockBreakAnim;
import net.minecraft.pathfinding.PathEntity;
import net.minecraft.pathfinding.PathFinder;
import net.minecraft.pathfinding.PathPoint;
import net.minecraft.server.management.ItemInWorldManager;
import net.minecraft.util.*;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.WorldServer;
import net.minecraft.world.pathfinder.WalkNodeProcessor;
import net.minecraft.world.WorldSettings;

/** A real server-side player with no client behind it. It uses the same movement, hit and item code as you. */
public class SparBot extends EntityPlayerMP {
    final EntityPlayerMP viewer;
    Match match; // set by the match it is in
    EntityPlayerMP target;
    final Stats stats = new Stats();
    private final Settings.Fighter settings;
    private Skill skill;
    private boolean active;

    private final ArrayDeque<Vec3> seen = new ArrayDeque<Vec3>(), speeds = new ArrayDeque<Vec3>(), hitboxes = new ArrayDeque<Vec3>();
    private Vec3 frame, frameSpeed; // what is on its screen right now
    private double frames;
    private int frameAge;
    private boolean newFrame, clicking;
    private int tired; // ticks of clicking, wears off twice as fast
    private final ArrayDeque<Integer> clickTimes = new ArrayDeque<Integer>();
    private final ArrayDeque<double[]> knocks = new ArrayDeque<double[]>();
    private double[] own; // its own speed: only knockback that reached it may change this, as for a real client
    private double clicks, errYaw, errPitch;
    private int strafeDir = 1, strafeTicks, wtapTicks, blockTicks, rodTicks, rodCooldown, bowTicks, bowCooldown, busyTicks, bridgeTicks;
    private EnumFacing bridgeWay = EnumFacing.NORTH;
    int placeCooldown;
    private int lastHit = -99, lastFelt = -99;
    private boolean usingSeen;
    private final ArrayDeque<Boolean> usings = new ArrayDeque<Boolean>();
    private int heldTicks;
    private final ArrayDeque<Float> healthSeen = new ArrayDeque<Float>();
    final Hands hands = new Hands(this);
    private boolean freshSprint = true, jumpReset;

    final Brain brain;
    Brain.Tactic tactic = Brain.Tactic.RUSH;
    private Brain.Scene scene;
    private int turning, tacticTicks, roundTicks, flankSide;
    private Vec3 spot; // where the tactic wants it to stand
    private PathEntity flank;
    private final ArrayDeque<Integer> foes = new ArrayDeque<Integer>(); // what you were holding, seen as late as the rest

    private int climbing; // above 0: on its way out of a hole, and not stopping to shoot
    private boolean ranged; // a bow and nothing better than fists for up close
    private boolean sealed, walled, trapped; // a wall it cannot jump is in the way, and no way around it
    private int walledTicks, routeCheck, digWait, lastDig;
    private PathEntity route;
    private EnumFacing digWay;
    private BlockPos digging;
    private float dug;

    /** Numbers for the watch mode. */
    static class Stats {
        int hits, swings, sprintHits, combo, best, jumpResets;
        boolean first;
        void reset() { hits = swings = sprintHits = combo = best = jumpResets = 0; first = false; }
    }

    public SparBot(EntityPlayerMP viewer, Settings.Fighter settings, String name) {
        super(viewer.mcServer, (WorldServer) viewer.worldObj,
              new GameProfile(UUID.nameUUIDFromBytes(("SparBot:" + name).getBytes()), name),
              new ItemInWorldManager(viewer.worldObj));
        this.viewer = viewer;
        this.target = viewer;
        this.settings = settings;
        this.brain = new Brain(name);
        this.skill = new Skill(settings.skill);
        this.playerNetServerHandler = new SilentConnection(viewer.mcServer, this);
        this.theItemInWorldManager.setGameType(WorldSettings.GameType.SURVIVAL);
    }

    public void setActive(boolean active) { this.active = active; }

    /** The bot's ping in ticks. It sees you this late, and knockback takes this long to move it. */
    private int lag() { return Math.round(settings.ping / 50f); }

    void knock(boolean add, double x, double y, double z) {
        knocks.add(new double[]{ticksExisted + lag(), x, y, z, add ? 1 : 0});
    }

    public void resetState() {
        clearItemInUse();
        if (fishEntity != null) fishEntity.setDead();
        seen.clear();
        speeds.clear();
        frame = null;
        frames = frameAge = 0;
        hitboxes.clear();
        healthSeen.clear();
        heldTicks = 0;
        knocks.clear();
        own = null;
        clicks = tired = 0;
        wtapTicks = blockTicks = rodTicks = bowTicks = placeCooldown = busyTicks = bridgeTicks = 0;
        rodCooldown = 20; bowCooldown = 20; climbing = 0;
        free();
        foes.clear();
        scene = null;
        spot = null;
        flank = null;
        tactic = Brain.Tactic.RUSH;
        tacticTicks = roundTicks = 0;
        brain.newRound();
        jumpReset = false;
        hands.reset();
        freshSprint = true;
        motionX = motionY = motionZ = 0;
        fallDistance = 0;
    }

    @Override public void onUpdate() {
        super.onUpdate();
        skill = new Skill(settings.skill);
        if (own != null) { motionX = own[0]; motionY = own[1]; motionZ = own[2]; }
        jumpReset = clicking = false;
        while (!knocks.isEmpty() && knocks.getFirst()[0] <= ticksExisted) {
            double[] k = knocks.removeFirst();
            boolean add = k[4] == 1;
            motionX = k[1] + (add ? motionX : 0); motionY = k[2] + (add ? motionY : 0); motionZ = k[3] + (add ? motionZ : 0);
            jumpReset = onGround && chance(skill.jumpReset);
        }
        while (!clickTimes.isEmpty() && clickTimes.getFirst() <= ticksExisted - 20) clickTimes.removeFirst();
        cps = clickTimes.size();
        moveForward = moveStrafing = 0;
        isJumping = false;
        setSneaking(false);
        if (active) pickTarget();
        if (active && !(match != null && match.isOut(target)) && target.isEntityAlive() && target.worldObj == worldObj) think();
        else setSprinting(false);
        tired = clicking ? tired + 1 : Math.max(0, tired - 2);
        double x = posX, y = posY, z = posZ;
        onUpdateEntity();
        own = new double[]{motionX, motionY, motionZ};
        addMovementStat(posX - x, posY - y, posZ - z); // running and jumping make it hungry, like you
        handleFalling(posY - y, onGround);
    }

    /** In a 2v2: goes for whoever is close or weak, but does not flip back and forth. */
    private void pickTarget() {
        if (match == null || match.mate == null || (ticksExisted % 10 != 0 && match.enemies(this, target) && !match.isOut(target))) return;
        EntityPlayerMP best = null;
        double top = Double.MAX_VALUE;
        for (EntityPlayerMP p : match.fighters()) {
            if (!match.enemies(this, p) || match.isOut(p)) continue;
            double score = getDistanceToEntity(p) + p.getHealth() * 0.15 + (canEntityBeSeen(p) ? 0 : 4) - (p == target ? 3 : 0);
            if (score < top) { top = score; best = p; }
        }
        if (best == null || best == target) return;
        target = best;
        seen.clear(); speeds.clear(); hitboxes.clear(); foes.clear();
        frame = null;
        scene = null;
        turning = delay(); // it takes a moment to take in someone new
    }

    private boolean chance(double p) { return rand.nextDouble() < p; }

    private void think() {
        look();
        Vec3 at = predict();
        healthSeen.addLast(getHealth());
        while (healthSeen.size() > delay() + 1) healthSeen.removeFirst();
        heldTicks++;
        double dx = at.xCoord - posX, dz = at.zCoord - posZ;
        double dist = Math.sqrt(dx * dx + dz * dz);
        boolean sees = canEntityBeSeen(target);

        if (rodCooldown > 0) rodCooldown--;
        if (bowCooldown > 0) bowCooldown--;
        if (placeCooldown > 0) placeCooldown--;

        roundTicks++;
        if (turning > 0) { turning--; aim(at.xCoord, at.yCoord + 1.4, at.zCoord, true); return; }
        if (busyTicks > 0) { busyTicks--; setSprinting(false); return; } // inventory open: it can't move or hit
        if (hands.emergency(at)) return;
        if (hands.busy()) { if (hands.play(at, dx, dz, dist, sees)) return; }
        else if (hands.care(at, dist)) return;
        decide(at, dx, dz, dist, sees);
        if (shoot(at, dist, sees)) return;
        if (!hands.busy() && hands.play(at, dx, dz, dist, sees)) return;

        if (bridge(dx, dz, dist)) return;
        if (tactic == Brain.Tactic.FLANK && goAround(at)) return;
        if (escape(at, dx, dz, dist, sees)) return;

        int sword = weapon();
        if (rodTicks > 0) {
            if (--rodTicks == 7) {
                use();
                Coach.note(this, "used the rod to stop the other one's run-up, then goes in");
            }
        } else hold(sword);

        aim(at.xCoord, at.yCoord + Math.min(target.getEyeHeight(), Math.max(0.4, posY + getEyeHeight() - at.yCoord)), at.zCoord, true);

        if (tactic == Brain.Tactic.ROD && rodTicks == 0 && rodCooldown == 0 && sees) {
            rodCooldown = 20;
            hold(find(ItemFishingRod.class));
            rodTicks = 8 + skill.swap;
        }

        move(dist, dx, dz);
        fight(sees, dist);
    }

    /** Ticks between you doing something and it reacting: its reaction time, its ping, and one frame to be drawn. */
    int delay() { return (int) Math.round((skill.reaction + settings.ping + 1000.0 / settings.fps) / 50); }

    /** Updates its screen. Under 20 FPS it misses ticks: you jump from place to place and its aim only moves on a new frame. */
    private void look() {
        frames += settings.fps / 20.0;
        frameAge++;
        newFrame = frame == null || frames >= 1;
        if (newFrame) {
            frames -= Math.floor(frames);
            Vec3 now = new Vec3(target.posX, target.posY, target.posZ);
            frameSpeed = frame == null ? new Vec3(0, 0, 0)
                : new Vec3((now.xCoord - frame.xCoord) / frameAge, (now.yCoord - frame.yCoord) / frameAge, (now.zCoord - frame.zCoord) / frameAge);
            frame = now;
            frameAge = 0;
        }
        seen.addLast(frame);
        speeds.addLast(frameSpeed);
        while (seen.size() > delay() + 1) { seen.removeFirst(); speeds.removeFirst(); }
        ItemStack inHand = target.getHeldItem();
        foes.addLast(inHand == null || !(inHand.getItem() instanceof ItemBow) ? Brain.OTHER : target.isUsingItem() ? Brain.DRAWING : Brain.BOW);
        while (foes.size() > delay() + 1) foes.removeFirst();
        usings.addLast(target.isUsingItem() && inHand != null && !(inHand.getItem() instanceof ItemSword));
        while (usings.size() > delay() + 1) usings.removeFirst();
        usingSeen = usings.getFirst();
        hitboxes.addLast(frame);
        while (hitboxes.size() > lag() + 1) hitboxes.removeFirst();
    }

    /** Where you were when it last could react, moved on by your speed back then. It knows nothing newer than that. */
    private Vec3 predict() {
        Vec3 old = seen.getFirst(), v = speeds.getFirst();
        double k = skill.guess * (seen.size() - 1);
        return new Vec3(old.xCoord + v.xCoord * k, old.yCoord, old.zCoord + v.zCoord * k);
    }

    /** Switches to a slot. False until it has been in hand for a moment, as nobody switches and uses in the same instant. */
    boolean hold(int slot) {
        if (inventory.currentItem != slot) { inventory.currentItem = slot; heldTicks = 0; }
        return heldTicks >= skill.swap;
    }

    // ---- movement ----

    void move(double dist, double dx, double dz) {
        double forward = 1, strafe = 0;
        if (wtapTicks > 0) {
            wtapTicks--;
            forward = 0;
            if (wtapTicks == 0) freshSprint = true;
        } else if (dist < 1.6) {
            forward = -1; // too close: make room so it can keep hitting first
        } else if (tactic == Brain.Tactic.HOLD) {
            forward = dist < 3.4 ? -1 : 0; // let you come into its range
        }
        boolean zigzag = tactic == Brain.Tactic.DODGE || foes.getFirst() == Brain.DRAWING;
        if (--strafeTicks <= 0) {
            strafeTicks = zigzag ? 4 + rand.nextInt(8) : 8 + rand.nextInt(18);
            strafeDir = rand.nextBoolean() ? 1 : -1;
            if (!chance(tactic == Brain.Tactic.DODGE ? 0.5 + skill.strafe / 2 : skill.strafe)) strafeDir = 0;
        }
        int away = arrowComing();
        if (away != 0) { strafeDir = away; strafeTicks = 6; }
        if (dist < 5 || zigzag || away != 0 || tactic == Brain.Tactic.HOLD) strafe = strafeDir;
        double wx = dx, wz = dz;
        if (spot != null && wtapTicks == 0) { // walks to its spot with its eyes on you
            wx = spot.xCoord - posX; wz = spot.zCoord - posZ;
            double far = Math.hypot(wx, wz), yaw = Math.toRadians(rotationYaw);
            if (far > 0.5) {
                forward = key((-Math.sin(yaw) * wx + Math.cos(yaw) * wz) / far);
                strafe = key((Math.cos(yaw) * wx + Math.sin(yaw) * wz) / far);
                if (spot.yCoord > posY + 0.6 && isCollidedHorizontally && onGround) isJumping = true;
                if (!ground(posX + wx / far * 0.9, posZ + wz / far * 0.9)) forward = strafe = 0;
            }
        }

        // the harder levels jump when hit, which cuts the knockback
        if (jumpReset) { isJumping = true; stats.jumpResets++; Coach.note(this, "jumped as it got hit, to take less knockback"); }
        if (isCollidedHorizontally && onGround && forward > 0) isJumping = true;
        if (isInWater() || isInLava()) isJumping = true;

        double len = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        // sprint jump to close distance, but only with enough floor ahead to land on
        boolean runway = true;
        for (int i = 1; i <= 5; i++) runway &= ground(posX + dx / len * i, posZ + dz / len * i);
        if (dist > 7 && onGround && forward > 0 && runway && !zigzag) isJumping = true;
        if (onGround && !ground(posX + dx / len * 0.9, posZ + dz / len * 0.9) && forward > 0) {
            isJumping = false;
            strafe = 0;
            forward = 0;
        } else if (onGround && strafe != 0) {
            // do not strafe off an edge
            double yaw = Math.toRadians(rotationYaw);
            if (!ground(posX + Math.cos(yaw) * strafe * 1.3, posZ + Math.sin(yaw) * strafe * 1.3)) strafeDir = -strafeDir;
            strafe = strafeDir;
            if (!ground(posX + Math.cos(yaw) * strafe * 1.3, posZ + Math.sin(yaw) * strafe * 1.3)) strafe = 0;
        }

        // lava, fire, cactus and cobwebs: stops short and goes around, still facing you
        if (onGround && !hands.danger(posX, posZ)) {
            double yaw = Math.toRadians(rotationYaw), fx = -Math.sin(yaw), fz = Math.cos(yaw), sx = Math.cos(yaw), sz = Math.sin(yaw);
            if (forward != 0 && (hands.danger(posX + fx * forward * 0.7, posZ + fz * forward * 0.7) || forward > 0 && hands.danger(posX + fx * 1.3, posZ + fz * 1.3))) {
                forward = 0;
                isJumping = false;
                if (strafeDir == 0) strafeDir = 1;
                strafe = strafeDir;
                strafeTicks = Math.max(strafeTicks, 4);
            }
            if (strafe != 0 && (hands.danger(posX + sx * strafe * 0.8, posZ + sz * strafe * 0.8) || !ground(posX + sx * strafe * 1.3, posZ + sz * strafe * 1.3))) { strafe = 0; strafeDir = -strafeDir; }
        }

        boolean slow = isUsingItem();
        setSprinting(forward > 0 && !slow && !isCollidedHorizontally && getFoodStats().getFoodLevel() > 6);
        double k = slow ? 0.2 : 1;
        moveForward = (float) (forward * k);
        moveStrafing = (float) (strafe * k);
    }

    private static int key(double along) { return along > 0.38 ? 1 : along < -0.38 ? -1 : 0; }

    /** Which way to step out of the path of your arrow, once it has had time to see it. 0 when none is coming. */
    private int arrowComing() {
        for (Object o : worldObj.getEntitiesWithinAABB(EntityArrow.class, getEntityBoundingBox().expand(40, 12, 40))) {
            EntityArrow a = (EntityArrow) o;
            double speed = Math.hypot(a.motionX, a.motionZ);
            if ((a.shootingEntity != target && (match == null || !match.enemies(this, a.shootingEntity))) || a.ticksExisted <= delay() || speed < 0.5) continue;
            double x = posX - a.posX, z = posZ - a.posZ, along = (x * a.motionX + z * a.motionZ) / speed;
            double side = (x * a.motionZ - z * a.motionX) / speed; // how far beside its path the bot stands
            if (along < 0 || Math.abs(side) > 1.2) continue;
            double yaw = Math.toRadians(rotationYaw), left = Math.cos(yaw) * a.motionZ - Math.sin(yaw) * a.motionX;
            return left * (side >= 0 ? 1 : -1) >= 0 ? 1 : -1;
        }
        return 0;
    }

    // ---- choosing what to do ----

    /** Looks at the situation about once a second, or when it changes, and asks its brain what has worked. */
    private void decide(Vec3 at, double dx, double dz, double dist, boolean sees) {
        tacticTicks++;
        if (bowTicks > 0 || rodTicks > 0 || digging != null) return; // in the middle of something
        ranged = find(ItemBow.class) >= 0 && inventory.hasItem(net.minecraft.init.Items.arrow) && Gear.damage(inventory.getStackInSlot(weapon())) < 3;
        if (ranged) { // a bow duel: nothing to choose, running in to punch only loses
            if (scene != null) brain.newRound();
            scene = null;
            spot = null;
            if (sees) tactic = Brain.Tactic.BOW;
            else if (tactic == Brain.Tactic.BOW || tacticTicks >= 40) {
                tactic = rand.nextInt(3) == 0 && !trapped && climbing == 0 ? Brain.Tactic.FLANK : Brain.Tactic.RUSH; // goes looking for you
                flank = null;
                flankSide = rand.nextBoolean() ? 1 : -1;
                tacticTicks = 0;
            }
            return;
        }
        int d = dist < 3.5 ? Brain.CLOSE : dist < 8 ? Brain.MID : dist < 16 ? Brain.FAR : Brain.DISTANT;
        double up = at.yCoord - posY;
        int height = target.onGround && onGround || scene == null ? up > 0.8 ? Brain.HIGHER : up < -0.8 ? Brain.LOWER : Brain.LEVEL : scene.height;
        boolean[] can = new boolean[Brain.Tactic.values().length];
        Brain.Scene now = new Brain.Scene(match == null ? 0 : match.kit.ordinal(), d, foes.getFirst(), height, sees, roundTicks < 80, skill.items, can);
        if (scene != null && tacticTicks < 20 && (tacticTicks < 6 || now.same(scene))) return;
        int bow = find(ItemBow.class);
        boolean armed = bow >= 0 && inventory.hasItem(net.minecraft.init.Items.arrow), wall = !sees || wallAhead(dx / Math.max(0.01, dist), dz / Math.max(0.01, dist), dist);
        Vec3 low = standing(at, -1), high = standing(at, 1);
        for (Brain.Tactic t : Brain.Tactic.values()) {
            boolean ok = true;
            switch (t) {
                case RUSH: case DODGE: ok = !sealed || !(armed && sees); break; // no way out: all it can do is shoot back
                case HOLD: ok = !trapped && (up < 1.2 || ticksExisted - lastFelt < 100); break; // does not keep waiting in a pit below you
                case ROD: ok = sees && rodCooldown == 0 && dist > 3 && dist < 10 && find(ItemFishingRod.class) >= 0; break;
                case BOW: ok = armed && sees && bowCooldown == 0 && (dist > 3 || trapped); break;
                case FLANK: ok = wall && !trapped; break;
                case OVER: ok = wall && dist > 2; break;
                case LOW: ok = low != null; break;
                case HIGH: ok = high != null; break;
                default:
            }
            can[t.ordinal()] = ok;
        }
        scene = now;
        tactic = brain.next(now, skill.guess, rand);
        tacticTicks = 0;
        spot = tactic == Brain.Tactic.LOW ? low : tactic == Brain.Tactic.HIGH ? high : null;
        flank = null;
        if (tactic == Brain.Tactic.FLANK) flankSide = rand.nextDouble() * 2 - 1 < brain.memory.sides ? 1 : -1;
        if (tactic == Brain.Tactic.LOW) Coach.note(this, "stays lower, as it can then reach the other one's feet first");
        if (tactic == Brain.Tactic.FLANK) Coach.note(this, "goes around instead of walking into the first hit");
    }

    /** It hit or got hit. */
    void feel(double r) {
        lastFelt = ticksExisted;
        if (ranged) return;
        brain.feel(r);
        if (tactic == Brain.Tactic.FLANK) brain.memory.sides = MathHelper.clamp_double(brain.memory.sides + flankSide * Math.signum(r) * 0.2, -0.8, 0.8);
    }

    void roundOver(boolean won) { if (ranged) brain.newRound(); else brain.roundOver(won, skill.guess); }

    private int floor(double x, double z, double y) {
        BlockPos p = new BlockPos(x, y + 1.01, z);
        for (int i = 0; i < 4; i++, p = p.down()) if (solid(p.down())) return solid(p) || solid(p.up()) ? Integer.MIN_VALUE : p.getY();
        return Integer.MIN_VALUE;
    }

    /**
     * A place near you that is one lower (-1) or higher (1) than where you stand, or for lower also a place from which
     * its hits would knock you up onto a ledge behind you. Null if the ground has neither.
     */
    private Vec3 standing(Vec3 at, int way) {
        Vec3 best = null;
        double top = 0;
        int theirs = floor(at.xCoord, at.zCoord, at.yCoord);
        if (theirs == Integer.MIN_VALUE || getDistance(at.xCoord, at.yCoord, at.zCoord) > 8) return null;
        for (int i = 0; i < 12; i++) {
            double x = Math.cos(i * Math.PI / 6), z = Math.sin(i * Math.PI / 6);
            double sx = at.xCoord + x * 2.6, sz = at.zCoord + z * 2.6;
            int mine = floor(sx, sz, at.yCoord);
            if (mine == Integer.MIN_VALUE || mine > posY + 1.3 || mine < posY - 3) continue;
            double score = 0;
            if ((mine - theirs) * way > 0 && Math.abs(mine - theirs) <= 2) score = 1;
            else if (way < 0 && mine == theirs && floor(at.xCoord - x * 1.6, at.zCoord - z * 1.6, at.yCoord) == theirs + 1) score = 0.8;
            if (score == 0) continue;
            score -= Math.hypot(sx - posX, sz - posZ) * 0.05;
            if (score > top) { top = score; best = new Vec3(sx, mine, sz); }
        }
        return best;
    }

    /** Comes at you from the side of whatever is between you. */
    private boolean goAround(Vec3 at) {
        double dx = at.xCoord - posX, dz = at.zCoord - posZ, dist = Math.max(0.01, Math.hypot(dx, dz));
        if (dist < 3) return false;
        if (flank == null) {
            if (!onGround) return false;
            BlockPos to = new BlockPos(at.xCoord - dz / dist * 3 * flankSide, at.yCoord + 0.01, at.zCoord + dx / dist * 3 * flankSide);
            flank = way(to, null);
            if (flank == null) return false;
        }
        wtapTicks = 0;
        return follow(flank);
    }

    // ---- for its hands ----

    Skill skill() { return skill; }
    float healthSeen() { return healthSeen.isEmpty() ? getHealth() : healthSeen.getFirst(); }
    Vec3 speedSeen() { return speeds.getFirst(); }
    boolean drawing() { return foes.getFirst() == Brain.DRAWING; }
    boolean stuck() { return trapped; }
    /** A moment when its hands are free: it just knocked you back, or you are eating, drawing, stuck or standing still. */
    boolean opening(double dist) {
        Vec3 v = speeds.getFirst();
        return ticksExisted - lastHit < 5 || usingSeen || dist > 3.3 && speeds.size() > delay() && Math.hypot(v.xCoord, v.zCoord) < 0.05;
    }
    /** Not in the middle of a shot, a cast or a block. */
    boolean idle() { return bowTicks == 0 && rodTicks == 0 && digging == null && bridgeTicks == 0; }
    /** Its pearl landed: it is there now, for the usual 2.5 hearts. */
    void pearl(double x, double y, double z) {
        setPosition(x, y, z);
        own = null;
        motionX = motionY = motionZ = 0;
        fallDistance = 0;
        free();
        attackEntityFrom(DamageSource.fall, 5);
    }
    /** Its inventory is open for a moment. */
    void busy() { busyTicks = skill.reaction * 3 / 50; }
    boolean gap(Vec3 at) {
        double dx = at.xCoord - posX, dz = at.zCoord - posZ, len = Math.max(0.01, Math.hypot(dx, dz));
        return onGround && !ground(posX + dx / len * 0.9, posZ + dz / len * 0.9);
    }

    /** Right-clicks a block with what is in this slot, by the game's own rules. */
    boolean place(int slot, BlockPos on, EnumFacing side, MovingObjectPosition hit) {
        ItemStack stack = getHeldItem();
        Events.spawner = this;
        boolean done;
        try {
            done = theItemInWorldManager.activateBlockOrUseItem(this, worldObj, stack, on, side, (float) (hit.hitVec.xCoord - on.getX()),
                (float) (hit.hitVec.yCoord - on.getY()), (float) (hit.hitVec.zCoord - on.getZ()));
        } finally { Events.spawner = null; }
        placeCooldown = 4; // as fast as holding right-click
        if (done) swingItem();
        if (stack != null && stack.stackSize <= 0 && inventory.getStackInSlot(slot) == stack) inventory.setInventorySlotContents(slot, null);
        return done;
    }

    boolean ground(double x, double z) {
        BlockPos p = new BlockPos(x, posY + 0.5, z);
        for (int i = 0; i < 5; i++)
            if (worldObj.getBlockState(p.down(i)).getBlock().getMaterial().blocksMovement()) return true;
        return false;
    }

    /**
     * Bridges the way a player has to: facing backwards, sneaking to the edge, and placing against the side of
     * the block it stands on, only once its crosshair is really on that side.
     */
    private boolean bridge(double dx, double dz, double dist) {
        int slot = blocks(true);
        double len = Math.max(0.01, dist);
        boolean gap = onGround && !ground(posX + dx / len * 0.9, posZ + dz / len * 0.9);
        if (slot < 0 || dist <= 3 || (bridgeTicks == 0 && !gap)) { bridgeTicks = 0; return false; }
        double left = bridgeWay.getAxis() == EnumFacing.Axis.X ? dx * bridgeWay.getFrontOffsetX() : dz * bridgeWay.getFrontOffsetZ();
        if (bridgeTicks == 0 || left < 0.5)
            bridgeWay = Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? EnumFacing.EAST : EnumFacing.WEST) : (dz > 0 ? EnumFacing.SOUTH : EnumFacing.NORTH);
        int fx = bridgeWay.getFrontOffsetX(), fz = bridgeWay.getFrontOffsetZ();
        double margin = 0.6 - 0.35 * skill.guess; // better players sneak later, right at the edge
        boolean edge = !ground(posX + fx * margin, posZ + fz * margin);
        if (edge) bridgeTicks = 10; else if (bridgeTicks > 0 && --bridgeTicks == 0) return false;

        setSprinting(false);
        setSneaking(edge);
        boolean ready = hold(slot);
        BlockPos on = new BlockPos(posX, posY - 0.5, posZ);
        if (!solid(on)) on = on.offset(bridgeWay.getOpposite());
        if (!solid(on)) { // standing over the side: use the bridge next to it
            EnumFacing side = bridgeWay.rotateY();
            if (solid(on.offset(side))) on = on.offset(side);
            else if (solid(on.offset(side.getOpposite()))) on = on.offset(side.getOpposite());
        }

        Vec3 eye = eyes();
        double tx = on.getX() + 0.5 + fx * 0.5 - eye.xCoord, tz = on.getZ() + 0.5 + fz * 0.5 - eye.zCoord;
        double flat = Math.max(0.05, Math.abs(fx != 0 ? tx : tz));
        float yaw = (float) Math.toDegrees(Math.atan2(fx, -fz));
        float pitch = MathHelper.clamp_float((float) Math.toDegrees(Math.atan2(eye.yCoord - (on.getY() + 0.6), flat)), 60, 88);
        turn(yaw, pitch, false);
        if (Math.abs(MathHelper.wrapAngleTo180_float(yaw - rotationYaw)) < 25) {
            moveForward = isSneaking() ? -0.3f : -1;
            // step sideways to stay on the middle of the bridge
            double off = fx != 0 ? on.getZ() + 0.5 - posZ : on.getX() + 0.5 - posX;
            double leftward = fx != 0 ? Math.sin(Math.toRadians(rotationYaw)) : Math.cos(Math.toRadians(rotationYaw));
            if (Math.abs(off) > 0.15) moveStrafing = (float) (Math.signum(off * leftward) * (isSneaking() ? 0.3 : 0.5));
        }
        if (!ready || placeCooldown > 0 || !solid(on)) return true;

        Vec3 look = getVectorForRotation(rotationPitch, rotationYaw);
        MovingObjectPosition hit = worldObj.rayTraceBlocks(eye, eye.addVector(look.xCoord * 4.5, look.yCoord * 4.5, look.zCoord * 4.5), false, false, true);
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK || !hit.getBlockPos().equals(on) || hit.sideHit != bridgeWay) return true;
        ItemStack stack = getHeldItem();
        if (theItemInWorldManager.activateBlockOrUseItem(this, worldObj, stack, on, bridgeWay, (float) (hit.hitVec.xCoord - on.getX()),
                (float) (hit.hitVec.yCoord - on.getY()), (float) (hit.hitVec.zCoord - on.getZ()))) {
            swingItem();
            placeCooldown = skill.placeDelay;
            Coach.note(this, "bridges backwards and only sneaks at the edge");
        }
        if (stack.stackSize <= 0) inventory.setInventorySlotContents(slot, null);
        return true;
    }

    // ---- getting out of holes ----

    private void free() {
        walled = trapped = sealed = false;
        walledTicks = routeCheck = 0;
        route = null;
        digWay = null;
        stopDigging();
    }

    private void stopDigging() {
        if (digging != null) showDigging(-1);
        digging = null;
        dug = 0;
    }

    private void showDigging(int stage) {
        viewer.playerNetServerHandler.sendPacket(new S25PacketBlockBreakAnim(getEntityId(), digging, stage));
    }

    /** With a wall in the way it walks around if it can, else pillars up if it has blocks, else digs steps. All at player speed. */
    private boolean escape(Vec3 at, double dx, double dz, double dist, boolean sees) {
        double up = Math.max(0, Math.max(at.yCoord - (posY + getEyeHeight()), posY + getEyeHeight() - (at.yCoord + 1.8)));
        if (isInWater() || isInLava() || (sees && Math.hypot(Math.max(0, dist - 0.4), up) < skill.reach && !(trapped && at.yCoord > posY + 1.2))) { free(); return false; }
        if (onGround && --routeCheck <= 0) {
            routeCheck = 10;
            boolean above = at.yCoord > posY + 1.2 && dist < 8 && (target.onGround || trapped); // still too low, even with the next block gone
            walled = above || wallAhead(dx / Math.max(0.01, dist), dz / Math.max(0.01, dist), dist);
            boolean edge = !walled && blocks(true) < 0 && !ground(posX + dx / Math.max(0.01, dist) * 0.9, posZ + dz / Math.max(0.01, dist) * 0.9); // a drop between it and you
            route = walled || edge ? path() : null;
            trapped = walled && route == null;
            walled |= edge && route != null;
        }
        if (!walled || (tactic == Brain.Tactic.HOLD && !trapped)) { if (!walled) free(); return false; }
        if (++walledTicks < 8 + 2 * delay()) return false; // it has to notice first
        wtapTicks = rodTicks = 0;
        setSprinting(false);
        if (route != null && tactic != Brain.Tactic.OVER) return follow(route);
        BlockPos feet = new BlockPos(posX, posY + 0.01, posZ);
        int slot = blocks(false);
        if (slot >= 0 && at.yCoord > posY + 0.5 && !solid(feet.up(2))) { pillar(slot); return true; }
        if ((at.yCoord > posY + 0.5 || isOnLadder()) && hands.climb(feet)) return true;
        dig(feet, dx, dz);
        sealed = digWay == null;
        if (sealed) { // no way out: be hard to hit
            aim(at.xCoord, at.yCoord + 1, at.zCoord, true);
            if (--strafeTicks <= 0) { strafeTicks = 6 + rand.nextInt(10); strafeDir = -strafeDir; if (strafeDir == 0) strafeDir = 1; }
            moveStrafing = strafeDir;
            if (!sees && find(ItemBow.class) >= 0) moveForward = -1; // back to where it has a shot
        }
        return true;
    }

    /** Is there a wall of 2 or more between it and you, with floor all the way up to it? */
    private boolean wallAhead(double x, double z, double dist) {
        for (double s = 0.4; s < Math.min(dist + 0.5, 8); s += 0.3) {
            BlockPos p = new BlockPos(posX + x * s, posY + 0.01, posZ + z * s);
            if (solid(p.up())) return true;
            if (!ground(posX + x * s, posZ + z * s)) return false;
        }
        return false;
    }

    /** A walkable way to you, or null. The game's own path finding, the one mobs use. */
    private PathEntity path() {
        PathEntity p = way(null, target);
        if (p == null) return null;
        PathPoint end = p.getFinalPathPoint();
        return Math.abs(end.xCoord + 0.5 - target.posX) <= 2 && Math.abs(end.zCoord + 0.5 - target.posZ) <= 2 && Math.abs(end.yCoord - target.posY) <= 2 ? p : null;
    }

    private PathEntity way(BlockPos to, EntityPlayerMP who) {
        float range = Math.min(48, getDistanceToEntity(target) + 12);
        BlockPos here = new BlockPos(this);
        int r = (int) range + 8;
        PathFinder finder = new PathFinder(new WalkNodeProcessor());
        ChunkCache land = new ChunkCache(worldObj, here.add(-r, -r, -r), here.add(r, r, r), 0);
        return who != null ? finder.createEntityPathTo(land, this, who, range) : finder.createEntityPathTo(land, this, to, range);
    }

    private boolean follow(PathEntity route) {
        while (route.getCurrentPathIndex() < route.getCurrentPathLength()) {
            PathPoint p = route.getPathPointFromIndex(route.getCurrentPathIndex());
            if (Math.hypot(p.xCoord + 0.5 - posX, p.zCoord + 0.5 - posZ) > 0.4 || p.yCoord > posY + 0.6) {
                walk(p.xCoord + 0.5, p.zCoord + 0.5, p.yCoord > posY + 0.6);
                return true;
            }
            route.incrementPathIndex();
        }
        routeCheck = 0;
        return false;
    }

    /** Looks where it goes, as you do. */
    void walk(double x, double z, boolean up) {
        float yaw = (float) Math.toDegrees(Math.atan2(posX - x, z - posZ));
        turn(yaw, 10, false);
        if (Math.abs(MathHelper.wrapAngleTo180_float(yaw - rotationYaw)) > 30) return;
        moveForward = 1;
        if (onGround && up && Math.hypot(x - posX, z - posZ) < 1.3) isJumping = true;
    }

    /** Jumps and places a block under its feet at the top of the jump. */
    private void pillar(int slot) {
        stopDigging();
        boolean ready = hold(slot);
        turn(rotationYaw, 88, false);
        setSneaking(!onGround); // or it would open the chest or furnace it stands on
        if (!ready || rotationPitch < 75) return;
        if (onGround) { isJumping = placeCooldown == 0; return; }
        MovingObjectPosition hit = looking();
        if (hit == null || hit.sideHit != EnumFacing.UP) return;
        BlockPos on = hit.getBlockPos(); // whichever block it looks down at, as it may stand across two
        if (placeCooldown > 0 || posY < on.getY() + 2) return;
        ItemStack stack = getHeldItem();
        if (theItemInWorldManager.activateBlockOrUseItem(this, worldObj, stack, on, EnumFacing.UP, 0.5f, 1, 0.5f)) {
            swingItem();
            placeCooldown = skill.placeDelay;
            routeCheck = 0;
            Coach.note(this, "jumped and placed blocks under itself to get out of the hole");
        }
        if (stack.stackSize <= 0) inventory.setInventorySlotContents(slot, null);
    }

    MovingObjectPosition looking() {
        Vec3 eye = eyes(), look = getVectorForRotation(rotationPitch, rotationYaw);
        MovingObjectPosition hit = worldObj.rayTraceBlocks(eye, eye.addVector(look.xCoord * 4.5, look.yCoord * 4.5, look.zCoord * 4.5), false, false, true);
        return hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK ? null : hit;
    }

    /** What has to go before it can step up that way. */
    private BlockPos[] inTheWay(BlockPos feet, EnumFacing way) {
        BlockPos front = feet.offset(way);
        return solid(front) ? new BlockPos[]{front.up(), feet.up(2), front.up(2)} : new BlockPos[]{front.up()};
    }

    /** Digs steps up through the easiest side, sticking to the side it started on. */
    private void dig(BlockPos feet, double dx, double dz) {
        if (digWay != null && !(digTime(feet, digWay) < 600)) digWay = null;
        if (digWay == null) {
            double best = 600;
            for (EnumFacing way : EnumFacing.Plane.HORIZONTAL) {
                double toward = way.getFrontOffsetX() * dx + way.getFrontOffsetZ() * dz;
                double time = digTime(feet, way) + (toward > 0 ? 0 : 15);
                if (time < best) { best = time; digWay = way; }
            }
            if (digWay == null) return;
        }
        BlockPos next = null;
        for (BlockPos p : inTheWay(feet, digWay)) if (solid(p)) { next = p; break; }
        if (next != null && onGround) { mine(feet, next); return; }
        stopDigging();
        BlockPos front = feet.offset(digWay);
        walk(front.getX() + 0.5, front.getZ() + 0.5, solid(front));
        routeCheck = Math.min(routeCheck, 3);
    }

    private double digTime(BlockPos feet, EnumFacing way) {
        double ticks = 0;
        for (BlockPos p : inTheWay(feet, way)) if (solid(p)) {
            if (worldObj.getTileEntity(p) != null) return Double.MAX_VALUE; // leaves chests and the like alone
            ticks += 1 / Math.max(1e-6, speed(p, tool(p)));
        }
        return ticks;
    }

    /** How much of the block one tick of digging takes, by the game's own rules. Unbreakable blocks give 0. */
    private float speed(BlockPos p, int slot) {
        ItemStack now = getHeldItem();
        inventory.mainInventory[inventory.currentItem] = inventory.mainInventory[slot];
        float f = worldObj.getBlockState(p).getBlock().getPlayerRelativeBlockHardness(this, worldObj, p);
        inventory.mainInventory[inventory.currentItem] = now;
        return f;
    }

    private int tool(BlockPos p) {
        int best = inventory.currentItem;
        for (int i = 0; i < 36; i++) if (speed(p, i) > speed(p, best) * (i < 9 ? 1 : 1.5)) best = i;
        return best;
    }

    private void mine(BlockPos feet, BlockPos want) {
        int tool = tool(want);
        if (tool > 8) { stopDigging(); hands.fetch(tool); return; }
        boolean ready = hold(tool);
        aim(want.getX() + 0.5, want.getY() + 0.5, want.getZ() + 0.5, false);
        if (digWait > 0) { digWait--; return; }
        MovingObjectPosition hit = looking();
        if (!ready || hit == null) return;
        BlockPos p = hit.getBlockPos(); // it can only dig what its crosshair is on
        boolean useful = false;
        for (BlockPos b : inTheWay(feet, digWay)) useful |= b.equals(p);
        if (useful) chip(p, "digs steps to get out of the hole");
    }

    /** Cuts itself free. */
    void cut(BlockPos web) {
        boolean ready = hold(tool(web) > 8 ? weapon() : tool(web));
        aim(web.getX() + 0.5, web.getY() + 0.5, web.getZ() + 0.5, false);
        MovingObjectPosition hit = looking();
        if (ready && hit != null && hit.getBlockPos().equals(web)) chip(web, "cuts itself out of the cobweb");
    }

    /** One tick of digging. */
    private void chip(BlockPos p, String note) {
        if (!p.equals(digging) || ticksExisted - lastDig > 2) { stopDigging(); digging = p; }
        lastDig = ticksExisted;
        if (ticksExisted % 5 == 0) swingItem();
        dug += speed(p, inventory.currentItem);
        showDigging(Math.min(9, (int) (dug * 10)));
        if (dug < 1) return;
        IBlockState was = worldObj.getBlockState(p);
        stopDigging();
        digWait = 5; // the pause every player has between blocks
        if (match != null) match.dug(p, was);
        worldObj.destroyBlock(p, false);
        Coach.note(this, note);
    }

    private boolean solid(BlockPos p) { return worldObj.getBlockState(p).getBlock().getMaterial().blocksMovement(); }

    Vec3 eyes() { return new Vec3(posX, posY + getEyeHeight(), posZ); }

    // ---- fighting ----

    private void click() {
        stats.swings++;
        clickTimes.addLast(ticksExisted);
    }

    /** Clicks in the last second. */
    int cpsNow() { return cps; }
    private volatile int cps; // counted once a tick, as the screen reads it from another thread

    private void fight(boolean sees, double dist) {
        if (blockTicks > 0 && --blockTicks == 0) clearItemInUse();
        if (dist > 5 || !sees || heldTicks < 1) { clicks = 0; return; }
        clicking = true;
        clicks += settings.cps(tired, skill.cps) / 20.0 * (0.7 + rand.nextDouble() * 0.6);
        if (clicks < 1) return;
        clicks--;
        if (clicks >= 1) { clicks--; click(); } // two clicks in one tick count once for the game
        clicks = Math.min(clicks, 1);
        if (isUsingItem()) { clearItemInUse(); blockTicks = 0; }
        swingItem();
        click();
        if (!onTarget()) return;

        boolean lands = target.hurtResistantTime <= target.maxHurtResistantTime / 2;
        setSprinting(freshSprint);
        attackTargetEntityWithCurrentItem(target);
        if (!lands) return;
        lastHit = ticksExisted;
        if (freshSprint) {
            stats.sprintHits++;
            // a sprint hit uses up the extra knockback until sprint is reset, same as for a player
            freshSprint = false;
            if (chance(skill.wtap)) { wtapTicks = 2; Coach.note(this, "let go of W for a moment after the hit, so the next one knocks back more"); }
            else if (chance(0.25)) wtapTicks = 5;
        } else if (wtapTicks == 0) wtapTicks = chance(skill.wtap) ? 2 : 6;
        if (getHeldItem() != null && getHeldItem().getItem() instanceof ItemSword && chance(skill.blockHit)) {
            use();
            blockTicks = 2;
        }
    }

    /**
     * The same check your own game makes: the crosshair has to be on the hitbox, at most 3 blocks from the eyes,
     * with no block in between. With ping, the hitbox is where the bot still sees you, as for a laggy player.
     */
    private boolean onTarget() {
        Vec3 eye = eyes(), at = hitboxes.getFirst();
        Vec3 look = getVectorForRotation(rotationPitch, rotationYaw);
        Vec3 end = eye.addVector(look.xCoord * skill.reach, look.yCoord * skill.reach, look.zCoord * skill.reach);
        AxisAlignedBB box = target.getEntityBoundingBox()
            .offset(at.xCoord - target.posX, at.yCoord - target.posY, at.zCoord - target.posZ).expand(0.1, 0.1, 0.1);
        if (box.isVecInside(eye)) return true;
        MovingObjectPosition hit = box.calculateIntercept(eye, end);
        if (hit != null && match != null) for (EntityPlayerMP p : match.fighters()) { // someone else in front takes the click
            if (p == this || p == target || match.isOut(p)) continue;
            MovingObjectPosition first = p.getEntityBoundingBox().expand(0.1, 0.1, 0.1).calculateIntercept(eye, end);
            if (first != null && first.hitVec.squareDistanceTo(eye) < hit.hitVec.squareDistanceTo(eye)) return false;
        }
        return hit != null && worldObj.rayTraceBlocks(eye, hit.hitVec, false, false, false) == null;
    }

    void aim(double x, double y, double z, boolean noisy) {
        double dx = x - posX, dy = y - (posY + getEyeHeight()), dz = z - posZ;
        double flat = Math.sqrt(dx * dx + dz * dz);
        turn((float) Math.toDegrees(Math.atan2(-dx, dz)), (float) -Math.toDegrees(Math.atan2(dy, flat)), noisy);
    }

    void turn(float yaw, float pitch, boolean noisy) {
        if (!newFrame) return; // mouse movement only counts once per frame
        errYaw = errYaw * 0.9 + rand.nextGaussian() * skill.aimError * 0.44;
        errPitch = errPitch * 0.9 + rand.nextGaussian() * skill.aimError * 0.22;
        if (noisy) { yaw += errYaw; pitch += errPitch; }
        float most = (float) skill.flick; // no instant snaps
        rotationYaw += MathHelper.clamp_float(MathHelper.wrapAngleTo180_float(yaw - rotationYaw) * (float) skill.turn, -most, most);
        rotationPitch += MathHelper.clamp_float((pitch - rotationPitch) * (float) skill.turn, -most, most);
        rotationPitch = MathHelper.clamp_float(rotationPitch, -90, 90);
        rotationYawHead = rotationYaw;
    }

    // ---- items ----

    void use() {
        ItemStack s = getHeldItem();
        if (s == null) return;
        theItemInWorldManager.tryUseItem(this, worldObj, s);
        if (s.stackSize <= 0 && getHeldItem() == s) inventory.setInventorySlotContents(inventory.currentItem, null);
    }

    private int find(Class<? extends Item> type) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = inventory.getStackInSlot(i);
            if (s != null && type.isInstance(s.getItem())) return i;
        }
        return -1;
    }

    /** Whole blocks in its hotbar. Sand and gravel can't be bridged with. */
    private int blocks(boolean bridge) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = inventory.getStackInSlot(i);
            if (Gear.use(s, worldObj) == Gear.Use.BLOCK && !(bridge && Gear.falls(s))) return i;
        }
        return -1;
    }

    /** Whatever hits hardest. */
    int weapon() {
        int best = 0;
        for (int i = 1; i < 9; i++) if (Gear.damage(inventory.getStackInSlot(i)) > Gear.damage(inventory.getStackInSlot(best))) best = i;
        return best;
    }

    void retreat(Vec3 at, double dist) {
        aim(at.xCoord, at.yCoord + 1.4, at.zCoord, true);
        double yaw = Math.toRadians(rotationYaw);
        boolean safe = ground(posX + Math.sin(yaw) * 0.9, posZ - Math.cos(yaw) * 0.9);
        setSprinting(false);
        setSneaking(false);
        moveForward = safe && dist < 8 ? -0.2f : 0;
        moveStrafing = 0;
    }

    private boolean shoot(Vec3 at, double dist, boolean sees) {
        int bow = find(ItemBow.class);
        if (climbing > 0) climbing--;
        if (!ranged || onGround && at.yCoord <= posY + 0.8) climbing = 0;
        else if (onGround && wallsAround() >= (climbing > 0 ? 3 : 4)) climbing = 30; // long enough for the last step up
        if (climbing > 0 && !sealed && bowTicks == 0) return false; // getting out comes first, unless there is no way out
        if (ranged && bowCooldown > 5) bowCooldown = 5;
        if (ranged && sees && bowTicks == 0 && bowCooldown > 0 && digging == null) {
            hold(bow);
            aim(at.xCoord, at.yCoord + 1.4, at.zCoord, true);
            keepAway(dist, 1);
            return true;
        }
        if (bowTicks == 0) {
            if (bow < 0 || bowCooldown > 0 || !sees || !inventory.hasItem(net.minecraft.init.Items.arrow)) return false;
            if (digging != null || tactic != Brain.Tactic.BOW) return false;
            if (!hold(bow)) return true;
            use();
            if (!isUsingItem()) { bowCooldown = 20; tactic = Brain.Tactic.RUSH; return false; }
        }
        bowTicks++;
        // lead you by the time the arrow needs, as well as its own reaction can tell
        Vec3 v = speeds.getFirst();
        double flight = dist / 2.7, vx = v.xCoord * skill.guess, vz = v.zCoord * skill.guess;
        double tx = at.xCoord + vx * flight - posX, tz = at.zCoord + vz * flight - posZ;
        turn((float) Math.toDegrees(Math.atan2(-tx, tz)),
             arrowPitch(Math.sqrt(tx * tx + tz * tz), at.yCoord + 1.0 - (posY + getEyeHeight() - 0.1)), true);
        keepAway(ranged ? dist : 10, 0.2);
        if (bowTicks >= 22 || (!ranged && !trapped && dist < 3.2)) {
            stopUsingItem();
            bowTicks = 0;
            bowCooldown = 5;
            tacticTicks = 100; // think again
        }
        return true;
    }

    /** Steps sideways to be hard to hit, and out of the way of your arrows. Backs off when you are close, comes nearer when you are far. */
    private void keepAway(double dist, double speed) {
        int dodge = arrowComing();
        if (dodge != 0) { strafeDir = dodge; strafeTicks = 6; }
        else if (--strafeTicks <= 0) {
            strafeTicks = 10 + rand.nextInt(15);
            strafeDir = chance(0.5 + skill.strafe / 2) ? rand.nextBoolean() ? 1 : -1 : 0;
        }
        double yaw = Math.toRadians(rotationYaw), fx = -Math.sin(yaw), fz = Math.cos(yaw), sx = Math.cos(yaw), sz = Math.sin(yaw);
        int forward = dist < 7 ? -1 : dist > 28 ? 1 : 0;
        if (!clear(fx * forward, fz * forward)) forward = 0;
        if (!clear(sx * strafeDir, sz * strafeDir)) {
            strafeDir = -strafeDir;
            if (!clear(sx * strafeDir, sz * strafeDir)) strafeDir = 0;
        }
        setSprinting(forward > 0 && speed == 1 && getFoodStats().getFoodLevel() > 6);
        moveForward = (float) (forward * speed);
        moveStrafing = (float) (strafeDir * speed);
        if (isInWater() || isInLava() || forward > 0 && isCollidedHorizontally && onGround) isJumping = true;
    }

    /** On how many of the 4 sides there is a wall it cannot jump. On all of them, it is in a hole. */
    private int wallsAround() {
        return (wallAhead(1, 0, 2) ? 1 : 0) + (wallAhead(-1, 0, 2) ? 1 : 0) + (wallAhead(0, 1, 2) ? 1 : 0) + (wallAhead(0, -1, 2) ? 1 : 0);
    }

    /** Nothing to burn in and no hole or drop there. */
    private boolean clear(double x, double z) {
        BlockPos p = new BlockPos(posX + x * 1.2, posY - 0.5, posZ + z * 1.2);
        return (solid(p) || solid(p.down()) || solid(p.up())) && !hands.danger(posX + x * 0.9, posZ + z * 0.9);
    }

    /** Finds the angle a fully drawn arrow needs, by trying its flight. */
    private static float arrowPitch(double dist, double height) {
        if (height > dist * 0.8) return (float) -Math.toDegrees(Math.atan2(height, dist)); // steeply up and close: straight at you
        double lo = -20, hi = 45;
        for (int n = 0; n < 16; n++) {
            double mid = (lo + hi) / 2, a = Math.toRadians(mid);
            double x = 0, y = 0, vx = 3 * Math.cos(a), vy = 3 * Math.sin(a);
            for (int t = 0; t < 100 && x < dist; t++) { x += vx; y += vy; vx *= 0.99; vy = vy * 0.99 - 0.05; }
            if (y < height) lo = mid; else hi = mid;
        }
        return (float) -(lo + hi) / 2;
    }

    /** The world only sends the bot to the person who started the match, so nobody else on LAN can see it. */
    @Override public boolean isSpectatedByPlayer(EntityPlayerMP p) { return p == viewer; }

    @Override public boolean canCommandSenderUseCommand(int permission, String command) { return false; }
}
