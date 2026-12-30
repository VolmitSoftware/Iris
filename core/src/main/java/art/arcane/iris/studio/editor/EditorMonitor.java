package art.arcane.iris.studio.editor;

import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.iris.world.pregen.PregeneratorJob;
import art.arcane.volmlib.util.editor.EditorTokens;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** What the server and its packs do right now. */
final class EditorMonitor {
    private final OpenStudios studios;

    EditorMonitor(OpenStudios studios) {
        this.studios = studios;
    }

    /** Every pack of the server. {@link #reached} leaves those of one pairing. */
    JsonArray packs(Path workspace) throws IOException {
        List<OpenStudios.Studio> open = studios.list();
        JsonArray packs = new JsonArray();
        for (EditorSnapshot pack : EditorSnapshot.all(workspace)) {
            boolean studio = false;
            for (OpenStudios.Studio each : open) {
                studio |= Files.exists(each.pack()) && Files.isSameFile(pack.root(), each.pack());
            }
            JsonObject entry = new JsonObject();
            entry.addProperty("pack", pack.key());
            entry.addProperty("active", IrisData.hasActiveEngines(pack.root().toFile()));
            entry.addProperty("studio", studio);
            PackValidationResult validation = PackValidationRegistry.get(pack.root());
            if (validation != null) {
                entry.addProperty("validated", validation.getValidatedAtMillis());
                entry.addProperty("errors", validation.getBlockingErrors().size());
                entry.addProperty("warnings", validation.getWarnings().size());
            }
            packs.add(entry);
        }
        return packs;
    }

    static JsonArray reached(JsonArray packs, EditorTokens.Token<IrisEditorScope> token) {
        JsonArray reached = new JsonArray();
        for (JsonElement pack : packs) {
            if (token.reaches(pack.getAsJsonObject().get("pack").getAsString())) {
                reached.add(pack);
            }
        }
        return reached;
    }

    /** With the id and world of a running pregeneration, which {@link #shown} takes out for a pairing without that right. */
    JsonObject now() {
        JsonObject now = new JsonObject();
        now.addProperty("busy", !LifecycleOperationCoordinator.get().isIdle());
        now.addProperty("studio", !studios.list().isEmpty());
        now.add("pregen", pregen());
        return now;
    }

    static JsonObject shown(JsonObject now, EditorTokens.Token<IrisEditorScope> token) {
        JsonObject shown = now.deepCopy();
        if (!token.has(IrisEditorScope.PREGEN) && shown.get("pregen") instanceof JsonObject pregen) {
            pregen.remove("job");
            pregen.remove("world");
        }
        return shown;
    }

    private static double finite(double value) {
        return Double.isFinite(value) ? value : 0;
    }

    static JsonElement pregen() {
        PregeneratorJob running = PregeneratorJob.getInstance();
        if (running == null) {
            return JsonNull.INSTANCE;
        }
        PregeneratorJob.PregenProgress job = running.snapshot();
        JsonObject progress = new JsonObject();
        progress.addProperty("generated", job.generated());
        progress.addProperty("total", job.totalChunks());
        progress.addProperty("pending", job.chunksInFlight());
        progress.addProperty("rate", Double.isFinite(job.chunksPerSecond()) ? job.chunksPerSecond() : 0);
        progress.addProperty("overallRate", finite(job.overallChunksPerSecond()));
        progress.addProperty("rate30", finite(job.thirtySecondChunksPerSecond()));
        progress.addProperty("rate60", finite(job.sixtySecondChunksPerSecond()));
        progress.addProperty("elapsed", job.elapsed());
        progress.addProperty("eta", job.eta());
        progress.addProperty("paused", job.paused());
        progress.addProperty("failed", job.failed());
        progress.addProperty("stopping", running.stopping());
        progress.addProperty("watch", running.watch().toString());
        progress.addProperty("job", running.id());
        progress.addProperty("world", job.worldName());
        return progress;
    }
}
