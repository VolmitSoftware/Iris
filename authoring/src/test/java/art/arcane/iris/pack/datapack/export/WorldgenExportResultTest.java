package art.arcane.iris.pack.datapack.export;

import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import org.junit.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class WorldgenExportResultTest {
    private static final Path OUTPUT = Path.of("exports", "datapacks", "overworld-26.3.zip");

    @Test
    public void exportedResultCarriesOutputAndDiagnostics() {
        List<ExportDiagnostic> diagnostics = new ArrayList<>();
        diagnostics.add(new ExportDiagnostic(ExportLimit.IMAGE_MAP, "overworld", "Image map layer dropped"));
        Map<String, String> loadKeys = new HashMap<>();
        loadKeys.put("iris_export:plains", "Plains");
        WorldgenExportResult result = WorldgenExportResult.exported(OUTPUT, diagnostics, loadKeys);
        diagnostics.clear();
        loadKeys.clear();
        assertTrue(result.isSuccess());
        assertEquals(OUTPUT, result.output());
        assertEquals("", result.message());
        assertEquals(1, result.diagnostics().size());
        assertEquals(Map.of("iris_export:plains", "Plains"), result.loadKeyByBiomeId());
    }

    @Test
    public void exportedResultRequiresOutput() {
        assertThrows(NullPointerException.class, () -> WorldgenExportResult.exported(null, List.of(), Map.of()));
    }

    @Test
    public void failedResultKeepsMessage() {
        WorldgenExportResult result = WorldgenExportResult.failed("Pack is invalid");
        assertFalse(result.isSuccess());
        assertNull(result.output());
        assertEquals("Pack is invalid", result.message());
        assertTrue(result.diagnostics().isEmpty());
        assertTrue(result.loadKeyByBiomeId().isEmpty());
    }
}
