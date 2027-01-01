package sparbot.mixin;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import sparbot.Hooks;

/** A borrowed kit should not earn you advancements. */
@Mixin(PlayerAdvancements.class)
abstract class AdvancementsMixin {
    @Shadow private ServerPlayer player;

    @Inject(method = "award", at = @At("HEAD"), cancellable = true)
    private void sparbot$award(AdvancementHolder holder, String criterion, CallbackInfoReturnable<Boolean> cir) {
        if (Hooks.sparring(player)) cir.setReturnValue(false);
    }
}
