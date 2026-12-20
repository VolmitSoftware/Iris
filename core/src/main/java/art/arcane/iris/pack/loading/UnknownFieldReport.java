package art.arcane.iris.pack.loading;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.history.GenerationHistoryPaths;
import art.arcane.volmlib.util.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Group reads of the same field in authoring and saved generation copies. */
public final class UnknownFieldReport {
    static final int LIMIT = 512;
    private static final Map<Field, Integer> pending = new LinkedHashMap<>();
    private static ScheduledThreadPoolExecutor timer;

    private UnknownFieldReport() {}

    static synchronized void record(File root, File file, String type, String key, int line, String suggestion) {
        String pack = root == null ? "pack" : resolvePackLabel(root.toPath().toAbsolutePath().normalize());
        Field field = new Field(pack, type, key, relativeLocation(root, file, line), suggestion);
        if (pending.size() == LIMIT && !pending.containsKey(field)) {
            flush();
        }
        pending.merge(field, 1, Integer::sum);
        if (timer == null) {
            timer = new ScheduledThreadPoolExecutor(1, Thread.ofPlatform().daemon().name("Iris field warnings").factory());
            timer.setKeepAliveTime(3, TimeUnit.SECONDS);
            timer.allowCoreThreadTimeOut(true);
            timer.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        }
        if (timer.getQueue().isEmpty()) {
            timer.schedule(UnknownFieldReport::flush, 1500, TimeUnit.MILLISECONDS);
        }
    }

    static synchronized List<String> drain() {
        Map<String, StringBuilder> reports = new LinkedHashMap<>();
        pending.forEach((field, count) -> {
            StringBuilder out = reports.computeIfAbsent(field.pack(), pack ->
                    new StringBuilder("Pack '" + pack + "' contains unknown fields that Iris ignores"));
            out.append("\n  ").append(field.location()).append("  ").append(field.type()).append(" '").append(field.key()).append("'");
            if (field.suggestion() != null) {
                out.append("  Did you mean '").append(field.suggestion()).append("'?");
            }
            if (count > 1) {
                out.append("  (").append(count).append(" occurrences)");
            }
        });
        pending.clear();
        return reports.values().stream().map(StringBuilder::toString).toList();
    }

    private static void flush() {
        drain().forEach(IrisLogging::warn);
    }

    public static synchronized void shutdown() {
        if (timer != null) {
            timer.shutdown();
            timer = null;
        }
        flush();
    }

    private record Field(String pack, String type, String key, String location, String suggestion) {}

    private static String resolvePackLabel(Path dataFolder) {
        Path epochs = ancestor(dataFolder, 2);
        boolean epochSnapshot = GenerationHistoryPaths.LEGACY_PACK_DIRECTORY_NAME.equals(name(dataFolder))
                && GenerationHistoryPaths.EPOCHS_DIRECTORY_NAME.equals(name(epochs));
        if (!epochSnapshot) {
            return name(dataFolder);
        }
        String dimensionKey = epochDimensionKey(dataFolder.getParent().resolve("epoch.json"));
        return dimensionKey != null ? dimensionKey : name(ancestor(epochs, 3));
    }

    private static String epochDimensionKey(Path epochMetadata) {
        try {
            JSONObject contract = new JSONObject(Files.readString(epochMetadata)).optJSONObject("dimensionContract");
            String dimensionKey = contract == null ? "" : contract.optString("dimensionKey", "");
            return dimensionKey.isBlank() ? null : dimensionKey;
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }

    private static Path ancestor(Path path, int levels) {
        Path current = path;
        for (int i = 0; i < levels && current != null; i++) {
            current = current.getParent();
        }
        return current;
    }

    private static String name(Path path) {
        return path == null || path.getFileName() == null ? null : path.getFileName().toString();
    }

    private static String relativeLocation(File dataFolder, File file, int line) {
        String path = file.getPath();
        if (dataFolder != null) {
            Path root = dataFolder.toPath().toAbsolutePath().normalize();
            Path target = file.toPath().toAbsolutePath().normalize();
            if (target.startsWith(root)) {
                path = root.relativize(target).toString().replace(File.separatorChar, '/');
            }
        }
        return line > 0 ? path + ":" + line : path;
    }

}
