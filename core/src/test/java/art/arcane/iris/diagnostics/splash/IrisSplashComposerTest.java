package art.arcane.iris.diagnostics.splash;

import art.arcane.iris.diagnostics.BuildChannel;
import art.arcane.iris.diagnostics.BuildIdentity;
import art.arcane.iris.pack.BuiltInPackUpdates;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class IrisSplashComposerTest {
    private static final String COMMIT = "df31f1e2e5f1c0a8d4b7e9f6a3c2b1d0e9f8a7b6";
    private static final int TITLE_ROW = 0;
    private static final int VERSION_ROW = 1;
    private static final int COMMIT_ROW = 6;

    private static BuildIdentity release() {
        return new BuildIdentity(BuildChannel.RELEASE, COMMIT, "production", "master", true);
    }

    private static BuildIdentity development(boolean dirty) {
        return new BuildIdentity(BuildChannel.DEVELOPMENT, COMMIT, "development", "t3/qol-changes", dirty);
    }

    private static String[] plainInfo(BuildIdentity build) {
        return IrisSplashComposer.composeInfo("4.3.0-26.2", "Paper 26.2", IrisSplashComposer.InfoStyle.PLAIN, build, List.of());
    }

    @Test
    public void releaseBuildKeepsItsTitleAndCommitRow() {
        String[] info = plainInfo(release());

        assertEquals(" Iris, Dimension Engine [4.3]", info[TITLE_ROW]);
        assertEquals(" Version       4.3.0-26.2", info[VERSION_ROW]);
        assertEquals(" Commit        df31f1e/production", info[COMMIT_ROW]);
    }

    @Test
    public void developmentBuildShowsTagVersionMarkAndDirtyCommitOnly() {
        String[] info = plainInfo(development(true));

        assertEquals(" Iris, Dimension Engine [4.3 DEV]", info[TITLE_ROW]);
        assertEquals(" Version       4.3.0-26.2 (dev)", info[VERSION_ROW]);
        assertEquals(" Commit        df31f1e+dirty", info[COMMIT_ROW]);
    }

    @Test
    public void cleanDevelopmentBuildShowsTheBareCommit() {
        String[] info = plainInfo(development(false));

        assertEquals(" Commit        df31f1e", info[COMMIT_ROW]);
    }

    @Test
    public void updateLinesNameOnlyOutdatedPacks() {
        List<IrisSplashPackScanner.SplashPackMetadata> packs = List.of(
                new IrisSplashPackScanner.SplashPackMetadata("custom", "7"),
                new IrisSplashPackScanner.SplashPackMetadata("overworld", "4009"),
                new IrisSplashPackScanner.SplashPackMetadata("underworld", "1012"));
        assertEquals(List.of(
                        "  Pack overworld v4010 is available. You have v4009.",
                        "└ Update it:",
                        "    /iris download pack=overworld overwrite=true"),
                IrisSplashComposer.composeUpdateLines(packs, Map.of(
                        "overworld", new BuiltInPackUpdates.Update("4010"),
                        "underworld", new BuiltInPackUpdates.Update("1012"))).stream()
                        .map(line -> line.replaceAll("§.", ""))
                        .toList());
        assertEquals("custom v7, overworld v4009, underworld v1012", IrisSplashComposer.packSummary(packs));
    }

    @Test
    public void detailRowsFillTheSpareSplashRows() {
        String[] info = IrisSplashComposer.composeInfo("4.0.0-26.2", "Paper 26.2", IrisSplashComposer.InfoStyle.PLAIN,
                List.of(List.of(new IrisSplashComposer.Detail("SIMD", "256-bit"),
                        new IrisSplashComposer.Detail("Injection", "deferred"))));

        assertEquals(11, info.length);
        assertEquals(" SIMD          256-bit   Injection deferred", info[7]);
        assertEquals("", info[10]);
    }

    @Test
    public void composeInfoUsesCurrentVersionWithoutStaleReleaseTag() {
        String[] info = IrisSplashComposer.composeInfo("4.0.0-26.2", "Paper 26.2", IrisSplashComposer.InfoStyle.PLAIN,
                release(), List.of());

        assertEquals(" Iris, Dimension Engine [4.0]", info[0]);
        assertEquals(" Version       4.0.0-26.2", info[1]);
        assertFalse(String.join("\n", info).contains("RC.1.1.6"));
    }

    @Test
    public void onlyHeadlineFactsGetTheHeadlineValueStyle() {
        IrisSplashComposer.InfoStyle marksHeadlines = new IrisSplashComposer.InfoStyle() {
            @Override
            public String headlineValue(String text) {
                return "*" + text;
            }
        };

        String[] info = IrisSplashComposer.composeInfo("4.0.0-26.2", "Paper 26.2", marksHeadlines, release(), List.of());

        assertEquals(" Version       *4.0.0-26.2", info[1]);
        assertEquals(" Web           volmitsoftware.com", info[3]);
        assertEquals(" Server        *Paper 26.2", info[4]);
    }

    @Test
    public void composeInfoShowsWebsiteAndKeepsSplashHeight() {
        String[] info = IrisSplashComposer.composeInfo("4.0.0-26.2", "Paper 26.2", IrisSplashComposer.InfoStyle.PLAIN);

        assertEquals(11, info.length);
        assertEquals(" By            Volmit Software (Arcane Arts)", info[2]);
        assertEquals(" Web           volmitsoftware.com", info[3]);
        assertEquals(" Server        Paper 26.2", info[4]);
    }
}
