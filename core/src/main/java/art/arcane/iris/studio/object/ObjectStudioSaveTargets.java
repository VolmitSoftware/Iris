package art.arcane.iris.studio.object;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.studio.object.ObjectStudioLayout.GridCell;

import java.io.ByteArrayOutputStream;
import java.io.File;

/**
 * Decides where an Object Studio cell is saved and whether its captured content changed since the last save.
 */
public final class ObjectStudioSaveTargets {
    private static final String OBJECTS_FOLDER = "objects";
    private static final String OBJECT_EXTENSION = ".iob";
    private static final long CONTENT_HASH_SEED = 1125899906842597L;

    private ObjectStudioSaveTargets() {
    }

    /**
     * The objects folder of the pack a cell came from. A source that is the engine's own retained pack copy saves to
     * the editable pack source instead, so edits survive the next pack reload.
     */
    public static File objectsFolder(IrisData data, Engine engine) {
        File root = data.getDataFolder();
        if (root == null) return null;
        if (root.toPath().toAbsolutePath().normalize().equals(
                engine.getData().getDataFolder().toPath().toAbsolutePath().normalize())) {
            root = engine.getPackSource().toFile();
        }
        File objects = new File(root, OBJECTS_FOLDER);
        if (!objects.exists()) {
            objects.mkdirs();
        }
        return objects;
    }

    public static File objectFile(File objectsFolder, GridCell cell) {
        if (objectsFolder == null) return null;
        String relative = cell.key().replace('\\', '/');
        return new File(objectsFolder, relative + OBJECT_EXTENSION);
    }

    public static long contentHash(IrisObject snapshot) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            snapshot.write(baos);
            byte[] bytes = baos.toByteArray();
            long h = CONTENT_HASH_SEED;
            for (byte b : bytes) {
                h = 31 * h + b;
            }
            return h;
        } catch (Exception e) {
            IrisLogging.reportError(e);
            return System.nanoTime();
        }
    }
}
