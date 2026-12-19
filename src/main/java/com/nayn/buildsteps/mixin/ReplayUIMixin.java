package com.nayn.buildsteps.mixin;

import com.moulberry.flashback.editor.ui.ReplayUI;
import com.nayn.buildsteps.BuildStepsWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ReplayUI.class, remap = false)
public class ReplayUIMixin {

    @Inject(method = "drawOverlayInternal", at = @At(value = "INVOKE",
        target = "Lcom/moulberry/flashback/editor/ui/windows/WindowType;renderAll()V", shift = At.Shift.AFTER))
    private static void buildsteps$renderWindow(CallbackInfo ci) {
        BuildStepsWindow.render();
    }

}
