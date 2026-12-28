package art.arcane.iris.studio.editor;

import art.arcane.iris.Iris;
import art.arcane.iris.platform.bukkit.plugin.IrisService;
import art.arcane.iris.world.task.J;

/** The editor of a plugin server. */
public final class EditorSVC implements IrisService {
    private volatile IrisEditor editor;

    /** Null until the worlds and the other plugins are there. */
    public IrisEditor editor() {
        return editor;
    }

    @Override
    public void onEnable() {
        J.s(() -> {
            IrisEditor opened = new IrisEditor(new BukkitEditorHost(), Iris.instance.getDataFolder().toPath(), new BukkitStudios(), new BukkitServerContent());
            editor = opened;
            // Services stop after the worlds, which is too late for a browser to hear why.
            Iris.instance.closeOnStop(this::close);
            Thread.ofVirtual().name("Iris-editor-start").start(opened::start);
        });
    }

    @Override
    public void onDisable() {
        close();
    }

    private synchronized void close() {
        IrisEditor running = editor;
        editor = null;
        if (running != null) {
            running.close();
        }
    }
}
