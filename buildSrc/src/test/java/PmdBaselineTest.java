import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PmdBaselineTest {
    private static final String SAMPLE_PACKAGE = "art.example";
    private static final String SAMPLE_FILE = "core/src/main/java/art/example/Sample.java";

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void acceptsViolationsThatMatchTheBaseline() throws IOException {
        PmdBaseline accepted = baselineOf(complexity("run()", 20));

        assertTrue(accepted.regressionsIn(reportOf(complexity("run()", 20))).isEmpty());
        assertTrue(accepted.regressionsIn(reportOf(complexity("run()", 16))).isEmpty());
    }

    @Test
    public void reportsNewAndWorsenedViolations() throws IOException {
        PmdBaseline accepted = baselineOf(complexity("run()", 20));

        List<String> regressions = accepted.regressionsIn(reportOf(complexity("run()", 21), complexity("stop()", 16)));

        assertEquals(List.of(
                "worse: CyclomaticComplexity art.example.Sample Sample#run() (20 -> 21)",
                "new: CyclomaticComplexity art.example.Sample Sample#stop() (16)"), regressions);
    }

    @Test
    public void countsRepeatedViolationsOfTheSameSymbol() throws IOException {
        PmdBaseline accepted = baselineOf(emptyCatch("load"));

        List<String> regressions = accepted.regressionsIn(reportOf(emptyCatch("load"), emptyCatch("load")));

        assertEquals(List.of("worse: EmptyCatchBlock art.example.Sample Sample#load (1 -> 2)"), regressions);
    }

    @Test
    public void keepsAcceptingAFileMovedToAnotherModuleUnderTheSamePackage() throws IOException {
        PmdBaseline accepted = baselineOf(complexity("run()", 20));

        PmdBaseline moved = reportAt("adapters/bukkit/plugin/src/main/java/art/example/Sample.java", SAMPLE_PACKAGE,
                complexity("run()", 20));

        assertTrue(accepted.regressionsIn(moved).isEmpty());
    }

    @Test
    public void treatsTheSameTypeNameInAnotherPackageAsNew() throws IOException {
        PmdBaseline accepted = baselineOf(complexity("run()", 20));

        PmdBaseline renamed = reportAt("core/src/main/java/art/other/Sample.java", "art.other", complexity("run()", 20));

        assertEquals(List.of("new: CyclomaticComplexity art.other.Sample Sample#run() (20)"),
                accepted.regressionsIn(renamed));
    }

    @Test
    public void shrinkingDropsFixedEntriesAndLowersImprovedValuesWithoutAddingAny() throws IOException {
        PmdBaseline accepted = baselineOf(complexity("run()", 20), complexity("stop()", 18));

        PmdBaseline shrunk = accepted.shrunkTo(reportOf(complexity("run()", 17), complexity("start()", 30)));

        Path file = temp.getRoot().toPath().resolve("shrunk.tsv");
        shrunk.write(file);
        assertEquals(List.of("CyclomaticComplexity\tart.example.Sample\tSample#run()\t17"), entryLines(file));
    }

    @Test
    public void roundTripsThroughTheCheckedInFormat() throws IOException {
        PmdBaseline accepted = baselineOf(complexity("run()", 20), emptyCatch("load"));
        Path file = temp.getRoot().toPath().resolve("baseline.tsv");

        accepted.write(file);

        assertTrue(PmdBaseline.read(file).sameAs(accepted));
        assertTrue(Files.readString(file).startsWith(PmdBaseline.HEADER));
    }

    private PmdBaseline baselineOf(String... violations) throws IOException {
        return reportOf(violations);
    }

    private PmdBaseline reportOf(String... violations) throws IOException {
        return reportAt(SAMPLE_FILE, SAMPLE_PACKAGE, violations);
    }

    private PmdBaseline reportAt(String sourceFile, String packageName, String... violations) throws IOException {
        File report = temp.newFile();
        Files.writeString(report.toPath(), """
                <?xml version="1.0" encoding="UTF-8"?>
                <pmd xmlns="http://pmd.sourceforge.net/report/2.0.0" version="7.30.0">
                <file name="%s">
                %s
                </file>
                </pmd>
                """.formatted(temp.getRoot().toPath().resolve(sourceFile),
                String.join("\n", violations).replace("PACKAGE", packageName)));
        return PmdBaseline.fromReports(List.of(report));
    }

    private static String complexity(String method, int value) {
        return "<violation rule=\"CyclomaticComplexity\" package=\"PACKAGE\" class=\"Sample\" method=\""
                + method.replace("()", "") + "\">The method '" + method + "' has a cyclomatic complexity of " + value
                + ".</violation>";
    }

    private static String emptyCatch(String method) {
        return "<violation rule=\"EmptyCatchBlock\" package=\"PACKAGE\" class=\"Sample\" method=\"" + method
                + "\">Avoid empty catch blocks</violation>";
    }

    private static List<String> entryLines(Path file) throws IOException {
        return Files.readAllLines(file).stream().filter(line -> !line.startsWith("#") && !line.isBlank()).toList();
    }
}
