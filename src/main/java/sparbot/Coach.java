package sparbot;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.util.EnumChatFormatting;

/** Watch mode only: says what the bots are doing, and after a round, what made the difference. */
final class Coach {
    private Coach() { }

    private static final ArrayDeque<String> notes = new ArrayDeque<String>();
    private static final Map<String, Long> last = new HashMap<String, Long>();

    static synchronized void clear() { notes.clear(); last.clear(); }
    static synchronized List<String> notes() { return new ArrayList<String>(notes); }

    static void note(SparBot bot, String text) {
        Match m = SparMod.match;
        if (m == null || !m.watch || !m.has(bot)) return;
        note(bot.getName(), text);
    }

    private static synchronized void note(String who, String text) {
        long now = System.currentTimeMillis();
        Long before = last.get(who + text);
        if (before != null && now - before < 12000) return; // don't repeat the same tip all the time
        last.put(who + text, now);
        notes.addLast(color(who) + who + EnumChatFormatting.WHITE + " " + text);
        while (notes.size() > 3) notes.removeFirst();
    }

    static String color(String who) { return (who.equals("Red") ? EnumChatFormatting.RED : EnumChatFormatting.AQUA).toString(); }

    static int percent(int part, int all) { return all == 0 ? 0 : Math.round(100f * part / all); }

    /** Compares the numbers of the round. Only mentions things that were clearly different. */
    static List<String> review(SparBot winner, SparBot loser) {
        SparBot.Stats w = winner.stats, l = loser.stats;
        List<String> out = new ArrayList<String>();
        String good = EnumChatFormatting.GREEN + "Do: " + EnumChatFormatting.WHITE, bad = EnumChatFormatting.RED + "Don't: " + EnumChatFormatting.WHITE;
        int ws = percent(w.sprintHits, w.hits), ls = percent(l.sprintHits, l.hits);
        if (w.hits > 0 && ws > ls + 15) out.add(good + "reset sprint between hits. " + ws + "% of " + winner.getName() + "'s hits were sprint hits, " + loser.getName() + " had " + ls + "%.");
        int wa = percent(w.hits, w.swings), la = percent(l.hits, l.swings);
        if (w.best >= l.best + 2) out.add(bad + "let hits chain. " + winner.getName() + "'s longest combo was " + w.best + ", " + loser.getName() + "'s was " + l.best + ". Strafe or jump as you get hit to break out.");
        if (l.swings > 10 && wa > la + 5) out.add(bad + "click when they are out of reach. " + la + "% of " + loser.getName() + "'s clicks landed, " + winner.getName() + " had " + wa + "%.");
        if (w.first) out.add(good + "get the first hit. " + winner.getName() + " did, and that often starts the combo.");
        if (out.isEmpty()) out.add(EnumChatFormatting.GRAY + "That one was close, nothing stood out.");
        return out;
    }
}
