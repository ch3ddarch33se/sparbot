package sparbot;

/**
 * Turns the 0 to 100 difficulty slider into how well the bot plays.
 * 0 is a very slow person, AVERAGE is a typical one, 100 is the edge of what a human body can do.
 * Reaction and click speed come from published numbers (see the README). The rest are estimates.
 */
final class Skill {
    static final int AVERAGE = 35;

    //                                     0     avg   100
    private static final double[] REACT = {400,  250,  100};   // ms until it reacts to what it sees
    private static final double[] CPS   = {3,    6,    12};    // levels off on purpose: good 1.8.9 players win with combos, not clicks
    private static final double[] REACH = {2.5,  2.8,  3.0};   // never past the normal 3 blocks
    private static final double[] TURN  = {0.15, 0.35, 0.95};  // share of the remaining angle per tick
    private static final double[] FLICK = {10,   25,   90};    // most degrees it can turn per tick
    private static final double[] ERROR = {12,   3.5,  0.3};   // how far its aim wanders, in degrees
    private static final double[] GUESS = {0,    0.4,  1};     // how well it predicts where you are going
    private static final double[] WTAP  = {0,    0.35, 1};
    private static final double[] MOVE  = {0.05, 0.4,  1};
    private static final double[] JUMP  = {0,    0.08, 0.95};
    private static final double[] BLOCK = {0,    0.1,  0.8};
    private static final double[] ITEMS = {0.1,  0.45, 1};
    private static final double[] PLACE = {16,   9,    2};     // ticks between bridge blocks
    private static final double[] SWAP  = {7,    4,    1};     // ticks between switching to an item and using it

    final double cps, reach, turn, flick, aimError, guess, wtap, strafe, jumpReset, blockHit, items;
    final int reaction, placeDelay, swap;

    Skill(int level) {
        cps = at(CPS, level); reach = at(REACH, level); turn = at(TURN, level); flick = at(FLICK, level);
        aimError = at(ERROR, level); guess = at(GUESS, level); wtap = at(WTAP, level); strafe = at(MOVE, level);
        jumpReset = at(JUMP, level); blockHit = at(BLOCK, level); items = at(ITEMS, level);
        reaction = (int) Math.round(at(REACT, level));
        placeDelay = (int) Math.round(at(PLACE, level));
        swap = (int) Math.round(at(SWAP, level));
    }

    private static double at(double[] t, int level) {
        double x = Settings.clamp(level, 100);
        return x <= AVERAGE ? t[0] + (t[1] - t[0]) * x / AVERAGE : t[1] + (t[2] - t[1]) * (x - AVERAGE) / (100 - AVERAGE);
    }

    static String name(int level) {
        return level == 0 ? "slowest" : level == AVERAGE ? "average" : level == 100 ? "human limit" : "" + level;
    }
}
