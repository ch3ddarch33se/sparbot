package sparbot;

/** What the sliders set. Changes apply straight away, even in the middle of a fight. */
final class Settings {
    private Settings() { }

    static final int MAX_PING = 500, MIN_FPS = 5, MAX_FPS = 240;

    static final class Fighter {
        volatile int skill = Skill.AVERAGE, ping, fps = 60;
    }

    enum Mode {
        FIGHT("Fight a bot"), WATCH("Watch 2 bots"), DUO("2v2 with a bot");
        final String text;
        Mode(String text) { this.text = text; }
    }

    static final Fighter BOT = new Fighter(), RED = new Fighter(), BLUE = new Fighter(), MATE = new Fighter(), FOE2 = new Fighter();
    static volatile int playerPing;
    static volatile Kit kit = Kit.SWORD;
    static volatile Mode mode = Mode.FIGHT;
    /** On: fight in an endless flat world. Off: fight where you stand. */
    static volatile boolean arena = true;

    static int clamp(int v, int max) { return Math.max(0, Math.min(max, v)); }
}
