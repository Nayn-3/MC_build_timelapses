package com.nayn.buildsteps.mixin;

import com.moulberry.flashback.playback.ReplayServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.nio.file.FileSystem;

@Mixin(value = ReplayServer.class, remap = false)
public interface ReplayServerAccessor {

    @Accessor("playbackFileSystem")
    FileSystem buildsteps$getPlaybackFileSystem();

}
