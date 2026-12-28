package sparbot;

import com.mojang.authlib.GameProfile;
import java.util.ArrayDeque;
import java.util.List;
import java.util.UUID;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.*;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.server.management.ItemInWorldManager;
import net.minecraft.util.*;
import net.minecraft.world.WorldServer;
import net.minecraft.world.WorldSettings;

/** A real server-side player with no client behind it. It uses the same movement, hit and item code as you. */
public class SparBot extends EntityPlayerMP {
    final EntityPlayerMP viewer;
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
    private int strafeDir = 1, strafeTicks, wtapTicks, blockTicks, rodTicks, rodCooldown, bowTicks, bowCooldown, potCooldown, placeCooldown, busyTicks, bridgeTicks;
    private EnumFacing bridgeWay = EnumFacing.NORTH;
    private int heldTicks;
    private final ArrayDeque<Float> healthSeen = new ArrayDeque<Float>();
    private boolean eating, freshSprint = true, jumpReset;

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
        wtapTicks = blockTicks = rodTicks = bowTicks = potCooldown = busyTicks = bridgeTicks = 0;
        rodCooldown = 20; bowCooldown = 20;
        eating = jumpReset = false;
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
        moveForward = moveStrafing = 0;
        isJumping = false;
        setSneaking(false);
        if (active && target.isEntityAlive() && target.worldObj == worldObj) think();
        else setSprinting(false);
        tired = clicking ? tired + 1 : Math.max(0, tired - 2);
        double x = posX, y = posY, z = posZ;
        onUpdateEntity();
        own = new double[]{motionX, motionY, motionZ};
        addMovementStat(posX - x, posY - y, posZ - z); // running and jumping make it hungry, like you
        handleFalling(posY - y, onGround);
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
        if (potCooldown > 0) potCooldown--;
        if (placeCooldown > 0) placeCooldown--;

        if (busyTicks > 0) { busyTicks--; setSprinting(false); return; } // inventory open: it can't move or hit
        if (heal(at, dist)) return;
        if (shoot(at, dist, sees)) return;

        if (bridge(dx, dz, dist)) return;

        int sword = weapon();
        if (rodTicks > 0) {
            if (--rodTicks == 7) {
                use();
                Coach.note(this, "used the rod to stop the other one's run-up, then goes in");
            }
        } else hold(sword);

        aim(at.xCoord, at.yCoord + Math.min(target.getEyeHeight(), Math.max(0.4, posY + getEyeHeight() - at.yCoord)), at.zCoord, true);

        if (rodTicks == 0 && sees && rodCooldown == 0 && dist > 3.8 && dist < 7) {
            rodCooldown = 30;
            int rod = find(ItemFishingRod.class);
            if (rod >= 0 && chance(skill.items)) {
                hold(rod);
                rodTicks = 8 + skill.swap;
            }
        }

        move(dist, dx, dz);
        fight(sees, dist);
    }

    /** Ticks between you doing something and it reacting: its reaction time, its ping, and one frame to be drawn. */
    private int delay() { return (int) Math.round((skill.reaction + settings.ping + 1000.0 / settings.fps) / 50); }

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
    private boolean hold(int slot) {
        if (inventory.currentItem != slot) { inventory.currentItem = slot; heldTicks = 0; }
        return heldTicks >= skill.swap;
    }

    // ---- movement ----

    private void move(double dist, double dx, double dz) {
        double forward = 1, strafe = 0;
        if (wtapTicks > 0) {
            wtapTicks--;
            forward = 0;
            if (wtapTicks == 0) freshSprint = true;
        } else if (dist < 1.6) {
            forward = -1; // too close: make room so it can keep hitting first
        }
        if (--strafeTicks <= 0) {
            strafeTicks = 8 + rand.nextInt(18);
            strafeDir = rand.nextBoolean() ? 1 : -1;
            if (!chance(skill.strafe)) strafeDir = 0;
        }
        if (dist < 5) strafe = strafeDir;

        // the harder levels jump when hit, which cuts the knockback
        if (jumpReset) { isJumping = true; stats.jumpResets++; Coach.note(this, "jumped as it got hit, to take less knockback"); }
        if (isCollidedHorizontally && onGround && forward > 0) isJumping = true;
        if (isInWater() || isInLava()) isJumping = true;

        double len = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        // sprint jump to close distance, but only with enough floor ahead to land on
        boolean runway = true;
        for (int i = 1; i <= 5; i++) runway &= ground(posX + dx / len * i, posZ + dz / len * i);
        if (dist > 7 && onGround && forward > 0 && runway) isJumping = true;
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

        boolean slow = isUsingItem();
        setSprinting(forward > 0 && !slow && !isCollidedHorizontally && getFoodStats().getFoodLevel() > 6);
        double k = slow ? 0.2 : 1;
        moveForward = (float) (forward * k);
        moveStrafing = (float) (strafe * k);
    }

    private boolean ground(double x, double z) {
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
        int slot = blocks();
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

    private boolean solid(BlockPos p) { return worldObj.getBlockState(p).getBlock().getMaterial().blocksMovement(); }

    private Vec3 eyes() { return new Vec3(posX, posY + getEyeHeight(), posZ); }

    // ---- fighting ----

    private void click() {
        stats.swings++;
        clickTimes.addLast(ticksExisted);
        while (clickTimes.getFirst() <= ticksExisted - 20) clickTimes.removeFirst();
    }

    /** Clicks in the last second. */
    int cpsNow() {
        int n = 0;
        for (Integer t : clickTimes.toArray(new Integer[0])) if (t != null && t > ticksExisted - 20) n++;
        return n;
    }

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
        return hit != null && worldObj.rayTraceBlocks(eye, hit.hitVec, false, false, false) == null;
    }

    private void aim(double x, double y, double z, boolean noisy) {
        double dx = x - posX, dy = y - (posY + getEyeHeight()), dz = z - posZ;
        double flat = Math.sqrt(dx * dx + dz * dz);
        turn((float) Math.toDegrees(Math.atan2(-dx, dz)), (float) -Math.toDegrees(Math.atan2(dy, flat)), noisy);
    }

    private void turn(float yaw, float pitch, boolean noisy) {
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

    private void use() {
        ItemStack s = getHeldItem();
        if (s != null) theItemInWorldManager.tryUseItem(this, worldObj, s);
    }

    private int find(Class<? extends Item> type) {
        for (int i = 0; i < 9; i++) {
            ItemStack s = inventory.getStackInSlot(i);
            if (s != null && type.isInstance(s.getItem())) return i;
        }
        return -1;
    }

    private int blocks() {
        for (int i = 0; i < 9; i++) {
            ItemStack s = inventory.getStackInSlot(i);
            if (s != null && s.getItem() instanceof ItemBlock && Block.getBlockFromItem(s.getItem()).isFullCube()) return i;
        }
        return -1;
    }

    private int weapon() {
        int best = 0;
        double top = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack s = inventory.getStackInSlot(i);
            double d = 0;
            if (s != null) for (net.minecraft.entity.ai.attributes.AttributeModifier m :
                    s.getAttributeModifiers().get("generic.attackDamage")) d += m.getAmount();
            if (d > top) { top = d; best = i; }
        }
        return best;
    }

    private boolean isHealPot(ItemStack s) {
        if (s == null || !(s.getItem() instanceof ItemPotion) || !ItemPotion.isSplash(s.getMetadata())) return false;
        List<PotionEffect> effects = ((ItemPotion) s.getItem()).getEffects(s);
        if (effects != null) for (PotionEffect e : effects) if (e.getPotionID() == Potion.heal.id) return true;
        return false;
    }

    private boolean heal(Vec3 at, double dist) {
        if (eating) {
            if (isUsingItem()) { retreat(at, dist); return true; }
            eating = false;
        }
        if (healthSeen.getFirst() > getMaxHealth() * 0.45f || getHealth() > getMaxHealth() * 0.6f) return false;
        if (potCooldown == 0) {
            int slot = -1, spare = -1;
            for (int i = 0; i < 36; i++) if (isHealPot(inventory.getStackInSlot(i))) {
                if (i < 9) { if (slot < 0) slot = i; } else if (spare < 0) spare = i;
            }
            if (slot >= 0) {
                boolean ready = hold(slot);
                turn(rotationYaw, 88, false); // it has to look down first
                setSprinting(false);
                if (!ready || rotationPitch < 70) return true;
                use();
                potCooldown = skill.reaction * 3 / 50;
                Coach.note(this, "threw a health pot at its feet before getting too low");
                return true;
            }
            if (spare >= 0) { // refill the hotbar by hand, which takes time
                int put = 1;
                while (put < 8 && inventory.getStackInSlot(put) != null) put++;
                ItemStack old = inventory.getStackInSlot(put);
                inventory.setInventorySlotContents(put, inventory.getStackInSlot(spare));
                inventory.setInventorySlotContents(spare, old);
                busyTicks = skill.reaction * 3 / 50;
                Coach.note(this, "had to stop and refill pots, which is a free hit for the other one");
                return true;
            }
        }
        int apple = find(ItemAppleGold.class);
        if (apple < 0 || getAbsorptionAmount() > 0) return false;
        if (inventory.currentItem != apple && !chance(skill.items * 0.3)) return false;
        if (!hold(apple)) { retreat(at, dist); return true; }
        use();
        eating = isUsingItem();
        if (eating) Coach.note(this, "backed off to eat a golden apple");
        return eating;
    }

    private void retreat(Vec3 at, double dist) {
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
        boolean only = bow >= 0 && find(ItemSword.class) < 0;
        if (bowTicks == 0) {
            if (bow < 0 || bowCooldown > 0 || !sees || !inventory.hasItem(net.minecraft.init.Items.arrow)) return false;
            if (dist < (only ? 4 : 9)) return false;
            if (!only && inventory.currentItem != bow && !chance(skill.items * 0.1)) return false;
            if (!hold(bow)) return true;
            use();
            if (!isUsingItem()) { bowCooldown = 20; return false; }
        }
        bowTicks++;
        // lead you by the time the arrow needs, as well as its own reaction can tell
        Vec3 v = speeds.getFirst();
        double flight = dist / 2.7, vx = v.xCoord * skill.guess, vz = v.zCoord * skill.guess;
        double tx = at.xCoord + vx * flight - posX, tz = at.zCoord + vz * flight - posZ;
        turn((float) Math.toDegrees(Math.atan2(-tx, tz)),
             arrowPitch(Math.sqrt(tx * tx + tz * tz), at.yCoord + 1.0 - (posY + getEyeHeight() - 0.1)), true);
        if (--strafeTicks <= 0) { strafeTicks = 10 + rand.nextInt(15); strafeDir = rand.nextBoolean() ? 1 : -1; }
        double yaw = Math.toRadians(rotationYaw);
        if (ground(posX + Math.cos(yaw) * strafeDir, posZ + Math.sin(yaw) * strafeDir)) moveStrafing = strafeDir * 0.2f;
        setSprinting(false);
        if (bowTicks >= 22 || (!only && dist < 5)) {
            stopUsingItem();
            bowTicks = 0;
            bowCooldown = only ? 5 : 40;
        }
        return true;
    }

    /** Finds the angle a fully drawn arrow needs, by trying its flight. */
    private static float arrowPitch(double dist, double height) {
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
