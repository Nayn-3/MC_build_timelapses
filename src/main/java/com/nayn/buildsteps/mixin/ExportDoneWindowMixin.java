package com.nayn.buildsteps.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import com.moulberry.flashback.editor.ui.windows.ExportDoneWindow;
import com.nayn.buildsteps.CaptureSession;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** One "export done" entry per step would fill the screen, and each one keeps a full size image in memory. */
@Mixin(value = ExportDoneWindow.class, remap = false)
public class ExportDoneWindowMixin {

    @Inject(method = "addFinishedExportEntry", at = @At("HEAD"), cancellable = true)
    private static void buildsteps$skipStepEntries(ExportDoneWindow.FinishedExportEntry entry, CallbackInfo ci) {
        if (CaptureSession.isRunning()) {
            NativeImage thumbnail = ((FinishedExportEntryAccessor) (Object) entry).buildsteps$getThumbnail();
            if (thumbnail != null) {
                thumbnail.close();
            }
            ci.cancel();
        }
    }

}
