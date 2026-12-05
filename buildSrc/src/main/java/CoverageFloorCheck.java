import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

import java.io.IOException;
import java.util.List;

/** Fails when the coverage a JaCoCo report measured drops more than the tolerance below the checked-in floor. */
public abstract class CoverageFloorCheck extends DefaultTask {
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getReport();

    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getFloor();

    @TaskAction
    public void verify() throws IOException {
        CoverageFloor floor = CoverageFloor.read(getFloor().get().getAsFile().toPath());
        CoverageFloor measured = CoverageFloor.fromReport(getReport().get().getAsFile());
        List<String> drops = floor.dropsIn(measured);
        if (!drops.isEmpty()) {
            throw new GradleException("Coverage dropped below the floor by more than " + CoverageFloor.TOLERANCE.toPlainString()
                    + ":\n  " + String.join("\n  ", drops));
        }
        getLogger().lifecycle("Coverage: " + measured + " (floor " + floor + ")");
        if (!floor.raisedTo(measured).sameAs(floor)) {
            getLogger().lifecycle("Coverage is above the floor; run coverageFloorRaise to lock that in.");
        }
    }
}
