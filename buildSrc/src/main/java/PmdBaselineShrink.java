import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.io.IOException;
import java.nio.file.Path;

/** Rewrites the PMD baseline without fixed entries and with improved values lowered. It never adds an entry. */
@DisableCachingByDefault(because = "Rewrites a checked-in source file")
public abstract class PmdBaselineShrink extends DefaultTask {
    @InputFiles
    public abstract ConfigurableFileCollection getReports();

    @Internal
    public abstract RegularFileProperty getBaseline();

    @Internal
    public abstract DirectoryProperty getSourceRoot();

    @TaskAction
    public void shrink() throws IOException {
        Path baselineFile = getBaseline().get().getAsFile().toPath();
        PmdBaseline accepted = PmdBaseline.read(baselineFile);
        PmdBaseline current = PmdBaseline.fromReports(getReports(), getSourceRoot().get().getAsFile().toPath());
        PmdBaseline shrunk = accepted.shrunkTo(current);
        shrunk.write(baselineFile);
        getLogger().lifecycle("PMD baseline: " + accepted.size() + " -> " + shrunk.size() + " entries.");
    }
}
