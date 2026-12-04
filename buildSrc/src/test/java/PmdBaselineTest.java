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
                "worse: CyclomaticComplexity src/Sample.java Sample#run() (20 -> 21)",
                "new: CyclomaticComplexity src/Sample.java Sample#stop() (16)"), regressions);
    }

    @Test
    public void countsRepeatedViolationsOfTheSameSymbol() throws IOException {
        PmdBaseline accepted = baselineOf(emptyCatch("load"));

        List<String> regressions = accepted.regressionsIn(reportOf(emptyCatch("load"), emptyCatch("load")));

        assertEquals(List.of("worse: EmptyCatchBlock src/Sample.java Sample#load (1 -> 2)"), regressions);
    }

    @Test
    public void shrinkingDropsFixedEntriesAndLowersImprovedValuesWithoutAddingAny() throws IOException {
        PmdBaseline accepted = baselineOf(complexity("run()", 20), complexity("stop()", 18));

        PmdBaseline shrunk = accepted.shrunkTo(reportOf(complexity("run()", 17), complexity("start()", 30)));

        Path file = temp.getRoot().toPath().resolve("shrunk.tsv");
        shrunk.write(file);
        assertEquals(List.of("CyclomaticComplexity\tsrc/Sample.java\tSample#run()\t17"), entryLines(file));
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
        Path root = temp.getRoot().toPath();
        File report = temp.newFile();
        Files.writeString(report.toPath(), """
                <?xml version="1.0" encoding="UTF-8"?>
                <pmd xmlns="http://pmd.sourceforge.net/report/2.0.0" version="7.30.0">
                <file name="%s">
                %s
                </file>
                </pmd>
                """.formatted(root.resolve("src/Sample.java"), String.join("\n", violations)));
        return PmdBaseline.fromReports(List.of(report), root);
    }

    private static String complexity(String method, int value) {
        return "<violation rule=\"CyclomaticComplexity\" class=\"Sample\" method=\"" + method.replace("()", "")
                + "\">The method '" + method + "' has a cyclomatic complexity of " + value + ".</violation>";
    }

    private static String emptyCatch(String method) {
        return "<violation rule=\"EmptyCatchBlock\" class=\"Sample\" method=\"" + method
                + "\">Avoid empty catch blocks</violation>";
    }

    private static List<String> entryLines(Path file) throws IOException {
        return Files.readAllLines(file).stream().filter(line -> !line.startsWith("#") && !line.isBlank()).toList();
    }
}
