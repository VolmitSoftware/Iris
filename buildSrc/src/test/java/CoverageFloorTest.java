import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class CoverageFloorTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void readsTheReportTotalsRoundedDown() throws IOException {
        CoverageFloor measured = reportOf(2, 1, 1, 2);

        assertEquals("instruction 0.6666, branch 0.3333", measured.toString());
    }

    @Test
    public void acceptsADropWithinTheTolerance() throws IOException {
        CoverageFloor floor = floorOf("0.6000", "0.5000");

        assertTrue(floor.dropsIn(reportOf(5991, 4009, 4991, 5009)).isEmpty());
    }

    @Test
    public void reportsEachCounterThatDropsBeyondTheTolerance() throws IOException {
        CoverageFloor floor = floorOf("0.6000", "0.5000");

        List<String> drops = floor.dropsIn(reportOf(5989, 4011, 5000, 5000));

        assertEquals(List.of("instruction: 0.6000 -> 0.5989"), drops);
    }

    @Test
    public void raisingKeepsTheHigherRatioOfEachCounter() throws IOException {
        CoverageFloor floor = floorOf("0.6000", "0.5000");

        CoverageFloor raised = floor.raisedTo(reportOf(7, 3, 4, 6));

        assertEquals("instruction 0.7000, branch 0.5000", raised.toString());
    }

    @Test
    public void writtenFloorReadsBackUnchanged() throws IOException {
        CoverageFloor floor = floorOf("0.6123", "0.4500");
        Path file = temp.getRoot().toPath().resolve("coverage/floor.properties");

        floor.write(file);

        assertTrue(CoverageFloor.read(file).sameAs(floor));
    }

    @Test
    public void raisedFloorKeepsTheCommentsOfTheFileItWasReadFrom() throws IOException {
        Path file = temp.newFile("module.properties").toPath();
        Files.writeString(file, "# Module coverage\n# Run moduleCheck\ninstruction=0.6000\nbranch=0.5000\n");

        CoverageFloor.read(file).raisedTo(reportOf(7, 3, 4, 6)).write(file);

        assertEquals("# Module coverage\n# Run moduleCheck\ninstruction=0.7000\nbranch=0.5000\n", Files.readString(file));
    }

    @Test
    public void refusesAFloorWithoutEveryCounter() throws IOException {
        Path file = temp.newFile("partial.properties").toPath();
        Files.writeString(file, "instruction=0.5\n");

        assertThrows(IOException.class, () -> CoverageFloor.read(file));
    }

    private CoverageFloor floorOf(String instruction, String branch) throws IOException {
        Path file = temp.newFile().toPath();
        Files.writeString(file, "# floor\ninstruction=" + instruction + "\nbranch=" + branch + "\n");
        return CoverageFloor.read(file);
    }

    private CoverageFloor reportOf(int coveredInstructions, int missedInstructions, int coveredBranches, int missedBranches)
            throws IOException {
        File report = temp.newFile();
        Files.writeString(report.toPath(), """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <!DOCTYPE report PUBLIC "-//JACOCO//DTD Report 1.1//EN" "report.dtd">
                <report name="core">
                  <package name="art/example">
                    <counter type="INSTRUCTION" missed="0" covered="1"/>
                  </package>
                  <counter type="INSTRUCTION" missed="%d" covered="%d"/>
                  <counter type="BRANCH" missed="%d" covered="%d"/>
                  <counter type="LINE" missed="1" covered="1"/>
                </report>
                """.formatted(missedInstructions, coveredInstructions, missedBranches, coveredBranches));
        return CoverageFloor.fromReport(report);
    }
}
