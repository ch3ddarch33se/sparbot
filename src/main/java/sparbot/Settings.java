package sparbot;

/** What the sliders set. Changes apply straight away, even in the middle of a fight. */
final class Settings {
    private Settings() { }

    static final int MAX_PING = 500, MIN_FPS = 5, MAX_FPS = 240, MAX_CPS = 25;

    static final class Fighter {
        volatile int skill, ping, fps = 60;
        /** Off: the difficulty decides the click speed. On: these three do. */
        volatile boolean customCps;
        volatile int burst = 11, regular = 9, low = 7; // about an average 1.8.9 PvP player, see the README

        /** Keeps burst at or above regular, and regular at or above low. The value just changed wins. */
        void setCps(int which, int v) {
            v = Math.max(1, clamp(v, MAX_CPS));
            if (which == 0) { burst = v; regular = Math.min(regular, v); low = Math.min(low, v); }
            else if (which == 1) { regular = v; burst = Math.max(burst, v); low = Math.min(low, v); }
            else { low = v; regular = Math.max(regular, v); burst = Math.max(burst, v); }
        }

        /** Click speed after this many ticks of clicking: 1.5 s of burst, then regular, and from 10 s it tires, down to low at 20 s. */
        double cps(int ticks, double auto) {
            if (!customCps) return auto;
            if (ticks < 30) return burst;
            if (ticks < 60) return burst + (regular - burst) * (ticks - 30) / 30.0;
            if (ticks < 200) return regular;
            if (ticks < 400) return regular + (low - regular) * (ticks - 200) / 200.0;
            return low;
        }

        Fighter(int skill) { this.skill = skill; }
    }

    static final Fighter BOT = new Fighter(Skill.AVERAGE), RED = new Fighter(Skill.AVERAGE), BLUE = new Fighter(Skill.AVERAGE);
    static volatile int playerPing;
    static volatile Kit kit = Kit.CLASSIC;
    enum Mode {
        FIGHT("fight a bot"), WATCH("watch 2 bots"), DUO("2v2 with a bot");
        final String text;
        Mode(String text) { this.text = text; }
    }
    static volatile Mode mode = Mode.FIGHT;
    /** The other two bots of a 2v2. BOT is the first enemy. */
    static final Fighter MATE = new Fighter(Skill.AVERAGE), FOE2 = new Fighter(Skill.AVERAGE);
    /** On: fight in an endless flat world. Off: fight where you stand. */
    static volatile boolean arena;
    /** On: nobody else in your world sees or hears the fight, and mobs ignore it. */
    static volatile boolean hide;

    static int clamp(int v, int max) { return Math.max(0, Math.min(max, v)); }
}
