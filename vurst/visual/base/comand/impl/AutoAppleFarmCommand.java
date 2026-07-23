package vurst.visual.base.comand.impl;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.lang.reflect.Field;
import vurst.visual.base.comand.CommandManager;
import vurst.visual.client.modules.impl.utility.AutoAppleFarm;
import vurst.visual.utility.game.other.MessageUtil;

public final class AutoAppleFarmCommand {
    private AutoAppleFarmCommand() {}
    @SuppressWarnings({"rawtypes","unchecked"}) public static void registerInto(CommandManager manager) {
        try { Field f=CommandManager.class.getDeclaredField("dispatcher"); f.setAccessible(true); CommandDispatcher d=(CommandDispatcher)f.get(manager); LiteralArgumentBuilder root=LiteralArgumentBuilder.literal("autoapplefarm");
            root.executes(c->{MessageUtil.displayInfo("Auto Apple Farm: set, start, stop, status, reset");return 1;});
            root.then(action("set",AutoAppleFarm.INSTANCE::commandSet)); root.then(action("start",AutoAppleFarm.INSTANCE::commandStart)); root.then(action("stop",AutoAppleFarm.INSTANCE::commandStop)); root.then(action("status",AutoAppleFarm.INSTANCE::commandStatus)); root.then(action("reset",AutoAppleFarm.INSTANCE::commandReset)); d.register(root);
            LiteralArgumentBuilder alias=LiteralArgumentBuilder.literal("auto-apple-farm");
            alias.then(action("set",AutoAppleFarm.INSTANCE::commandSet)); alias.then(action("start",AutoAppleFarm.INSTANCE::commandStart)); alias.then(action("stop",AutoAppleFarm.INSTANCE::commandStop)); alias.then(action("status",AutoAppleFarm.INSTANCE::commandStatus)); alias.then(action("reset",AutoAppleFarm.INSTANCE::commandReset)); d.register(alias);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException("Cannot register Auto Apple Farm commands",e); }
    }
    private static LiteralArgumentBuilder action(String n,Runnable r){ return LiteralArgumentBuilder.literal(n).executes(c->{r.run();return 1;}); }
}
