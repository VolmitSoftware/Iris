package art.arcane.iris.world;

import org.junit.Test;

import java.io.File;
import java.util.Optional;

import static org.junit.Assert.assertEquals;

public class DimensionStorageLayoutTest {
    private static final File LEVEL_ROOT = new File("/srv/server/world");

    @Test
    public void readsTheNamespaceAndNestedKeyBelowTheDimensionsDirectory() {
        File dimensionRoot = new File(LEVEL_ROOT, "dimensions/iris/moon/upper");

        assertEquals(Optional.of(new WorldSlotKey("iris", "moon/upper")),
                DimensionStorageLayout.keyOf(LEVEL_ROOT, dimensionRoot));
    }

    @Test
    public void rejectsStorageOutsideTheDimensionsDirectory() {
        assertEquals(Optional.empty(), DimensionStorageLayout.keyOf(LEVEL_ROOT, new File(LEVEL_ROOT, "region")));
        assertEquals(Optional.empty(), DimensionStorageLayout.keyOf(LEVEL_ROOT, new File(LEVEL_ROOT, "dimensions/iris")));
    }

    @Test
    public void rejectsDirectoryNamesThatAreNotValidKeys() {
        File dimensionRoot = new File(LEVEL_ROOT, "dimensions/Iris/moon");

        assertEquals(Optional.empty(), DimensionStorageLayout.keyOf(LEVEL_ROOT, dimensionRoot));
    }
}
