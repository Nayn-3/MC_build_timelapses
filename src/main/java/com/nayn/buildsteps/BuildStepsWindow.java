package com.nayn.buildsteps;

import com.moulberry.flashback.Flashback;
import com.moulberry.flashback.configuration.FlashbackConfigV1;
import com.moulberry.flashback.editor.ui.ImGuiHelper;
import com.moulberry.flashback.editor.ui.ReplayUI;
import imgui.moulberry90.ImGui;
import imgui.moulberry90.ImGuiViewport;
import imgui.moulberry90.flag.ImGuiCond;
import imgui.moulberry90.flag.ImGuiWindowFlags;
import imgui.moulberry90.type.ImBoolean;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Util;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The "Build Steps" window of the Flashback editor: export, montage options, and redoing an existing montage. */
public final class BuildStepsWindow {

    private static final String[] END_SOUNDS = {"minecraft:entity.item.pickup", "minecraft:entity.experience_orb.pickup", ""};
    private static final String[] END_SOUND_KEYS = {"item", "xp", "none"};

    private static final ImBoolean OPEN = new ImBoolean(false);
    private static boolean newlyOpened = false;
    private static List<Path> exports = List.of();
    private static Path selected = null;

    private BuildStepsWindow() {}

    /** Called inside Flashback's main menu bar. */
    public static void renderMenuItem() {
        if (ImGui.menuItem("Build Steps##BuildSteps")) {
            if (OPEN.get()) {
                OPEN.set(false);
            } else {
                open();
            }
        }
    }

    public static void open() {
        OPEN.set(true);
        newlyOpened = true;
        refreshExports(null);
    }

    /** Reloads the list of exports, selecting the given one (or keeping the selection, or the latest). */
    public static void refreshExports(Path select) {
        exports = CaptureSession.findExports();
        if (select != null) {
            selected = select;
        }
        if (selected == null || !exports.contains(selected)) {
            selected = exports.isEmpty() ? null : exports.getFirst();
        }
    }

    public static void render() {
        if (!OPEN.get()) {
            return;
        }

        if (newlyOpened) {
            newlyOpened = false;
            ImGuiViewport viewport = ImGui.getMainViewport();
            ImGui.setNextWindowPos(viewport.getCenterX(), viewport.getCenterY(), ImGuiCond.Appearing, 0.5f, 0.5f);
        }

        if (ImGui.begin("Build Steps###BuildStepsWindow", OPEN, ImGuiWindowFlags.AlwaysAutoResize | ImGuiWindowFlags.NoDocking)) {
            ImGui.pushItemWidth(ReplayUI.scaleUi(220));
            ImGui.pushTextWrapPos(ReplayUI.scaleUi(430));
            renderExport(MontageOptions.get());
            renderOptions(MontageOptions.get());
            renderMontage();
            ImGui.popTextWrapPos();
            ImGui.popItemWidth();
        }
        ImGui.end();
    }

    private static void renderExport(MontageOptions options) {
        ImGuiHelper.separatorWithText(tr("section.export"));
        ImGui.textWrapped(tr("export_hint"));

        FlashbackConfigV1 config = Flashback.getConfig();
        int[] resolution = config.internalExport.resolution;
        if (resolution == null || resolution.length != 2) {
            resolution = new int[]{2160, 3840};
            config.internalExport.resolution = resolution;
        }
        if (ImGuiHelper.inputInt(tr("resolution") + "##BsResolution", resolution)) {
            resolution[0] = Math.max(1, resolution[0]);
            resolution[1] = Math.max(1, resolution[1]);
            config.delayedSaveToDefaultFolder();
        }

        if (ImGui.checkbox(tr("auto_montage") + "##BsAuto", options.autoMontage)) {
            options.autoMontage = !options.autoMontage;
            options.save();
        }

        boolean fullscreen = Minecraft.getInstance().getWindow().isFullscreen();
        if (fullscreen) {
            ImGui.textWrapped(I18n.get("buildsteps.fullscreen"));
        }
        boolean blocked = fullscreen || CaptureSession.isRunning() || MontageRunner.isRunning();
        if (blocked) ImGui.beginDisabled();
        if (ImGui.button(tr("export_button") + "##BsExport")) {
            CaptureSession.requestStart();
        }
        if (blocked) ImGui.endDisabled();
    }

    private static void renderOptions(MontageOptions o) {
        ImGuiHelper.separatorWithText(tr("section.options"));
        boolean changed = false;
        float[] value = new float[1];

        value[0] = o.duration;
        if (ImGui.sliderFloat(tr("duration") + "##BsDuration", value, 5.0f, 60.0f, "%.1f s")) {
            o.duration = value[0];
        }
        changed |= ImGui.isItemDeactivatedAfterEdit();

        value[0] = o.finalHold;
        if (ImGui.sliderFloat(tr("final") + "##BsFinal", value, 0.5f, 6.0f, "%.1f s")) {
            o.finalHold = value[0];
        }
        changed |= ImGui.isItemDeactivatedAfterEdit();

        value[0] = o.bigWeight;
        if (ImGui.sliderFloat(tr("big") + "##BsBig", value, 1.0f, 6.0f, "x%.1f")) {
            o.bigWeight = value[0];
        }
        changed |= ImGui.isItemDeactivatedAfterEdit();
        ImGuiHelper.tooltip(tr("big_tooltip"));

        value[0] = o.changeWeight;
        if (ImGui.sliderFloat(tr("change") + "##BsChange", value, 1.0f, 4.0f, "x%.1f")) {
            o.changeWeight = value[0];
        }
        changed |= ImGui.isItemDeactivatedAfterEdit();
        ImGuiHelper.tooltip(tr("change_tooltip"));

        value[0] = o.firstWeight;
        if (ImGui.sliderFloat(tr("first") + "##BsFirst", value, 0.5f, 6.0f, "x%.1f")) {
            o.firstWeight = value[0];
        }
        changed |= ImGui.isItemDeactivatedAfterEdit();

        value[0] = o.volume * 100.0f;
        if (ImGui.sliderFloat(tr("volume") + "##BsVolume", value, 0.0f, 200.0f, "%.0f%%")) {
            o.volume = value[0] / 100.0f;
        }
        changed |= ImGui.isItemDeactivatedAfterEdit();

        String[] soundNames = new String[END_SOUNDS.length];
        int[] sound = {-1};
        for (int i = 0; i < END_SOUNDS.length; i++) {
            soundNames[i] = tr("end_sound." + END_SOUND_KEYS[i]);
            if (END_SOUNDS[i].equals(o.endSound)) {
                sound[0] = i;
            }
        }
        if (sound[0] < 0) {
            // sound typed by hand in config/buildsteps.json
            ImGui.text(tr("end_sound") + ": " + o.endSound);
        } else if (ImGuiHelper.combo(tr("end_sound") + "##BsEndSound", sound, soundNames)) {
            o.endSound = END_SOUNDS[sound[0]];
            changed = true;
        }

        int[] fps = {o.fps == 60 ? 1 : 0};
        if (ImGuiHelper.combo(tr("fps") + "##BsFps", fps, new String[]{"30", "60"})) {
            o.fps = fps[0] == 1 ? 60 : 30;
            changed = true;
        }

        if (ImGui.checkbox(tr("preview") + "##BsPreview", o.preview)) {
            o.preview = !o.preview;
            changed = true;
        }

        if (ImGui.button(tr("shuffle") + "##BsShuffle")) {
            o.seed = o.seed % 9999 + 1;
            changed = true;
        }
        ImGuiHelper.tooltip(tr("shuffle_tooltip"));
        ImGui.sameLine();
        if (ImGui.button(tr("reset") + "##BsReset")) {
            MontageOptions.reset();
            return;
        }

        if (changed) {
            o.save();
        }
    }

    private static void renderMontage() {
        ImGuiHelper.separatorWithText(tr("section.montage"));
        if (selected == null) {
            ImGui.textWrapped(tr("no_export"));
        } else {
            String[] names = new String[exports.size()];
            for (int i = 0; i < names.length; i++) {
                names[i] = exports.get(i).getFileName().toString().substring(CaptureSession.FOLDER_PREFIX.length());
            }
            int[] index = {Math.max(0, exports.indexOf(selected))};
            if (ImGuiHelper.combo(tr("existing") + "##BsExisting", index, names)) {
                selected = exports.get(index[0]);
            }

            boolean blocked = MontageRunner.isRunning() || CaptureSession.isRunning();
            if (blocked) ImGui.beginDisabled();
            if (ImGui.button(tr("redo") + "##BsRedo")) {
                MontageRunner.start(selected);
            }
            if (blocked) ImGui.endDisabled();
            ImGuiHelper.tooltip(tr("redo_tooltip"));

            Path montage = selected.resolve("montage");
            Path preview = montage.resolve("preview.mp4");
            ImGui.sameLine();
            if (ImGui.button(tr("open_folder") + "##BsFolder")) {
                Util.getPlatform().openPath(Files.isDirectory(montage) ? montage : selected);
            }
            if (!blocked && Files.exists(preview)) {
                ImGui.sameLine();
                if (ImGui.button(tr("open_preview") + "##BsOpenPreview")) {
                    Util.getPlatform().openPath(preview);
                }
            }
        }

        MontageRunner.Status status = MontageRunner.status();
        switch (status.state()) {
            case RUNNING -> ImGui.textWrapped(tr("status.running"));
            case DONE -> ImGui.textWrapped(tr("status.done"));
            case FAILED -> ImGui.textWrapped(tr("status.failed") + " " + status.error());
            case IDLE -> {}
        }
    }

    private static String tr(String key) {
        return I18n.get("buildsteps.ui." + key);
    }

}
