package sparbot;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sparbot.mixin.ServerAccess;

/** Runs only in worlds hosted by your own game. On a server there is no such world here, so nothing can start. */
public final class SparMod implements ClientModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("SparBot");
    static volatile Match match;
    static boolean openMenu;

    @Override public void onInitializeClient() {
        Brain.load();
        KeyMapping key = Ver.key(new KeyMapping("SparBot menu", InputConstants.KEY_K, KeyMapping.Category.MISC));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (key.consumeClick()) openMenu = true;
            if (openMenu && mc.player != null && Ver.screen(mc) == null) { openMenu = false; open(mc); }
        });
        ClientCommandRegistrationCallback.EVENT.register((d, access) -> d.register(Ver.word("spar")
            .executes(c -> { openMenu = true; return 1; })
            .then(Ver.word("start").executes(c -> { begin(Minecraft.getInstance()); return 1; }))
            .then(Ver.word("stop").executes(c -> { halt(Minecraft.getInstance()); return 1; }))
            .then(Ver.word("forget").executes(c -> { Brain.forget(); c.getSource().sendFeedback(Component.literal("SparBot forgot how you play.")); return 1; }))));

        ServerTickEvents.END_SERVER_TICK.register(s -> { if (match != null) match.tick(); });
        ServerLifecycleEvents.SERVER_STARTING.register(s -> match = null);
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> stop());
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> { Hooks.busy = null; if (s.getLevel(Arena.KEY) != null) Arena.wipe((ServerAccess) s); });
        ServerPlayConnectionEvents.JOIN.register((link, sender, server) -> { if (match == null && server.isSingleplayerOwner(link.player.nameAndId())) Home.recover(link.player); });

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((e, source, amount) -> match == null || match.allow(e, source));
        ServerLivingEntityEvents.AFTER_DAMAGE.register((e, source, base, taken, blocked) -> { if (match != null) match.hurt(e, source, blocked); });
        ServerLivingEntityEvents.ALLOW_DEATH.register((e, source, amount) -> match == null || match.dies(e, source));

        AttackEntityCallback.EVENT.register((p, w, h, e, r) -> stopped(p));
        AttackBlockCallback.EVENT.register((p, w, h, pos, d) -> stopped(p));
        UseBlockCallback.EVENT.register((p, w, h, r) -> stopped(p));
        UseEntityCallback.EVENT.register((p, w, h, e, r) -> stopped(p));
        UseItemCallback.EVENT.register((p, w, h) -> stopped(p));
    }

    /** Between rounds you can look around and sort your items, nothing else. */
    private static InteractionResult stopped(Player p) {
        Match m = match;
        return m != null && m.frozen() && p.getUUID().equals(m.host.getUUID()) ? InteractionResult.FAIL : InteractionResult.PASS;
    }

    private static void open(Minecraft mc) {
        if (mc.getSingleplayerServer() == null) Ver.tell(mc, Component.literal("SparBot only works in worlds you host yourself.").withStyle(ChatFormatting.RED));
        else Ver.show(mc, new Menu());
    }

    static void begin(Minecraft mc) {
        if (mc.getSingleplayerServer() == null || mc.player == null) { if (mc.player != null) open(mc); return; }
        var id = mc.player.getUUID();
        mc.getSingleplayerServer().execute(() -> { ServerPlayer p = mc.getSingleplayerServer().getPlayerList().getPlayer(id); if (p != null) start(p); });
    }

    static void halt(Minecraft mc) { if (mc.getSingleplayerServer() != null) mc.getSingleplayerServer().execute(SparMod::stop); }

    static void start(ServerPlayer player) {
        stop();
        match = Match.begin(player);
    }

    static boolean stop() {
        Match m = match;
        if (m == null) return false;
        match = null;
        m.end();
        return true;
    }
}
