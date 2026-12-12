package art.arcane.iris.diagnostics;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.localization.ChatReport.Emphasis;
import art.arcane.iris.localization.ChatReport.ValuePart;
import art.arcane.iris.pack.PackValidationResult;
import com.google.gson.Gson;
import org.junit.Test;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BuildFactsTest {
    private static final String COMMIT = "df31f1e2e5f1c0a8d4b7e9f6a3c2b1d0e9f8a7b6";

    private static boolean flagged(DiagnosticFact fact, String text) {
        return fact.value().contains(ValuePart.warning(text));
    }

    private static boolean anyFlagged(DiagnosticFact fact) {
        return fact.value().stream().anyMatch(part -> part.emphasis() == Emphasis.WARNING);
    }

    @Test
    public void developmentTitleNamesCommitDirtyMarkAndBranch() {
        assertEquals("Dev build df31f1e+dirty on t3/qol-changes", BuildFacts.title(
                new BuildIdentity(BuildChannel.DEVELOPMENT, COMMIT, "development", "t3/qol-changes", true)));
        assertEquals("Dev build df31f1e", BuildFacts.title(
                new BuildIdentity(BuildChannel.DEVELOPMENT, COMMIT, "development", "", false)));
    }

    @Test
    public void releaseTitleNamesCommitAndEnvironment() {
        assertEquals("Build df31f1e/production", BuildFacts.title(
                new BuildIdentity(BuildChannel.RELEASE, COMMIT, "production", "master", true)));
    }

    @Test
    public void jarShowsPathAndDeployAgeAsAnAside() {
        DiagnosticFact jar = BuildFacts.jar(new BuildFacts.Jar("plugins/Iris.jar", Optional.of(Duration.ofSeconds(36)), List.of())).orElseThrow();

        assertEquals("plugins/Iris.jar, deployed 36s ago", jar.plainValue());
        assertTrue(jar.value().contains(ValuePart.muted("deployed 36s ago")));
        assertFalse(anyFlagged(jar));
    }

    @Test
    public void secondIrisJarInPluginsIsFlagged() {
        DiagnosticFact jar = BuildFacts.jar(new BuildFacts.Jar("plugins/Iris.jar", Optional.empty(),
                List.of("Iris-4.3.7.jar"))).orElseThrow();

        assertEquals("plugins/Iris.jar, also Iris-4.3.7.jar", jar.plainValue());
        assertTrue(flagged(jar, "also Iris-4.3.7.jar"));
    }

    @Test
    public void volmLibStampNamesLocalCheckoutCommit() {
        Properties local = new Properties();
        local.setProperty("source", "local");
        local.setProperty("commit", "8b1775086e4fdd71685e1808e8401c5739d72d53");
        local.setProperty("dirty", "true");
        Properties published = new Properties();
        published.setProperty("source", "published master-SNAPSHOT");

        assertEquals("local @ 8b17750+dirty", BuildFacts.volmLib(local).orElseThrow().plainValue());
        assertEquals("published master-SNAPSHOT", BuildFacts.volmLib(published).orElseThrow().plainValue());
        assertTrue(BuildFacts.volmLib(new Properties()).isEmpty());
    }

    @Test
    public void nativesFlagEverythingThatFellBackToJava() {
        DiagnosticFact healthy = BuildFacts.natives(new BuildFacts.Natives("native", BuildFacts.TerrainProvider.NATIVE, "512-bit")).orElseThrow();
        DiagnosticFact degraded = BuildFacts.natives(new BuildFacts.Natives("java-library-missing", BuildFacts.TerrainProvider.UNBOUND, "scalar")).orElseThrow();

        assertEquals("noise ok, terrain ok, SIMD 512-bit", healthy.plainValue());
        assertFalse(anyFlagged(healthy));
        assertEquals("noise java-library-missing, terrain failed, SIMD scalar", degraded.plainValue());
        assertTrue(flagged(degraded, "noise java-library-missing"));
        assertTrue(flagged(degraded, "terrain failed"));
        assertTrue(flagged(degraded, "SIMD scalar"));
    }

    @Test
    public void settingsListOnlyWhatDiffersFromTheDefaults() {
        IrisSettings changed = new IrisSettings();
        changed.getGeneral().setDebug(true);
        changed.getStudio().setOpenVSCode(false);
        Gson gson = new Gson();

        Map<String, String> changes = BuildFacts.settingChanges(gson.toJsonTree(changed), gson.toJsonTree(new IrisSettings()));

        assertEquals(Map.of("general.debug", "true", "studio.openVSCode", "false"), changes);
        assertEquals("general.debug=true, studio.openVSCode=false", BuildFacts.settings(changes).orElseThrow().plainValue());
    }

    @Test
    public void settingsAreCappedAndDefaultsSaySo() {
        Map<String, String> changes = new LinkedHashMap<>();
        for (int index = 1; index <= 6; index++) {
            changes.put("general.setting" + index, "true");
        }

        String shown = BuildFacts.settings(changes).orElseThrow().plainValue();

        assertTrue(shown, shown.endsWith("general.setting4=true, +2 more"));
        assertEquals("defaults", BuildFacts.settings(Map.of()).orElseThrow().plainValue());
    }

    @Test
    public void checksCountByModeAndNameTheUnstableOnes() {
        Map<String, String> modes = new LinkedHashMap<>();
        modes.put("memory", "stable");
        modes.put("diskSpace", "warning");
        modes.put("java", "stable");
        modes.put("version", "unstable");

        DiagnosticFact checks = BuildFacts.checks(modes).orElseThrow();

        assertEquals("2 ok, 1 warn (diskSpace), 1 failed (version)", checks.plainValue());
        assertTrue(flagged(checks, "1 warn (diskSpace)"));
        assertTrue(flagged(checks, "1 failed (version)"));
    }

    @Test
    public void packsFlagWarningsAndFailuresButNotWaiting() {
        PackValidationResult clean = new PackValidationResult("cavetest", List.of(), List.of(), 0L);
        PackValidationResult warned = new PackValidationResult("riverworld", List.of(), List.of("unknown block"), 0L);
        PackValidationResult broken = new PackValidationResult("broken", List.of("missing dimension"), List.of(), 0L);
        PackValidationResult waiting = new PackValidationResult("natureplanet", List.of("missing block"), List.of(), 0L);

        List<BuildFacts.PackState> states = BuildFacts.packStates(
                Map.of("riverworld", warned, "cavetest", clean, "broken", broken, "natureplanet", waiting),
                result -> result == waiting);
        DiagnosticFact packs = BuildFacts.packs(states).orElseThrow();

        assertEquals("broken failed, cavetest ok, natureplanet waiting, riverworld 1 warning", packs.plainValue());
        assertTrue(flagged(packs, "broken failed"));
        assertTrue(flagged(packs, "riverworld 1 warning"));
        assertTrue(packs.value().contains(ValuePart.muted("natureplanet waiting")));
    }
}
