package art.arcane.iris.studio.editor;

import art.arcane.volmlib.util.editor.service.EditorScope;

/** What a pairing with Iris Studio may do. */
public enum IrisEditorScope implements EditorScope {
    READ("read", "See packs and server content"),
    MONITOR("monitor", "Watch the server"),
    PREGEN("pregen", "Pause, resume and cancel pregeneration"),
    APPLY("apply", "Write changes into packs"),
    APPLY_COMMANDS("apply:commands", "Write files that run console commands");

    private final String wireName;
    private final String words;

    IrisEditorScope(String wireName, String words) {
        this.wireName = wireName;
        this.words = words;
    }

    @Override
    public String wireName() {
        return wireName;
    }

    @Override
    public String words() {
        return words;
    }
}
