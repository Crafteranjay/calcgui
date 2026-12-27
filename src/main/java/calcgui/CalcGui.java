package calcgui;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import org.lwjgl.sdl.SDLScancode;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

public class CalcGui implements ClientModInitializer {
    // Private copy of /calc that only this mod can run
    private static CommandDispatcher<FabricClientCommandSource> engine;

    @Override
    public void onInitializeClient() {
        // Run after CalcMod has registered /calc, then move it out of chat
        Identifier late = Identifier.fromNamespaceAndPath("calcgui", "late");
        ClientCommandRegistrationCallback.EVENT.addPhaseOrdering(Event.DEFAULT_PHASE, late);
        ClientCommandRegistrationCallback.EVENT.register(late, (dispatcher, registry) -> {
            CommandNode<FabricClientCommandSource> calc = dispatcher.getRoot().getChild("calc");
            if (calc == null) return;
            engine = new CommandDispatcher<>();
            engine.getRoot().addChild(calc);
            remove(dispatcher.getRoot(), "calc");
        });

        KeyMapping open = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.calcgui.open", InputConstants.Type.KEYBOARD, SDLScancode.SDL_SCANCODE_K, KeyMapping.Category.MISC));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (open.consumeClick()) client.gui.setScreen(new CalcScreen());
        });
    }

    private static void remove(CommandNode<?> root, String name) {
        try {
            for (String mapName : new String[]{"children", "literals"}) {
                Field field = CommandNode.class.getDeclaredField(mapName);
                field.setAccessible(true);
                ((Map<?, ?>) field.get(root)).remove(name);
            }
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Could not hide /calc", e);
        }
    }

    /** Runs a calc command and returns what it would have printed in chat. */
    static List<Component> run(String args) {
        List<Component> out = new ArrayList<>();
        Minecraft client = Minecraft.getInstance();
        if (engine == null || client.getConnection() == null) {
            out.add(Component.literal("§cCalcMod is not ready. Rejoin the world."));
            return out;
        }
        Object real = client.getConnection().getSuggestionsProvider();
        FabricClientCommandSource source = (FabricClientCommandSource) Proxy.newProxyInstance(
                FabricClientCommandSource.class.getClassLoader(),
                new Class<?>[]{FabricClientCommandSource.class},
                (proxy, method, params) -> {
                    String n = method.getName();
                    if ((n.equals("sendFeedback") || n.equals("sendError")) && params[0] instanceof Component text) {
                        out.add(text);
                        return null;
                    }
                    try {
                        return method.invoke(real, params);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        try {
            engine.execute(("calc " + args).trim(), source);
        } catch (NoSuchElementException e) {
            out.add(Component.literal("§cNo recipe found. Is it unlocked in your recipe book?"));
        } catch (NullPointerException e) {
            out.add(Component.literal("§cCalcMod failed on this one. Try a lower depth."));
        } catch (Exception e) {
            out.add(Component.literal("§cCheck your input: " + e.getMessage()));
        }
        return out;
    }
}
