package sparbot;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.AttackRange;

/** The few things that go by another name in this game version. */
final class Ver {
    private Ver() { }

    static void swing(ServerPlayer p, InteractionHand hand, ItemStack with, boolean attack) { p.swing(hand, false); }
    static boolean swings(InteractionResult.Success s) { return s.swingSource() != InteractionResult.SwingSource.NONE; }
    static AttackRange range(ServerPlayer p) { return p.entityAttackRange(); }
    static void mute(ServerPlayer p) { p.getAdvancements().stopListening(); }
    static boolean bedsExplode(ServerLevel level, BlockPos at) { return level.environmentAttributes().getValue(EnvironmentAttributes.BED_RULE, at).explodes(); }
    static void loaded(ServerLevel level) { ServerWorldEvents.LOAD.invoker().onWorldLoad(level.getServer(), level); }

    static KeyMapping key(KeyMapping key) { return KeyBindingHelper.registerKeyBinding(key); }
    static LiteralArgumentBuilder<FabricClientCommandSource> word(String name) { return ClientCommandManager.literal(name); }
    static Screen screen(Minecraft mc) { return mc.screen; }
    static void show(Minecraft mc, Screen screen) { mc.setScreen(screen); }
    static void tell(Minecraft mc, Component text) { mc.player.displayClientMessage(text, false); }
}
