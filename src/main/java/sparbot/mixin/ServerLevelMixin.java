package sparbot.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import sparbot.Hooks;

/** Notes what the fight brings into the world: crystals, arrows, drops. */
@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
    @Inject(method = "addFreshEntity", at = @At("HEAD"))
    private void sparbot$fresh(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        Hooks.fresh((ServerLevel) (Object) this, entity);
    }
}
