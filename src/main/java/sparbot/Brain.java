package sparbot;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import net.fabricmc.loader.api.FabricLoader;

/**
 * What the bot has learned. For each kit and distance it scores every way of fighting by the damage that followed, given
 * and taken, and leans towards what worked. The less it has tried something, the more it gets the benefit of the doubt.
 * Old fights slowly fade, so it keeps up when you change how you play.
 */
final class Brain {
    enum Move {
        MELEE("goes in with its best weapon", 0.2), GUARD("waits behind its shield and hits back", 0.05), CRYSTAL("blows up crystals", 0.45),
        ANCHOR("blows up anchors", 0.4), SMASH("jumps and smashes with the mace", 0.35), SPEAR("charges with the spear", 0.3),
        SHOOT("shoots", 0.1), TRAP("uses webs, lava and bad potions", 0.1), BLAST("blows up TNT and TNT minecarts", 0.35), ROD("pulls you in with a fishing rod", 0.1), RETREAT("backs off to heal up", 0);
        final String text;
        final double hunch; // the starting guess, before it knows anything about you
        Move(String text, double hunch) { this.text = text; this.hunch = hunch; }
    }

    private static final int N = Move.values().length;
    private static Map<String, double[][]> memory = new HashMap<>();

    private final boolean keep; // Red and Blue learn too, but apart from the bot you fight
    private final String name;
    private double[][] now;
    private int move = -1;
    private double reward;

    Brain(String name, boolean keep) { this.name = name; this.keep = keep; }

    private double[][] scores(Kit kit, int range) { return memory.computeIfAbsent((keep ? "you" : name) + "/" + kit.name() + "/" + range, k -> new double[2][N]); }

    /** Damage given counts up, damage taken counts down. */
    void feel(double r) { reward += r; }

    /** Scores the last move by what followed, then picks the next one out of those it can do now. */
    Move next(Kit kit, int range, boolean[] can, double sharp, Random rand) {
        settle();
        now = scores(kit, range);
        double top = -99;
        for (int i = 0; i < N; i++) if (can[i]) {
            double v = mean(now, i) + (Move.values()[i] == kit.own() ? 0.3 : 0) + rand.nextGaussian() * (0.45 - 0.2 * sharp) / Math.sqrt(1 + now[1][i]);
            if (v > top) { top = v; move = i; }
        }
        return Move.values()[Math.max(0, move)];
    }

    private static double mean(double[][] s, int i) { return (Move.values()[i].hunch + s[0][i]) / (1 + s[1][i]); }

    void settle() {
        if (move >= 0 && now != null) {
            now[0][move] = now[0][move] * 0.96 + Math.max(-2, Math.min(2, reward));
            now[1][move] = now[1][move] * 0.96 + 1;
        }
        move = -1;
        reward = 0;
    }

    /** What works best against you with this kit, up close, or null if it can't tell yet. */
    Move best(Kit kit) {
        double[][] s = scores(kit, 0);
        int top = -1;
        for (int i = 0; i < N; i++) if (s[1][i] > 3 && (top < 0 || mean(s, i) > mean(s, top))) top = i;
        return top < 0 ? null : Move.values()[top];
    }

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("sparbot-modern-memory.json"); }

    static void save() {
        Map<String, double[][]> yours = new HashMap<>(memory);
        yours.keySet().removeIf(k -> !k.startsWith("you/"));
        try { Files.writeString(file(), new Gson().toJson(yours)); }
        catch (IOException e) { SparMod.LOG.warn("SparBot could not save what it learned", e); }
    }

    static void load() {
        if (!Files.exists(file())) return;
        try {
            Map<String, double[][]> m = new Gson().fromJson(Files.readString(file()), new TypeToken<HashMap<String, double[][]>>() { }.getType());
            if (m == null) return;
            m.values().removeIf(s -> s == null || s.length != 2 || s[0].length != N || s[1].length != N); // from another version
            memory = m;
        } catch (IOException | RuntimeException e) { SparMod.LOG.warn("SparBot could not read what it learned", e); }
    }

    static void forget() { memory.clear(); save(); }
}
