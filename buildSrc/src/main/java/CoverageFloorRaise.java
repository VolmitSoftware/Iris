import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.io.IOException;
import java.nio.file.Path;

/** Raises the checked-in coverage floor to the ratios a JaCoCo report measured. It never lowers a ratio. */
@DisableCachingByDefault(because = "Rewrites a checked-in source file")
public abstract class CoverageFloorRaise extends DefaultTask {
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getReport();

    @Internal
    public abstract RegularFileProperty getFloor();

    @TaskAction
    public void raise() throws IOException {
        Path floorFile = getFloor().get().getAsFile().toPath();
        CoverageFloor floor = CoverageFloor.read(floorFile);
        CoverageFloor raised = floor.raisedTo(CoverageFloor.fromReport(getReport().get().getAsFile()));
        raised.write(floorFile);
        getLogger().lifecycle("Coverage floor: " + floor + " -> " + raised);
    }
}
