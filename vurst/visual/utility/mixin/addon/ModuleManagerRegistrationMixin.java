package vurst.visual.utility.mixin.addon;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vurst.visual.base.modules.ModuleManager;
import vurst.visual.client.modules.impl.utility.AimBot;
import vurst.visual.client.modules.impl.utility.Combat;
import vurst.visual.client.modules.impl.utility.CacaoBot;
import vurst.visual.client.modules.impl.utility.MineTest;
import vurst.visual.client.modules.impl.utility.MineHelper2;
import vurst.visual.client.modules.impl.utility.Test;
import vurst.visual.client.modules.impl.utility.TriggerBot;
import vurst.visual.client.modules.impl.utility.AutoAppleFarm;

@Mixin(value = ModuleManager.class, remap = false)
public abstract class ModuleManagerRegistrationMixin {
    @Inject(method = "<init>", at = @At("TAIL"), remap = false)
    private void vurstOfflineProfiles$registerAddonModules(CallbackInfo ci) {
        ModuleManager manager = (ModuleManager)(Object)this;
        if (manager.getModule("Test") == null) manager.getModules().add(Test.INSTANCE);
        if (manager.getModule("AimBot") == null) manager.getModules().add(AimBot.INSTANCE);
        if (manager.getModule("Combat") == null) manager.getModules().add(Combat.INSTANCE);
        if (manager.getModule("CacaoBot") == null) manager.getModules().add(CacaoBot.INSTANCE);
        if (manager.getModule("TriggerBot") == null) manager.getModules().add(TriggerBot.INSTANCE);
        if (manager.getModule("MineTest") == null) manager.getModules().add(MineTest.INSTANCE);
        if (manager.getModule("MineHelper2") == null) manager.getModules().add(MineHelper2.INSTANCE);
        if (manager.getModule("Auto Apple Farm") == null) manager.getModules().add(AutoAppleFarm.INSTANCE);
    }
}
