package art.arcane.iris.world.lifecycle;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Where the server configuration names the Iris generators bound to the dimensions of a level. */
@FunctionalInterface
public interface IrisGeneratorBindingSource {
    List<IrisGeneratorBinding> read(String levelName, Path levelRoot) throws IOException;
}
