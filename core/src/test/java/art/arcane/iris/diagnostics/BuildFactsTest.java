package art.arcane.iris.diagnostics;

import art.arcane.iris.pack.PackValidationResult;
import com.google.gson.JsonParser;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.Assert.*;

public class BuildFactsTest {
    @Rule
    public final TemporaryFolder plugins = new TemporaryFolder();

    @Test
    public void possibleDuplicateJarExcludesTheRunningFileAndUnrelatedPlugins() throws Exception {
        var current = plugins.newFile("Iris.jar").toPath();
        plugins.newFile("Iris-older.jar");
        plugins.newFile("IrisTools.jar");
        plugins.newFile("Iris.zip");
        plugins.newFolder("Iris-backup.jar");
        assertEquals(List.of("Iris-older.jar"), BuildFacts.otherIrisJars(current));
    }

    @Test
    public void volmLibNamesItsVersionAndTheCheckoutItWasBuiltFrom() {
        assertEquals("9.8.7.6, published", volmLib(Map.of("version", "9.8.7.6", "source", "published")));
        assertEquals("9.8.7.6, local @ abc+dirty", volmLib(Map.of("version", "9.8.7.6", "source", "local", "commit", "abc", "dirty", "true")));
        assertEquals("9.8.7.6, local @ unknown", volmLib(Map.of("version", "9.8.7.6", "source", "local", "commit", "unknown", "dirty", "unknown")));
    }

    private static String volmLib(Map<String, String> stamp) {
        Properties properties = new Properties();
        properties.putAll(stamp);
        return BuildFacts.volmLib(properties).orElseThrow().plainValue();
    }

    @Test
    public void sharesOnlyKnownScalarOverrides() {
        var changed = JsonParser.parseString("""
                {"general":{"debug":false,"strictContentKeys":true,"token":"secret","disableNMS":"unsafe"},
                 "server":{"password":"secret","pin":123},"pregen":{"saveIntervalMs":5000}}
                """);
        var defaults = JsonParser.parseString("""
                {"general":{"debug":false,"strictContentKeys":false},"pregen":{"saveIntervalMs":30000}}
                """);
        assertEquals(Map.of("general.strictContentKeys", "true", "pregen.saveIntervalMs", "5000"),
                BuildFacts.settingChanges(changed, defaults));
    }

    @Test
    public void affectedPacksStayVisibleWithoutRawErrorsOrLinks() {
        var results = new TreeMap<String, PackValidationResult>();
        for (int i = 0; i < 12; i++) {
            results.put("clean" + i, new PackValidationResult("clean" + i, List.of(), List.of(), 0));
        }
        results.put("waiting", new PackValidationResult("waiting", List.of("private"), List.of(), 0));
        results.put("warning", new PackValidationResult("warning", List.of(), List.of("private"), 0));
        results.put("zoo", new PackValidationResult("zoo", List.of("private"), List.of(), 0));
        var report = BuildFacts.packs(BuildFacts.packStates(results, result -> result.getPackName().equals("waiting")))
                .orElseThrow().plainValue();
        var summary = BuildFacts.packSummary(results, Set.of("waiting"));
        for (String text : List.of(report, summary)) {
            assertTrue(text, text.contains("zoo failed"));
            assertTrue(text, text.contains("waiting waiting"));
            assertTrue(text, text.contains("warning 1 warning"));
            assertFalse(text, text.contains("private"));
        }
        assertTrue(summary, summary.contains("12 clean"));
    }
}
