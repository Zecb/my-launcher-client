package vurst.visual.utility.mixin.addon;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vurst.visual.base.comand.CommandManager;
import vurst.visual.base.comand.impl.MineTestCommand;
import vurst.visual.base.comand.impl.CacaoBotCommand;
import vurst.visual.base.comand.impl.AutoAppleFarmCommand;

@Mixin(value = CommandManager.class, remap = false)
public abstract class CommandManagerRegistrationMixin {
    @Inject(method = "<init>", at = @At("TAIL"), remap = false)
    private void vurstOfflineProfiles$registerMineTestCommand(CallbackInfo ci) {
        CommandManager manager = (CommandManager) (Object) this;
        MineTestCommand.registerInto(manager);
        CacaoBotCommand.registerInto(manager);
        AutoAppleFarmCommand.registerInto(manager);
    }
}
