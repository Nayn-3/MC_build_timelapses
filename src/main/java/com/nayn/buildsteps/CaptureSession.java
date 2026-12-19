package com.nayn.buildsteps;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.moulberry.flashback.Flashback;
import com.moulberry.flashback.combo_options.MarkerColour;
import com.moulberry.flashback.combo_options.VideoCodec;
import com.moulberry.flashback.combo_options.VideoContainer;
import com.moulberry.flashback.configuration.FlashbackConfigV1;
import com.moulberry.flashback.exporting.ExportJob;
import com.moulberry.flashback.exporting.ExportSettings;
import com.moulberry.flashback.playback.ReplayServer;
import com.moulberry.flashback.record.FlashbackMeta;
import com.moulberry.flashback.state.EditorState;
import com.moulberry.flashback.state.EditorStateManager;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Drives one screenshot export per planned capture, one after the other, using Flashback's own
 * screenshot export (same settings as File > Export Screenshot), then writes steps.json.
 */
public final class CaptureSession {

    public static final String FOLDER_PREFIX = "buildsteps_";

    private static CaptureSession current = null;
    private static boolean startRequested = false;

    private final ReplayServer server;
    private final List<StepPlanner.Capture> captures;
    private final List<ReplayScanner.BlockChange> changes;
    private final Path outputDir;
    private final EditorState editorState;
    private final Vec3 cameraPosition;
    private final float cameraYaw;
    private final float cameraPitch;
    private final int resolutionX;
    private final int resolutionY;
    private final int bigStepColour;

    private final Map<BlockPos, BlockState> initialStates = new HashMap<>();
    private int index = 0;
    private boolean cancelled = false;

    private CaptureSession(ReplayServer server, List<StepPlanner.Capture> captures, List<ReplayScanner.BlockChange> changes,
                           Path outputDir, EditorState editorState, Vec3 cameraPosition, float cameraYaw, float cameraPitch,
                           int resolutionX, int resolutionY, int bigStepColour) {
        this.server = server;
        this.captures = captures;
        this.changes = changes;
        this.outputDir = outputDir;
        this.editorState = editorState;
        this.cameraPosition = cameraPosition;
        this.cameraYaw = cameraYaw;
        this.cameraPitch = cameraPitch;
        this.resolutionX = resolutionX;
        this.resolutionY = resolutionY;
        this.bigStepColour = bigStepColour;
    }

    public static boolean isRunning() {
        return current != null;
    }

    public static void start() {
        Minecraft mc = Minecraft.getInstance();

        if (current != null) {
            message(Component.translatable("buildsteps.already_running").withStyle(ChatFormatting.RED));
            return;
        }
        if (!Flashback.isInReplay() || Flashback.getReplayServer() == null || mc.player == null || mc.level == null) {
            message(Component.translatable("buildsteps.not_in_replay").withStyle(ChatFormatting.RED));
            return;
        }
        if (Flashback.EXPORT_JOB != null) {
            message(Component.translatable("buildsteps.export_busy").withStyle(ChatFormatting.RED));
            return;
        }
        if (mc.getWindow().isFullscreen()) {
            message(Component.translatable("buildsteps.fullscreen").withStyle(ChatFormatting.RED));
            return;
        }
        EditorState editorState = EditorStateManager.getCurrent();
        if (editorState == null) {
            message(Component.translatable("buildsteps.not_in_replay").withStyle(ChatFormatting.RED));
            return;
        }

        ReplayServer server = Flashback.getReplayServer();
        FlashbackMeta meta = server.getMetadata();
        FlashbackConfigV1 config = Flashback.getConfig();

        List<ReplayScanner.BlockChange> changes;
        try {
            changes = ReplayScanner.scan(server);
        } catch (Exception e) {
            BuildStepsClient.LOGGER.error("Failed to read replay", e);
            message(Component.translatable("buildsteps.scan_failed", String.valueOf(e.getMessage())).withStyle(ChatFormatting.RED));
            return;
        }

        int bigStepColour = markerColour(config.marker.markerOptions2);
        if ((bigStepColour & 0xFFFFFF) == (markerColour(config.marker.markerOptions1) & 0xFFFFFF)) {
            message(Component.translatable("buildsteps.same_colours").withStyle(ChatFormatting.YELLOW));
        }

        List<StepPlanner.Capture> captures = StepPlanner.plan(meta.replayMarkers, changes, server.getTotalReplayTicks(), bigStepColour);
        if (captures.size() < 2) {
            message(Component.translatable("buildsteps.no_steps", changes.size(), meta.replayMarkers.size()).withStyle(ChatFormatting.RED));
            return;
        }

        int[] resolution = config.internalExport.resolution;
        int resX = resolution != null && resolution.length == 2 ? Math.max(1, resolution[0]) : 2160;
        int resY = resolution != null && resolution.length == 2 ? Math.max(1, resolution[1]) : 3840;

        Path outputDir;
        try {
            outputDir = createOutputDir(config, meta);
        } catch (IOException e) {
            BuildStepsClient.LOGGER.error("Failed to create output folder", e);
            message(Component.translatable("buildsteps.io_failed", String.valueOf(e.getMessage())).withStyle(ChatFormatting.RED));
            return;
        }

        current = new CaptureSession(server, captures, changes, outputDir, editorState.copyWithoutKeyframes(),
            mc.player.position(), mc.player.getYRot(), mc.player.getXRot(), resX, resY, bigStepColour);

        message(Component.translatable("buildsteps.started", captures.size(), resX, resY, outputDir.toString()).withStyle(ChatFormatting.GREEN));
        current.startJob();
    }

    public static void cancel() {
        if (current != null) {
            current.cancelled = true;
            message(Component.translatable("buildsteps.cancelling").withStyle(ChatFormatting.YELLOW));
        }
    }

    /** Starts at the next frame: safe to call while the Flashback UI is being drawn. */
    public static void requestStart() {
        startRequested = true;
    }

    /** Called at the start of every client frame. */
    public static void onFrame() {
        if (startRequested) {
            startRequested = false;
            start();
        }
        if (current != null) {
            current.update();
        }
    }

    private void update() {
        if (Flashback.EXPORT_JOB != null) {
            return; // current screenshot not finished yet
        }

        if (!Flashback.isInReplay() || Flashback.getReplayServer() != this.server) {
            current = null;
            return;
        }

        if (this.index == 0) {
            this.readInitialStates();
        }

        Path expected = this.imagePath(this.index);
        if (!Files.exists(expected)) {
            BuildStepsClient.LOGGER.warn("Screenshot {} was not written", expected);
        }

        this.index += 1;

        if (this.cancelled) {
            message(Component.translatable("buildsteps.cancelled", this.index, this.captures.size()).withStyle(ChatFormatting.YELLOW));
            this.writeStepsJson(this.index);
            current = null;
            return;
        }

        if (this.index < this.captures.size()) {
            if (this.index % 5 == 0) {
                message(Component.translatable("buildsteps.progress", this.index, this.captures.size()));
            }
            this.startJob();
        } else {
            this.writeStepsJson(this.captures.size());
            message(Component.translatable("buildsteps.done", this.captures.size(), this.outputDir.toString()).withStyle(ChatFormatting.GREEN));
            current = null;
            BuildStepsWindow.refreshExports(this.outputDir);
            if (MontageOptions.get().autoMontage && !MontageRunner.isRunning()) {
                MontageRunner.start(this.outputDir);
                message(Component.translatable("buildsteps.montage_started"));
            }
        }
    }

    private void startJob() {
        FlashbackConfigV1 config = Flashback.getConfig();
        int tick = this.captures.get(this.index).tick();

        boolean transparent = config.internalExport.transparentBackground && !this.editorState.replayVisuals.renderSky;
        VideoCodec codec = VideoContainer.PNG_SEQUENCE.getSupportedVideoCodecs(transparent)[0];
        String encoder = codec.getEncoders()[0];
        float orthoZoom = config.internalExport.orthographicZoom != null && config.internalExport.orthographicZoom.length > 0
            ? config.internalExport.orthographicZoom[0] : 1.0f;

        ExportSettings settings = new ExportSettings(null, this.editorState.copyWithoutKeyframes(),
            this.cameraPosition, this.cameraYaw, this.cameraPitch,
            this.resolutionX, this.resolutionY, tick, tick,
            config.internalExport.projection, orthoZoom,
            1, false, false,
            VideoContainer.PNG_SEQUENCE, codec, encoder, 0, transparent, config.internalExport.ssaa, config.internalExport.noGui,
            false, null,
            this.imagePath(this.index), null);

        Flashback.EXPORT_JOB = new ExportJob(settings);
    }

    private Path imagePath(int i) {
        return this.outputDir.resolve(String.format("step_%03d.png", i));
    }

    /** The world is now exactly at the first capture: remember what every block that will change looked like. */
    private void readInitialStates() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        int startTick = this.captures.getFirst().tick();
        for (ReplayScanner.BlockChange change : this.changes) {
            if (change.tick() > startTick) {
                this.initialStates.computeIfAbsent(change.pos(), pos -> mc.level.getBlockState(pos));
            }
        }
    }

    private void writeStepsJson(int imageCount) {
        JsonObject root = new JsonObject();
        FlashbackMeta meta = this.server.getMetadata();
        root.addProperty("replay", meta.name);
        root.addProperty("world", meta.worldName);
        root.addProperty("version", 1);
        JsonArray res = new JsonArray();
        res.add(this.resolutionX);
        res.add(this.resolutionY);
        root.add("resolution", res);
        root.addProperty("bigStepMarkerColour", String.format("#%06X", this.bigStepColour & 0xFFFFFF));
        root.addProperty("order", "replay order: image 0 is the full build, the last image is the most broken. Reverse it for the video.");

        JsonArray images = new JsonArray();
        for (int i = 0; i < imageCount; i++) {
            StepPlanner.Capture capture = this.captures.get(i);
            JsonObject image = new JsonObject();
            image.addProperty("index", i);
            image.addProperty("file", this.imagePath(i).getFileName().toString());
            image.addProperty("tick", capture.tick());
            image.addProperty("kind", capture.kind().name().toLowerCase());
            if (capture.markerTick() >= 0) {
                image.addProperty("markerTick", capture.markerTick());
                image.addProperty("markerColour", String.format("#%06X", capture.markerColour() & 0xFFFFFF));
                if (capture.markerDescription() != null) {
                    image.addProperty("markerDescription", capture.markerDescription());
                }
            }
            images.add(image);
        }
        root.add("images", images);

        // Replay the block changes between consecutive images
        Map<BlockPos, BlockState> world = new HashMap<>(this.initialStates);
        JsonArray transitions = new JsonArray();
        int changeIndex = 0;
        while (changeIndex < this.changes.size() && this.changes.get(changeIndex).tick() <= this.captures.getFirst().tick()) {
            changeIndex++;
        }

        String previousMainBlock = null;
        for (int i = 0; i + 1 < imageCount; i++) {
            int fromTick = this.captures.get(i).tick();
            int toTick = this.captures.get(i + 1).tick();

            Map<Block, Integer> removed = new HashMap<>();
            Map<Block, Integer> placed = new HashMap<>();
            Map<Block, BlockState> sampleState = new HashMap<>();

            while (changeIndex < this.changes.size() && this.changes.get(changeIndex).tick() <= toTick) {
                ReplayScanner.BlockChange change = this.changes.get(changeIndex++);
                BlockState oldState = world.get(change.pos());
                BlockState newState = change.state();
                world.put(change.pos(), newState);
                if (oldState == null || oldState == newState || oldState.getBlock() == newState.getBlock()) {
                    continue;
                }
                // Only count real breaking (block -> air) and placing (air -> block).
                // Block -> other block (dirt turning into grass, etc.) is the world itself, not the player.
                if (!oldState.isAir() && newState.isAir()) {
                    removed.merge(oldState.getBlock(), 1, Integer::sum);
                    sampleState.putIfAbsent(oldState.getBlock(), oldState);
                } else if (oldState.isAir() && !newState.isAir()) {
                    placed.merge(newState.getBlock(), 1, Integer::sum);
                }
            }

            JsonObject transition = new JsonObject();
            transition.addProperty("from", i);
            transition.addProperty("to", i + 1);
            transition.addProperty("fromTick", fromTick);
            transition.addProperty("toTick", toTick);
            transition.addProperty("bigStep", this.captures.get(i + 1).kind() == StepPlanner.Kind.BIG_STEP);
            transition.add("removed", toJson(removed));
            transition.add("placed", toJson(placed));

            Block main = removed.entrySet().stream().max(Comparator.comparingInt(Map.Entry::getValue)).map(Map.Entry::getKey).orElse(null);
            if (main != null) {
                String mainId = BuiltInRegistries.BLOCK.getKey(main).toString();
                transition.addProperty("mainBlock", mainId);
                transition.addProperty("placeSound", sampleState.get(main).getSoundType().getPlaceSound().location().toString());
                transition.addProperty("mainBlockChanged", previousMainBlock != null && !previousMainBlock.equals(mainId));
                previousMainBlock = mainId;
            }
            transitions.add(transition);
        }
        root.add("transitions", transitions);

        Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        try {
            Files.writeString(this.outputDir.resolve("steps.json"), gson.toJson(root), StandardCharsets.UTF_8);
        } catch (IOException e) {
            BuildStepsClient.LOGGER.error("Failed to write steps.json", e);
            message(Component.translatable("buildsteps.io_failed", String.valueOf(e.getMessage())).withStyle(ChatFormatting.RED));
        }
    }

    private static JsonObject toJson(Map<Block, Integer> counts) {
        JsonObject object = new JsonObject();
        counts.entrySet().stream()
            .sorted(Map.Entry.<Block, Integer>comparingByValue().reversed())
            .forEach(e -> object.addProperty(BuiltInRegistries.BLOCK.getKey(e.getKey()).toString(), e.getValue()));
        return object;
    }

    private static Path exportBase(FlashbackConfigV1 config) {
        String configured = config.internalExport.defaultExportPath;
        if (configured != null && !configured.isBlank() && Files.isDirectory(Path.of(configured))) {
            return Path.of(configured);
        }
        return FabricLoader.getInstance().getGameDir();
    }

    /** Every finished export found in the Flashback export folder and in the game folder, latest first. */
    public static List<Path> findExports() {
        Set<Path> found = new LinkedHashSet<>();
        for (Path base : List.of(exportBase(Flashback.getConfig()), FabricLoader.getInstance().getGameDir())) {
            try (DirectoryStream<Path> dirs = Files.newDirectoryStream(base.toAbsolutePath().normalize(), FOLDER_PREFIX + "*")) {
                for (Path dir : dirs) {
                    if (Files.exists(dir.resolve("steps.json"))) {
                        found.add(dir);
                    }
                }
            } catch (IOException e) {
                BuildStepsClient.LOGGER.warn("Could not list exports in {}", base, e);
            }
        }
        List<Path> exports = new ArrayList<>(found);
        exports.sort(Comparator.comparingLong((Path dir) -> dir.resolve("steps.json").toFile().lastModified()).reversed());
        return exports;
    }

    private static Path createOutputDir(FlashbackConfigV1 config, FlashbackMeta meta) throws IOException {
        Path base = exportBase(config);
        String name = meta.name == null || meta.name.isBlank() ? "replay" : meta.name.replaceAll("[^A-Za-z0-9._-]+", "_");
        String time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
        Path dir = base.toAbsolutePath().normalize().resolve(FOLDER_PREFIX + name + "_" + time);
        Files.createDirectories(dir);
        return dir;
    }

    static int markerColour(FlashbackConfigV1.SubcategoryMarker.SubcategoryMarkerOptions options) {
        if (options.color == MarkerColour.CUSTOM_RGB) {
            String custom = options.customRGB == null ? "" : options.customRGB.replaceAll("[^0-9a-fA-F]", "");
            return custom.isEmpty() ? 0 : (int) Long.parseLong(custom, 16);
        }
        return options.color.colour;
    }

    static void message(Component component) {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.hud.getChat().addClientSystemMessage(Component.literal("[Build Steps] ").withStyle(ChatFormatting.GOLD).append(component));
    }

}
