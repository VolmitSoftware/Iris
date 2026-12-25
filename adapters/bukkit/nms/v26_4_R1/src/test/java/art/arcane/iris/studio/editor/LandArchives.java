package art.arcane.iris.studio.editor;

import com.google.gson.JsonElement;

import java.io.IOException;
import java.util.SortedMap;

/** Opens the archive of the Studio link to tests of other packages. */
public final class LandArchives {
    private LandArchives() {
    }

    public static byte[] of(SortedMap<String, JsonElement> files) throws IOException {
        return StudioLand.archive(files);
    }
}
