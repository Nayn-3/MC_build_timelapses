package com.nayn.buildsteps;

import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Runs the bundled montage script (Python + ffmpeg) in the background on an exported folder. */
public final class MontageRunner {

    public enum State { IDLE, RUNNING, DONE, FAILED }

    /** folder = the buildsteps_... folder, error = last lines of the script when it failed. */
    public record Status(State state, Path folder, String error) {}

    private static volatile Status status = new Status(State.IDLE, null, null);

    private MontageRunner() {}

    public static Status status() {
        return status;
    }

    public static boolean isRunning() {
        return status.state() == State.RUNNING;
    }

    /** Must be called from the client thread. */
    public static void start(Path folder) {
        if (isRunning()) {
            return;
        }
        MontageOptions options = MontageOptions.get();
        options.save();
        List<String> arguments = scriptArguments(folder, options);
        String configuredPython = options.pythonPath;

        status = new Status(State.RUNNING, folder, null);
        Thread thread = new Thread(() -> {
            try {
                status = run(folder, configuredPython, arguments);
            } catch (Exception e) {
                BuildStepsClient.LOGGER.error("Montage failed", e);
                status = new Status(State.FAILED, folder, String.valueOf(e.getMessage()));
            }
        }, "Build Steps montage");
        thread.setDaemon(true);
        thread.start();
    }

    private static List<String> scriptArguments(Path folder, MontageOptions o) {
        List<String> args = new ArrayList<>(List.of(
            folder.toAbsolutePath().toString(),
            "--duration", number(o.duration),
            "--fps", Integer.toString(o.fps),
            "--final", number(o.finalHold),
            "--first", number(o.firstWeight),
            "--big", number(o.bigWeight),
            "--change", number(o.changeWeight),
            "--volume", number(o.volume),
            "--seed", Integer.toString(o.seed),
            "--end-sound=" + o.endSound));
        if (!o.preview) {
            args.add("--no-mp4");
        }
        if (!o.ffmpegPath.isBlank()) {
            args.add("--ffmpeg");
            args.add(o.ffmpegPath);
        }

        // The running game knows exactly where its sounds are, whatever the system or launcher
        String assetsDir = launchArgument("assetsDir");
        String assetIndex = launchArgument("assetIndex");
        if (assetsDir != null && assetIndex != null) {
            Path assets = Path.of(assetsDir).toAbsolutePath();
            if (Files.exists(assets.resolve("indexes").resolve(assetIndex + ".json"))) {
                args.addAll(List.of("--assets", assets.toString(), "--asset-index", assetIndex));
            }
        }
        return args;
    }

    private static String number(float value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String launchArgument(String name) {
        String[] args = FabricLoader.getInstance().getLaunchArguments(false);
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--" + name) && i + 1 < args.length) {
                return args[i + 1];
            }
            if (args[i].startsWith("--" + name + "=")) {
                return args[i].substring(name.length() + 3);
            }
        }
        return null;
    }

    private static Status run(Path folder, String configuredPython, List<String> arguments) throws IOException, InterruptedException {
        List<String> python = findPython(configuredPython);
        if (python == null) {
            return new Status(State.FAILED, folder,
                "Python 3.9+ not found. Install it from python.org, or set pythonPath in config/buildsteps.json.");
        }

        List<String> command = new ArrayList<>(python);
        command.addAll(List.of("-I", "-X", "utf8", extractScript().toString()));
        command.addAll(arguments);
        BuildStepsClient.LOGGER.info("Running montage: {}", command);

        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        process.getOutputStream().close();

        List<String> output = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                BuildStepsClient.LOGGER.info("[montage] {}", line);
                if (!line.isBlank()) {
                    output.add(line);
                }
            }
        }

        if (process.waitFor() == 0) {
            return new Status(State.DONE, folder, null);
        }
        List<String> tail = output.subList(Math.max(0, output.size() - 3), output.size());
        return new Status(State.FAILED, folder, tail.isEmpty() ? "exit code " + process.exitValue() : String.join("\n", tail));
    }

    private static Path extractScript() throws IOException {
        Path script = FabricLoader.getInstance().getConfigDir().resolve("buildsteps").resolve("build_montage.py").toAbsolutePath();
        Files.createDirectories(script.getParent());
        try (InputStream in = MontageRunner.class.getResourceAsStream("/buildsteps/build_montage.py")) {
            if (in == null) {
                throw new IOException("Montage script missing from the mod jar");
            }
            Files.copy(in, script, StandardCopyOption.REPLACE_EXISTING);
        }
        return script;
    }

    private static List<String> findPython(String configured) throws InterruptedException {
        List<List<String>> candidates = new ArrayList<>();
        if (!configured.isBlank()) {
            candidates.add(List.of(configured));
        }
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) {
            candidates.add(List.of("python"));
            candidates.add(List.of("py", "-3"));
            String localAppData = System.getenv("LOCALAPPDATA");
            if (localAppData != null) {
                try (DirectoryStream<Path> dirs = Files.newDirectoryStream(Path.of(localAppData, "Programs", "Python"), "Python3*")) {
                    for (Path dir : dirs) {
                        candidates.add(List.of(dir.resolve("python.exe").toString()));
                    }
                } catch (IOException ignored) {
                    // no per-user Python
                }
            }
        } else {
            // Launchers started from the Mac desktop have a reduced PATH
            for (String name : List.of("python3", "/opt/homebrew/bin/python3", "/usr/local/bin/python3", "/usr/bin/python3")) {
                candidates.add(List.of(name));
            }
        }

        for (List<String> candidate : candidates) {
            List<String> check = new ArrayList<>(candidate);
            check.addAll(List.of("-c", "import sys; sys.exit(0 if sys.version_info >= (3, 9) else 1)"));
            try {
                Process process = new ProcessBuilder(check)
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                if (!process.waitFor(15, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                } else if (process.exitValue() == 0) {
                    return candidate;
                }
            } catch (IOException ignored) {
                // not installed under this name
            }
        }
        return null;
    }

}
