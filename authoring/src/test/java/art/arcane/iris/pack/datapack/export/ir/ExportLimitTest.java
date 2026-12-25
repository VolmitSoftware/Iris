package art.arcane.iris.pack.datapack.export.ir;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ExportLimitTest {
    @Test
    public void everyLimitHasOneSentenceOfItsOwn() {
        Set<String> texts = new HashSet<>();
        for (ExportLimit limit : ExportLimit.values()) {
            assertFalse(limit.name(), limit.text().isBlank() || limit.text().endsWith("."));
            assertTrue(limit.name(), texts.add(limit.text()));
        }
    }
}
