package vurst.visual.base.comand.impl;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.lang.reflect.Field;
import vurst.visual.base.comand.CommandManager;
import vurst.visual.client.modules.impl.utility.CacaoBot;
import vurst.visual.utility.game.other.MessageUtil;

public final class CacaoBotCommand {
    private CacaoBotCommand() {}

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void registerInto(CommandManager manager) {
        try {
            Field field = CommandManager.class.getDeclaredField("dispatcher");
            field.setAccessible(true);
            CommandDispatcher dispatcher = (CommandDispatcher) field.get(manager);
            dispatcher.register(createRoot("cacao-bot"));
            dispatcher.register(createRoot("cacaobot"));
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Cannot register CacaoBot commands", exception);
        }
    }

    private static LiteralArgumentBuilder<Object> createRoot(String name) {
        LiteralArgumentBuilder<Object> root = LiteralArgumentBuilder.literal(name);
        root.executes(context -> {
            MessageUtil.displayInfo("CacaoBot: pos1, pos2, post1, post2, start, stop, pause, resume, status, chest, clear, settings");
            return 1;
        });
        root.then(action("pos1", CacaoBot.INSTANCE::commandPos1));
        root.then(action("pos2", CacaoBot.INSTANCE::commandPos2));
        root.then(action("post1", CacaoBot.INSTANCE::commandPos1));
        root.then(action("post2", CacaoBot.INSTANCE::commandPos2));
        root.then(action("start", CacaoBot.INSTANCE::commandStart));
        root.then(action("stop", CacaoBot.INSTANCE::commandStop));
        root.then(action("pause", CacaoBot.INSTANCE::commandPause));
        root.then(action("resume", CacaoBot.INSTANCE::commandResume));
        root.then(action("status", CacaoBot.INSTANCE::commandStatus));
        root.then(action("chest", CacaoBot.INSTANCE::commandChest));
        root.then(action("clear", CacaoBot.INSTANCE::commandClear));
        root.then(action("settings", CacaoBot.INSTANCE::commandSettings));
        return root;
    }

    private static LiteralArgumentBuilder<Object> action(String name, Runnable action) {
        return LiteralArgumentBuilder.<Object>literal(name).executes(context -> { action.run(); return 1; });
    }
}
