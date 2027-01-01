package sparbot.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import sparbot.Hooks;

/** Gives your things back just before the game saves you on the way out. */
@Mixin(PlayerList.class)
abstract class PlayerListMixin {
    @Inject(method = "remove", at = @At("HEAD"))
    private void sparbot$leaving(ServerPlayer player, CallbackInfo ci) {
        Hooks.leaving(player);
    }
}
