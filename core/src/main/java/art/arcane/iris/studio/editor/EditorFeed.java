package art.arcane.iris.studio.editor;

import art.arcane.volmlib.util.editor.EditorTokens;
import art.arcane.volmlib.util.editor.service.EditorStreams;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** The events of one stream: only what its pairing may see, and only when it differs from what was sent last. */
final class EditorFeed implements EditorStreams.Feed {
    private final EditorTokens.Token<IrisEditorScope> token;
    private final String pack;
    private final Runnable closed;
    private String revision;
    private JsonArray packs;
    private JsonObject monitor;

    /** {@code pack} is null for a stream that names none, {@code revision} until the pack was read once. */
    EditorFeed(EditorTokens.Token<IrisEditorScope> token, String pack, String revision, JsonArray packs, JsonObject monitor, Runnable closed) {
        this.token = token;
        this.pack = pack;
        this.closed = closed;
        this.revision = revision;
        this.packs = packs;
        this.monitor = monitor;
    }

    @Override
    public JsonObject take(JsonObject event) {
        return switch (event.get("type").getAsString()) {
            case "pack" -> pack(event);
            case "packs" -> packs(event);
            case "monitor" -> monitor(event);
            default -> null;
        };
    }

    private JsonObject pack(JsonObject event) {
        String next = event.get("revision").getAsString();
        if (!event.get("pack").getAsString().equals(pack) || next.equals(revision)) {
            return null;
        }
        revision = next;
        return event.deepCopy();
    }

    private JsonObject packs(JsonObject event) {
        JsonArray reached = EditorMonitor.reached(event.getAsJsonArray("packs"), token);
        if (reached.equals(packs)) {
            return null;
        }
        packs = reached;
        JsonObject frame = new JsonObject();
        frame.addProperty("type", "packs");
        frame.add("packs", reached.deepCopy());
        return frame;
    }

    private JsonObject monitor(JsonObject event) {
        if (!token.has(IrisEditorScope.MONITOR)) {
            return null;
        }
        JsonObject shown = EditorMonitor.shown(event, token);
        JsonObject state = shown.deepCopy();
        state.remove("type");
        if (state.equals(monitor)) {
            return null;
        }
        monitor = state;
        return shown;
    }

    @Override
    public void closed() {
        if (pack != null) {
            closed.run();
        }
    }
}
