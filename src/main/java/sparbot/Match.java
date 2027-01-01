package sparbot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** One session: rounds, score and resets. Either you against a bot, 2v2, or two bots while you watch. */
final class Match {
    private static final Identifier FROZEN = Identifier.fromNamespaceAndPath("sparbot", "frozen");

    final ServerPlayer host;
    final ServerLevel level;
    final Kit kit;
    final Undo undo;
    private final boolean watch;
    private final Home home;
    private final Vec3[] spots;
    private final float yaw;
    private final List<ServerPlayer> ours = new ArrayList<>(), theirs = new ArrayList<>();
    private final Set<ServerPlayer> out = new HashSet<>();
    private final List<Entity> made = new ArrayList<>();
    private final Map<Entity, Map<String, Integer>> did = new LinkedHashMap<>();
    private final Map<Entity, Float> before = new HashMap<>();
    SparBot blaster; // who is setting off an anchor right now: the game does not say
    int oneWins, twoWins;
    private int countdown, won, ticks;
    private boolean fighting;

    static Match begin(ServerPlayer host) {
        ServerLevel level = host.level();
        Vec3[] spots = null;
        boolean arena = Settings.arena;
        if (!arena) {
            spots = spots(host);
            if (spots == null) { say(host, "There is no open ground here to start on, so this fight is in the endless arena.", ChatFormatting.YELLOW); arena = true; }
        }
        if (level.getDifficulty() == Difficulty.PEACEFUL) say(host, "This world is on Peaceful, so explosions do no damage. Set the difficulty to Normal or Hard for crystals and anchors.", ChatFormatting.YELLOW);
        Home home = new Home(host);
        Hooks.busy = host.getUUID();
        if (arena) {
            level = Arena.get(level.getServer());
            double y = level.getChunk(0, 0).getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0) + 1;
            boolean watch = Settings.mode == Settings.Mode.WATCH;
            spots = new Vec3[]{new Vec3(0.5, y, 0.5), new Vec3(0.5, y, 10.5), new Vec3(-3.5, y, 0.5), new Vec3(-3.5, y, 10.5), watch ? new Vec3(-8.5, y + 4, 5.5) : new Vec3(0.5, y, 0.5)};
            if (host.level() != level) host.teleportTo(level, spots[4].x, spots[4].y, spots[4].z, Set.of(), 0, 0, true);
        }
        return new Match(host, level, home, spots);
    }

    private Match(ServerPlayer host, ServerLevel level, Home home, Vec3[] spots) {
        this.host = host;
        this.level = level;
        this.home = home;
        this.spots = spots;
        kit = Settings.kit;
        watch = Settings.mode == Settings.Mode.WATCH;
        undo = new Undo(level, BlockPos.containing(spots[0]));
        Vec3 d = spots[1].subtract(spots[0]);
        yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        ours.add(watch ? new SparBot(host, Settings.RED, "Red") : host);
        theirs.add(new SparBot(host, watch ? Settings.BLUE : Settings.BOT, watch ? "Blue" : "SparBot"));
        if (Settings.mode == Settings.Mode.DUO) {
            ours.add(new SparBot(host, Settings.MATE, "Teammate"));
            theirs.add(new SparBot(host, Settings.FOE2, "SparBot2"));
        }
        host.setGameMode(watch ? GameType.SPECTATOR : GameType.SURVIVAL);
        if (watch) {
            Vec3 mid = spots[0].add(spots[1]).scale(0.5), at = spots[4];
            host.teleportTo(level, at.x, at.y, at.z, Set.of(), (float) Math.toDegrees(Math.atan2(at.x - mid.x, mid.z - at.z)), 20, true);
        }
        for (ServerPlayer p : all()) if (p instanceof SparBot b) {
            b.match = this;
            b.setServerLevel(level);
            place(p);
            host.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(p)));
        }
        reset();
        for (ServerPlayer p : all()) if (p instanceof SparBot) level.addNewPlayer(p);
        say((watch ? "Red against Blue" : ours.size() > 1 ? "You and Teammate against SparBot and SparBot2" : "Sparring") + ", " + kit.text + ": " + kit.info + ". Type /spar stop to end.", ChatFormatting.GREEN);
    }

    // ---- where to start ----

    private static boolean solid(ServerLevel w, BlockPos p) { return !w.getBlockState(p).getCollisionShape(w, p).isEmpty(); }
    private static boolean clear(ServerLevel w, BlockPos p) { return !solid(w, p) && w.getFluidState(p).isEmpty(); }

    /** Where you would stand here, coming from this height: one step up, or up to three down. */
    private static Integer floor(ServerLevel w, double x, int y, double z) {
        for (int up : new int[]{0, 1, -1, -2, -3}) {
            BlockPos p = BlockPos.containing(x, y + up, z);
            if (solid(w, p.below()) && clear(w, p) && clear(w, p.above())) return p.getY();
        }
        return null;
    }

    /** Open floor that can be walked to, straight ahead first, then more and more to the side. */
    private static Vec3 find(ServerLevel w, Vec3 from, double sx, double sz, int far, int least) {
        for (int d = far; d >= least; d--) for (int turn : new int[]{0, 20, -20, 40, -40, 60, -60, 80, -80}) {
            double c = Math.cos(Math.toRadians(turn)), s = Math.sin(Math.toRadians(turn)), dx = sx * c - sz * s, dz = sx * s + sz * c;
            Integer y = floor(w, from.x, BlockPos.containing(from).getY(), from.z);
            for (int i = 1; i <= d && y != null; i++) y = floor(w, from.x + dx * i, y, from.z + dz * i);
            if (y != null) return new Vec3(Math.floor(from.x + dx * d) + 0.5, y, Math.floor(from.z + dz * d) + 0.5);
        }
        return null;
    }

    /** Yours or Red's, the enemy's, the two that join in a 2v2, and where you watch from. Null if there is no room. */
    private static Vec3[] spots(ServerPlayer host) {
        ServerLevel w = host.level();
        Vec3 at = host.position(), one = at, two;
        double sx = -Math.sin(Math.toRadians(host.getYRot())), sz = Math.cos(Math.toRadians(host.getYRot()));
        if (Settings.mode == Settings.Mode.WATCH) {
            Vec3 mid = find(w, at, sx, sz, 9, 3);
            if (mid == null) return null;
            one = find(w, mid, -sz, sx, 5, 2);
            two = find(w, mid, sz, -sx, 5, 2);
        } else two = floor(w, at.x, BlockPos.containing(at).getY(), at.z) == null ? null : find(w, at, sx, sz, 10, 5);
        if (one == null || two == null) return null;
        Vec3 mate = find(w, one, sz, -sx, 3, 1), other = find(w, two, sz, -sx, 3, 1);
        return new Vec3[]{one, two, mate == null ? one : mate, other == null ? two : other, at};
    }

    private void place(ServerPlayer p) {
        boolean us = ours.contains(p);
        int i = (us ? ours : theirs).indexOf(p);
        Vec3 v = spots[(us ? 0 : 1) + i * 2];
        float turn = us ? yaw : yaw + 180;
        if (p instanceof SparBot) { p.snapTo(v.x, v.y, v.z, turn, 0); p.setYHeadRot(turn); p.connection.resetPosition(); }
        else p.teleportTo(level, v.x, v.y, v.z, Set.of(), turn, 0, true);
    }

    // ---- rounds ----

    List<ServerPlayer> all() { List<ServerPlayer> a = new ArrayList<>(ours); a.addAll(theirs); return a; }
    private boolean fights(Entity e) { return e instanceof ServerPlayer p && (ours.contains(p) || theirs.contains(p)); }
    private boolean enemies(Entity a, Entity b) { return ours.contains(a) && theirs.contains(b) || theirs.contains(a) && ours.contains(b); }
    boolean fighting() { return fighting && won == 0; }
    boolean frozen() { return !fighting && !watch; }

    private void clean() {
        for (Entity e : made) if (!e.isRemoved()) e.discard();
        made.clear();
        undo.restore();
    }

    private void reset() {
        fighting = false;
        countdown = 60;
        clean();
        did.clear();
        for (ServerPlayer p : out) p.setGameMode(GameType.SURVIVAL);
        out.clear();
        for (ServerPlayer p : all()) {
            p.stopUsingItem();
            kit.give(p, home.items);
            p.removeAllEffects();
            p.getCooldowns().tick();
            for (int i = 0; i < 41; i++) p.getCooldowns().removeCooldown(p.getCooldowns().getCooldownGroup(p.getInventory().getItem(i)));
            p.clearFire();
            p.setAbsorptionAmount(0);
            p.setHealth(p.getMaxHealth());
            p.getFoodData().setFoodLevel(20);
            p.getFoodData().setSaturation(5);
            p.fallDistance = 0;
            p.setDeltaMovement(Vec3.ZERO);
            if (p instanceof SparBot b) { b.active = false; b.resetState(); }
            place(p);
        }
        if (!watch) {
            host.connection.send(new ClientboundSetHeldSlotPacket(0));
            freeze(true);
        }
    }

    /** Your own game does the moving, so standing still is done with your speed and jump height. */
    private void freeze(boolean on) {
        for (var a : List.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH)) {
            var i = host.getAttribute(a);
            if (i == null) continue;
            i.removeModifier(FROZEN);
            if (on) i.addTransientModifier(new AttributeModifier(FROZEN, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    void tick() {
        if (host.hasDisconnected() || host.level() != level || !host.isAlive()) { SparMod.stop(); return; }
        for (ServerPlayer p : all()) if (p != host && p.isRemoved()) { SparMod.stop(); return; }
        if (won != 0) { int w = won; won = 0; finish(w > 0); return; }
        Lag.set(host, watch ? 0 : Settings.playerPing);
        for (ServerPlayer p : all()) if (p instanceof SparBot b && !out.contains(b)) b.target = nearest(b);
        if (countdown > 0) {
            if (!watch && host.position().subtract(spots[0]).horizontalDistance() > 0.7) place(host);
            if (countdown % 20 == 0) say("" + countdown / 20, ChatFormatting.YELLOW);
            if (--countdown == 0) {
                fighting = true;
                ticks = 0;
                if (!watch) freeze(false);
                for (ServerPlayer p : all()) if (p instanceof SparBot b) { b.active = true; }
                say("Fight!", ChatFormatting.GREEN);
            }
            return;
        }
        ticks++;
        double low = Math.min(spots[0].y, spots[1].y) - 70;
        for (ServerPlayer p : all()) if (!out.contains(p) && p.getY() < low) down(p);
    }

    private ServerPlayer nearest(SparBot b) {
        ServerPlayer best = null;
        for (ServerPlayer p : ours.contains(b) ? theirs : ours) if (!out.contains(p) && (best == null || p.distanceToSqr(b) < best.distanceToSqr(b))) best = p;
        return best;
    }

    /** Someone has lost. In a 2v2 their side plays on while the other one stands. */
    private void down(ServerPlayer p) {
        if (!fighting() || !out.add(p)) return;
        List<ServerPlayer> side = ours.contains(p) ? ours : theirs;
        if (out.containsAll(side)) { won = side == theirs ? 1 : -1; return; } // the round ends next tick: an explosion may still be breaking blocks
        say(p == host ? "You are out. Watch until the round ends." : p.getPlainTextName() + " is out.", ChatFormatting.GRAY);
        if (p instanceof SparBot b) b.active = false;
        p.setGameMode(GameType.SPECTATOR);
    }

    // ---- damage ----

    boolean allow(LivingEntity e, DamageSource source) {
        if (!fights(e)) return true;
        if (!fighting() || out.contains(e)) return false;
        Entity by = by(source);
        if (by != e && fights(by) && !enemies(by, e)) return false; // no friendly fire
        before.put(e, e.getHealth() + e.getAbsorptionAmount());
        return true;
    }

    private Entity by(DamageSource source) { return blaster != null ? blaster : source.getEntity(); }

    void hurt(LivingEntity e, DamageSource source, boolean blocked) {
        if (!fighting() || !fights(e)) return;
        float taken = Math.max(0, before.getOrDefault(e, 0f) - e.getHealth() - e.getAbsorptionAmount()); // what it cost after armor
        if (blocked && e instanceof SparBot b) b.stats.blocks++;
        for (ServerPlayer p : all()) if (p instanceof SparBot b) {
            if (b == e) { b.brain.feel(-taken / 10); if (source.getDirectEntity() instanceof Player) b.stats.taken++; }
            else if (enemies(b, e) && by(source) == b) { // no credit for what you do to yourself
                b.brain.feel(taken / 10);
                b.stats.given += taken;
                b.stats.by[b.move().ordinal()] += taken;
                if (source.getDirectEntity() == b) b.stats.hits++;
            }
        }
    }

    /** Nobody really dies. A totem still works as it should. */
    boolean dies(LivingEntity e, DamageSource source) {
        if (!fights(e)) return true;
        ServerPlayer p = (ServerPlayer) e;
        if (!source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) && (p.getMainHandItem().has(DataComponents.DEATH_PROTECTION) || p.getOffhandItem().has(DataComponents.DEATH_PROTECTION))) {
            for (ServerPlayer o : all()) if (o instanceof SparBot b) { if (b == p) { b.stats.pops++; b.brain.feel(-1); } else if (enemies(b, p) && by(source) == b) b.brain.feel(1); }
            return true;
        }
        p.setHealth(1);
        down(p);
        return false;
    }

    /** Something the fight brought into the world. */
    void fresh(Entity e) {
        if (!(e instanceof Player) && host.level() == level && e.position().distanceTo(spots[0]) < 96) made.add(e);
    }

    private void finish(boolean weWon) {
        for (ServerPlayer p : all()) if (p instanceof SparBot b) { b.brain.feel(weWon == ours.contains(b) ? 1 : -1); b.brain.settle(); }
        if (weWon) oneWins++; else twoWins++;
        String score = "  rounds " + oneWins + "-" + twoWins + ", " + ticks / 20 + " s";
        if (watch) {
            say((weWon ? "Red won" : "Blue won") + score, weWon ? ChatFormatting.RED : ChatFormatting.BLUE);
            for (ServerPlayer p : all()) review((SparBot) p);
        } else {
            boolean duo = ours.size() > 1;
            SparBot b = (SparBot) theirs.get(0);
            say((weWon ? duo ? "Your side won" : "You won" : duo ? "The other side won" : "The bot won") + score + (weWon || duo ? "" : ", bot health " + String.format("%.1f", b.getHealth() / 2)), weWon ? ChatFormatting.GREEN : ChatFormatting.RED);
            Brain.Move best = b.brain.best(kit);
            if (best != null) say("Learning: it does best against you when it " + best.text + ".", ChatFormatting.AQUA);
        }
        reset();
    }

    private void review(SparBot b) {
        int top = 0;
        for (int i = 0; i < b.stats.by.length; i++) if (b.stats.by[i] > b.stats.by[top]) top = i;
        StringBuilder s = new StringBuilder(b.getPlainTextName() + ": " + b.stats.hits + " hits, " + Math.round(b.stats.given / 2) + " hearts of damage so far");
        if (b.stats.given > 0) s.append(", mostly when it ").append(Brain.Move.values()[top].text);
        Map<String, Integer> notes = did.get(b);
        if (notes != null) notes.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(3).forEach(n -> s.append("\n  ").append(n.getKey()).append(n.getValue() > 1 ? " x" + n.getValue() : ""));
        say(s.toString(), ChatFormatting.GRAY);
    }

    static void note(SparBot b, String text) {
        if (b.match != null) b.match.did.computeIfAbsent(b, k -> new LinkedHashMap<>()).merge(text, 1, Integer::sum);
    }

    void end() {
        fighting = false;
        clean();
        Brain.save();
        if (!host.hasDisconnected()) Lag.set(host, 0);
        freeze(false);
        for (ServerPlayer p : all()) if (p instanceof SparBot) {
            if (!p.isRemoved()) level.removePlayerImmediately(p, Entity.RemovalReason.DISCARDED);
            host.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(p.getUUID())));
        }
        if (!host.isRemoved()) home.restore(host); // otherwise the backup on disk does it when you come back
        host.level().getServer().schedule(new net.minecraft.server.TickTask(host.level().getServer().getTickCount() + 2, () -> { if (SparMod.match == null) Hooks.busy = null; }));
        say("Match over. Rounds " + oneWins + "-" + twoWins + ".", ChatFormatting.GREEN);
    }

    private void say(String text, ChatFormatting color) { say(host, text, color); }
    private static void say(ServerPlayer to, String text, ChatFormatting color) { to.sendSystemMessage(Component.literal(text).withStyle(color)); }
}
