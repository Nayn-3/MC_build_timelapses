package com.nayn.buildsteps;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Montage settings, saved in config/buildsteps.json. */
public final class MontageOptions {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static MontageOptions instance;

    public boolean autoMontage = true;
    public boolean preview = true;
    public float duration = 15.0f;
    public float finalHold = 2.0f;
    public float firstWeight = 1.0f;
    public float bigWeight = 2.5f;
    public float changeWeight = 1.5f;
    public float volume = 1.0f;
    public int fps = 30;
    public int seed = 1;
    /** Sound event ending the video, empty for none. */
    public String endSound = "minecraft:entity.item.pickup";
    /** Only needed when they are not found automatically. */
    public String pythonPath = "";
    public String ffmpegPath = "";

    public static MontageOptions get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    /** Back to the default rhythm and sounds (keeps the program paths). */
    public static void reset() {
        MontageOptions fresh = new MontageOptions();
        fresh.pythonPath = get().pythonPath;
        fresh.ffmpegPath = get().ffmpegPath;
        instance = fresh;
        fresh.save();
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("buildsteps.json");
    }

    private static MontageOptions load() {
        if (Files.exists(file())) {
            try {
                MontageOptions options = GSON.fromJson(Files.readString(file(), StandardCharsets.UTF_8), MontageOptions.class);
                if (options != null) {
                    options.sanitize();
                    return options;
                }
            } catch (Exception e) {
                BuildStepsClient.LOGGER.warn("Could not read {}, using defaults", file(), e);
            }
        }
        return new MontageOptions();
    }

    public void save() {
        this.sanitize();
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            BuildStepsClient.LOGGER.warn("Could not save {}", file(), e);
        }
    }

    /** Sliders accept typed values, so keep everything in a range the script can handle. */
    private void sanitize() {
        this.duration = clamp(this.duration, 3.0f, 180.0f, 15.0f);
        this.finalHold = clamp(this.finalHold, 0.1f, this.duration * 0.8f, 2.0f);
        this.firstWeight = clamp(this.firstWeight, 0.1f, 20.0f, 1.0f);
        this.bigWeight = clamp(this.bigWeight, 0.1f, 20.0f, 2.5f);
        this.changeWeight = clamp(this.changeWeight, 0.1f, 20.0f, 1.5f);
        this.volume = clamp(this.volume, 0.0f, 4.0f, 1.0f);
        this.fps = this.fps == 60 ? 60 : 30;
        if (this.endSound == null) this.endSound = "";
        if (this.pythonPath == null) this.pythonPath = "";
        if (this.ffmpegPath == null) this.ffmpegPath = "";
    }

    private static float clamp(float value, float min, float max, float fallback) {
        return Float.isFinite(value) ? Math.max(min, Math.min(max, value)) : fallback;
    }

}
