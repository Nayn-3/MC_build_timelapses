package com.nayn.buildsteps.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import com.moulberry.flashback.editor.ui.windows.ExportDoneWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ExportDoneWindow.FinishedExportEntry.class, remap = false)
public interface FinishedExportEntryAccessor {

    @Accessor("thumbnail")
    NativeImage buildsteps$getThumbnail();

}
