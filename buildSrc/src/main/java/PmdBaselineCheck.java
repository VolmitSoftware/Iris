import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Fails when the PMD reports contain a violation that the checked-in baseline does not already accept. */
public abstract class PmdBaselineCheck extends DefaultTask {
    @InputFiles
    @PathSensitive(PathSensitivity.ABSOLUTE)
    public abstract ConfigurableFileCollection getReports();

    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getBaseline();

    @Internal
    public abstract DirectoryProperty getSourceRoot();

    @TaskAction
    public void verify() throws IOException {
        Path sourceRoot = getSourceRoot().get().getAsFile().toPath();
        PmdBaseline accepted = PmdBaseline.read(getBaseline().get().getAsFile().toPath());
        PmdBaseline current = PmdBaseline.fromReports(getReports(), sourceRoot);
        List<String> regressions = accepted.regressionsIn(current);
        if (!regressions.isEmpty()) {
            throw new GradleException("PMD found " + regressions.size() + " violation(s) beyond the baseline:\n  "
                    + String.join("\n  ", regressions));
        }
        if (!accepted.shrunkTo(current).sameAs(accepted)) {
            getLogger().lifecycle("Some PMD baseline entries are fixed or improved; run pmdBaselineShrink to lock that in.");
        }
    }
}
