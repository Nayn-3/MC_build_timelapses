package com.nayn.buildsteps.mixin;

import com.moulberry.flashback.editor.ui.windows.MainMenuBar;
import com.nayn.buildsteps.BuildStepsWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MainMenuBar.class, remap = false)
public class MainMenuBarMixin {

    @Inject(method = "renderInner", at = @At("TAIL"))
    private static void buildsteps$addMenuItem(CallbackInfo ci) {
        BuildStepsWindow.renderMenuItem();
    }

}
