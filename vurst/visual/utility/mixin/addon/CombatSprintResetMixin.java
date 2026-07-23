package vurst.visual.utility.mixin.addon;

import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vurst.visual.client.modules.impl.utility.Combat;

@Mixin(ClientPlayerEntity.class)
public abstract class CombatSprintResetMixin {
    @Inject(method = "tickMovement", at = @At("TAIL"))
    private void vurstCombat$applyLegitSprintReset(CallbackInfo ci) {
        Combat.INSTANCE.applySprintResetAtMovementTail((ClientPlayerEntity) (Object) this);
    }
}
