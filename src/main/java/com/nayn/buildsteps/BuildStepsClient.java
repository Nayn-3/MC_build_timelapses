package com.nayn.buildsteps;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BuildStepsClient implements ClientModInitializer {

    public static final String MOD_ID = "buildsteps";
    public static final Logger LOGGER = LoggerFactory.getLogger("Build Steps");

    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "keybind"));
    public static KeyMapping exportKey;

    @Override
    public void onInitializeClient() {
        exportKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("buildsteps.keybind.export",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F9, CATEGORY));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommands.literal("buildsteps")
                .then(ClientCommands.literal("export").executes(ctx -> {
                    CaptureSession.start();
                    return 1;
                }))
                .then(ClientCommands.literal("cancel").executes(ctx -> {
                    CaptureSession.cancel();
                    return 1;
                })));
        });
    }

    /** Called at the start of every client frame by MinecraftMixin. */
    public static void onFrame() {
        if (exportKey != null) {
            while (exportKey.consumeClick()) {
                if (CaptureSession.isRunning()) {
                    CaptureSession.cancel();
                } else {
                    CaptureSession.start();
                }
            }
        }
        CaptureSession.onFrame();
    }

}
