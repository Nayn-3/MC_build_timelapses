package com.nayn.buildsteps.mixin;

import com.nayn.buildsteps.BuildStepsClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MinecraftMixin {

    @Inject(method = "runTick", at = @At("HEAD"))
    private void buildsteps$onRunTick(boolean advanceGameTime, CallbackInfo ci) {
        BuildStepsClient.onFrame();
    }

}
