package vurst.visual.base.comand.impl;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import vurst.visual.base.comand.CommandManager;
import vurst.visual.client.modules.impl.utility.MineTest;
import vurst.visual.utility.game.other.MessageUtil;

import java.lang.reflect.Field;

/**
 * Registers against CommandManager's existing Brigadier dispatcher. Reflection is limited to
 * obtaining that dispatcher because the distributed client jar exposes its source generic under
 * an intermediary Minecraft name, while this addon is compiled against Yarn names.
 */
public final class MineTestCommand {
    private MineTestCommand() {}

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void registerInto(CommandManager manager) {
        try {
            Field field = CommandManager.class.getDeclaredField("dispatcher");
            field.setAccessible(true);
            CommandDispatcher dispatcher = (CommandDispatcher) field.get(manager);
            dispatcher.register(createRoot("mine"));
            dispatcher.register(createRoot("automine"));
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Cannot register MineTest commands in the client dispatcher", exception);
        }
    }

    private static LiteralArgumentBuilder<Object> createRoot(String name) {
        LiteralArgumentBuilder<Object> root = LiteralArgumentBuilder.literal(name);
        root.executes(context -> {
            MessageUtil.displayInfo("MineTest: команды post1, post2, start, stop, clear, status");
            return 1;
        });
        root.then(LiteralArgumentBuilder.<Object>literal("post1").executes(context -> {
            MineTest.INSTANCE.commandPost1();
            return 1;
        }));
        root.then(LiteralArgumentBuilder.<Object>literal("post2").executes(context -> {
            MineTest.INSTANCE.commandPost2();
            return 1;
        }));
        root.then(LiteralArgumentBuilder.<Object>literal("start").executes(context -> {
            MineTest.INSTANCE.commandStart();
            return 1;
        }));
        root.then(LiteralArgumentBuilder.<Object>literal("stop").executes(context -> {
            MineTest.INSTANCE.commandStop();
            return 1;
        }));
        root.then(LiteralArgumentBuilder.<Object>literal("clear").executes(context -> {
            MineTest.INSTANCE.commandClear();
            return 1;
        }));
        root.then(LiteralArgumentBuilder.<Object>literal("status").executes(context -> {
            MineTest.INSTANCE.commandStatus();
            return 1;
        }));
        return root;
    }
}
