package sparbot;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fml.common.FMLLog;
import net.minecraftforge.fml.common.Loader;

/**
 * What a bot has learned. For each situation it scores every tactic by the hits that followed, given and taken, and
 * leans towards what worked (Q-learning over a few simple features). On top of that it goes into each round with a plan,
 * one tactic it uses whenever it can, and scores the plan by how the round went. That is what adapts fastest: a handful
 * of rounds. Old rounds slowly fade, so it keeps up when you change how you play. It all starts from a rough guess and is
 * kept between fights.
 */
class Brain {
    enum Tactic {
        RUSH("runs straight in"), DODGE("zigzags in"), HOLD("waits for you to come"), ROD("opens with the rod"), BOW("shoots"),
        FLANK("goes around"), OVER("goes over it"), LOW("tries to stay below you"), HIGH("tries to get above you");
        final String text;
        Tactic(String text) { this.text = text; }
    }

    /** Things to do to you with items, on top of the tactic. */
    enum Trick { NOTHING, HARM, THROW, PEARL, LAVA, FIRE, WEB, TNT, BED, CACTUS, MOB, COVER }
    private static final int TRICKS = Trick.values().length;

    static final int CLOSE = 0, MID = 1, FAR = 2, DISTANT = 3; // distance
    static final int OTHER = 0, BOW = 1, DRAWING = 2;          // what the other one holds
    static final int LOWER = 0, LEVEL = 1, HIGHER = 2;         // where the other one stands
    private static final int KITS = 16, N = Tactic.values().length, FEATURES = KITS + 12 + 6 + 6 + 2 + 72;
    private static final double LATER = 0.6; // how much the next situation counts

    /** The scores. Both enemies in a 2v2 share them with the bot you fight alone. */
    static final class Memory {
        final float[][] w = new float[FEATURES][N];
        final double[] total = new double[N + 1], rounds = new double[N + 1]; // for each plan, the last one being no plan
        final double[] trickTotal = new double[TRICKS], trickTries = new double[TRICKS];
        int told = Tactic.RUSH.ordinal();
        double sides; // above 0: going around the left has worked better
    }

    private static final Map<String, Memory> ALL = new HashMap<String, Memory>();
    private static Memory memory(String name) {
        Memory m = ALL.get(name);
        if (m == null) ALL.put(name, m = new Memory());
        return m;
    }

    final Memory memory;
    private final float[][] w;

    Brain(String name) {
        memory = memory(name.startsWith("SparBot") ? "SparBot" : name);
        w = memory.w;
    }

    /** One situation, as the bot sees it. */
    static final class Scene {
        final int dist, foe, height;
        final boolean sees, start;
        final boolean[] can;
        final double items;
        final int[] on;
        Scene(int kit, int dist, int foe, int height, boolean sees, boolean start, double items, boolean[] can) {
            this.dist = dist; this.foe = foe; this.height = height; this.sees = sees; this.start = start; this.items = items; this.can = can;
            int s = sees ? 1 : 0;
            on = new int[]{kit % KITS, KITS + dist * 3 + foe, KITS + 12 + height * 2 + (dist == CLOSE ? 0 : 1), KITS + 18 + s * 3 + foe,
                KITS + 24 + (start ? 1 : 0), KITS + 26 + ((dist * 3 + foe) * 3 + height) * 2 + s};
        }
        boolean same(Scene o) { return dist == o.dist && foe == o.foe && height == o.height && sees == o.sees; }
    }

    private Scene scene;
    private Tactic tactic = Tactic.RUSH;
    private double reward, given, taken; // since the last choice, and in this plan
    private int plan = -1, quiet;

    /** The starting guess, before it knows anything about you. */
    private static double guess(Scene s, Tactic t) {
        switch (t) {
            case RUSH: return 0.2;
            case DODGE: return s.foe == DRAWING ? 0.25 : s.foe == BOW ? 0.2 : 0.05;
            case HOLD: return 0;
            case ROD: return (s.dist == MID ? 0.25 : 0) - 0.3 * (1 - s.items);
            case BOW: return (s.dist == DISTANT ? 0.3 : s.dist == FAR ? 0.2 : s.dist == MID ? 0 : -0.2) - 0.3 * (1 - s.items);
            case FLANK: return 0.15;
            default: return 0.05;
        }
    }

    double value(Scene s, Tactic t) {
        double v = guess(s, t);
        for (int f : s.on) v += w[f][t.ordinal()];
        return v;
    }

    private Tactic best(Scene s) {
        Tactic top = Tactic.RUSH;
        for (Tactic t : Tactic.values()) if (s.can[t.ordinal()] && (!s.can[top.ordinal()] || value(s, t) > value(s, top))) top = t;
        return top;
    }

    // ---- the plan for the round ----

    /** How well a plan has done, from -1 to 1. Before it is tried it counts as one so-so round. */
    double score(int plan) {
        double start = plan == Tactic.RUSH.ordinal() ? 0.2 : plan == N ? 0.1 : 0;
        return (start + memory.total[plan]) / (1 + memory.rounds[plan]);
    }

    /** Mostly what did best so far, but the less a plan has been tried, the more it gets the benefit of the doubt. */
    private void choosePlan(double sharp, Random rand) {
        double top = -99;
        for (int i = 0; i <= N; i++) {
            if (i == Tactic.FLANK.ordinal() || i == Tactic.OVER.ordinal() || i == Tactic.ROD.ordinal()) continue; // moves, not plans
            double v = score(i) + rand.nextGaussian() * (0.4 - 0.15 * sharp) / Math.sqrt(1 + memory.rounds[i]);
            if (v > top) { top = v; plan = i; }
        }
        given = taken = quiet = 0;
    }

    private void scorePlan(double result) {
        if (plan < 0) return;
        for (int i = 0; i <= N; i++) { memory.total[i] *= 0.97; memory.rounds[i] *= 0.97; }
        memory.total[plan] += result;
        memory.rounds[plan]++;
        plan = -1;
    }

    // ---- tricks with items ----

    /** The starting guesses, from bots fighting each other: these cost about as much as they gain, except pearls, potions and lava. */
    //                                     NOTHING HARM  THROW PEARL LAVA FIRE   WEB TNT    BED CACTUS MOB  COVER
    private static final double[] HUNCH = {0,      0.15, 0,    0.15, 0.1, -0.05, 0,  -0.05, 0,  -0.1,  0.1, 0.05};
    private int trick = -1;
    private double trickReward;

    /** How the last few seconds went for it, whatever did the damage: a hit, fire, lava, poison or a mob. */
    void trickFeel(double r) { trickReward += r; }

    /** Scores the last trick by what followed, then picks the next, or nothing if just fighting has done better. */
    Trick trick(boolean[] can, double items, double sharp, Random rand) {
        Memory m = memory;
        if (trick >= 0) {
            m.trickTotal[trick] = m.trickTotal[trick] * 0.95 + Math.max(-1, Math.min(1, trickReward));
            m.trickTries[trick] = m.trickTries[trick] * 0.95 + 1;
        }
        trickReward = 0;
        trick = 0;
        if (rand.nextDouble() > items) return Trick.NOTHING; // did not think of it
        double top = -99;
        for (int i = 0; i < TRICKS; i++) if (can[i]) {
            double v = (HUNCH[i] + m.trickTotal[i]) / (1 + m.trickTries[i]) + rand.nextGaussian() * (0.35 - 0.1 * sharp) / Math.sqrt(1 + m.trickTries[i]);
            if (v > top) { top = v; trick = i; }
        }
        return Trick.values()[trick];
    }

    /** Scores the last choice, then makes a new one. Better players learn faster and gamble less. */
    Tactic next(Scene s, double sharp, Random rand) {
        if (scene != null) learn(LATER * value(s, best(s)), sharp);
        scene = s;
        if (plan >= 0 && ++quiet > 15) scorePlan(-0.1); // nobody has hit anyone for a while: try something else
        if (plan < 0) choosePlan(sharp, rand);
        if (plan < N && s.can[plan] && rand.nextInt(16) > 0) return tactic = Tactic.values()[plan];
        double heat = 0.04 + 0.16 * (1 - sharp), top = value(s, best(s)), sum = 0;
        double[] p = new double[N];
        for (Tactic t : Tactic.values()) if (s.can[t.ordinal()]) sum += p[t.ordinal()] = Math.exp((value(s, t) - top) / heat);
        double pick = rand.nextDouble() * sum;
        for (Tactic t : Tactic.values()) if (s.can[t.ordinal()] && (pick -= p[t.ordinal()]) <= 0) return tactic = t;
        return tactic = best(s);
    }

    private void learn(double later, double sharp) {
        double error = reward + later - value(scene, tactic);
        float step = (float) ((0.1 + 0.3 * sharp) * Math.max(-2, Math.min(2, error)) / scene.on.length);
        for (int f : scene.on) w[f][tactic.ordinal()] += step;
        reward = 0;
    }

    void feel(double r) {
        reward += r;
        if (r > 0) given += r; else taken -= r;
        quiet = 0;
    }

    void roundOver(boolean won, double sharp) {
        if (scene == null) return;
        reward += won ? 1 : -1;
        scorePlan((won ? 0.3 : -0.3) + 0.7 * (given - taken) / Math.max(0.1, given + taken));
        learn(0, sharp);
        scene = null;
    }

    void newRound() { scene = null; reward = given = taken = trickReward = 0; plan = trick = -1; }

    /** What it has found works best against you, when that changes. Otherwise null. */
    String lesson() {
        int top = 0;
        for (int i = 0; i < N; i++) if (score(i) > score(top)) top = i;
        if (top == memory.told || memory.rounds[top] < 1.5 || score(top) < score(memory.told) + 0.05) return null;
        memory.told = top;
        return "it does best against you when it " + Tactic.values()[top].text + ".";
    }

    // ---- remembering you between games ----

    private static File file() { return new File(Loader.instance().getConfigDir(), "sparbot-memory.dat"); }

    static void save() {
        Memory b = memory("SparBot");
        int[] all = new int[FEATURES * N];
        for (int i = 0; i < all.length; i++) all[i] = Float.floatToIntBits(b.w[i / N][i % N]);
        NBTTagCompound t = new NBTTagCompound();
        t.setIntArray("Learned", all);
        t.setDouble("Sides", b.sides);
        for (int i = 0; i <= N; i++) { t.setDouble("Total" + i, b.total[i]); t.setDouble("Rounds" + i, b.rounds[i]); }
        for (int i = 0; i < TRICKS; i++) { t.setDouble("Trick" + i, b.trickTotal[i]); t.setDouble("Tries" + i, b.trickTries[i]); }
        try { CompressedStreamTools.safeWrite(t, file()); }
        catch (Exception e) { FMLLog.warning("SparBot could not save what it learned: %s", e); }
    }

    static void load() {
        try {
            NBTTagCompound t = CompressedStreamTools.read(file());
            if (t == null) return;
            int[] all = t.getIntArray("Learned");
            if (all.length != FEATURES * N) return; // from a version with other tactics
            Memory b = memory("SparBot");
            for (int i = 0; i < all.length; i++) b.w[i / N][i % N] = Float.intBitsToFloat(all[i]);
            b.sides = t.getDouble("Sides");
            for (int i = 0; i <= N; i++) { b.total[i] = t.getDouble("Total" + i); b.rounds[i] = t.getDouble("Rounds" + i); }
            for (int i = 0; i < TRICKS; i++) { b.trickTotal[i] = t.getDouble("Trick" + i); b.trickTries[i] = t.getDouble("Tries" + i); }
        } catch (Exception e) { FMLLog.warning("SparBot could not read what it learned: %s", e); }
    }

    static void forget() {
        for (Memory b : ALL.values()) {
            for (float[] f : b.w) java.util.Arrays.fill(f, 0);
            java.util.Arrays.fill(b.total, 0);
            java.util.Arrays.fill(b.rounds, 0);
            java.util.Arrays.fill(b.trickTotal, 0);
            java.util.Arrays.fill(b.trickTries, 0);
            b.told = Tactic.RUSH.ordinal();
            b.sides = 0;
        }
        save();
    }
}
