package vurst.visual.client.modules.impl.utility.minetest;

import net.minecraft.util.math.Box;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Uses the client's existing Render3DUtil through a cached ABI compatibility bridge. */
public final class OreHighlightRenderer {
    private static volatile Method drawBox;
    private static volatile boolean lookupFailed;

    private OreHighlightRenderer() {}

    public static boolean isAvailable() {
        return !lookupFailed;
    }

    public static void drawBox(Box box, int color) {
        if (box == null) return;
        Method rendererMethod = getDrawBox();
        if (rendererMethod == null) return;
        try {
            // line=true, fill=true, depth=false: outline and translucent fill remain visible through walls.
            rendererMethod.invoke(null, box, color, 2.25f, true, true, false);
        } catch (ReflectiveOperationException | IllegalArgumentException | LinkageError ignored) {
        }
    }

    private static Method getDrawBox() {
        Method cached = drawBox;
        if (cached != null || lookupFailed) return cached;
        synchronized (OreHighlightRenderer.class) {
            if (drawBox != null || lookupFailed) return drawBox;
            drawBox = findDrawBoxWithoutInitialization();
            lookupFailed = drawBox == null;
            return drawBox;
        }
    }

    private static Method findDrawBoxWithoutInitialization() {
        try {
            Class<?> renderer = Class.forName("vurst.visual.utility.render.level.Render3DUtil", false,
                OreHighlightRenderer.class.getClassLoader());
            for (Method method : renderer.getDeclaredMethods()) {
                Class<?>[] parameters = method.getParameterTypes();
                if (!method.getName().equals("drawBox") || !Modifier.isStatic(method.getModifiers())
                    || parameters.length != 6 || parameters[1] != int.class || parameters[2] != float.class
                    || parameters[3] != boolean.class || parameters[4] != boolean.class || parameters[5] != boolean.class) continue;
                method.setAccessible(true);
                return method;
            }
        } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
        }
        return null;
    }
}
