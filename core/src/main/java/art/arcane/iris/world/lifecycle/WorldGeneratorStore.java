package art.arcane.iris.world.lifecycle;

import java.io.IOException;

/** The server configuration entries that name the generator and seed each world loads with. */
public interface WorldGeneratorStore {
    WorldGeneratorSnapshot snapshot(String worldName) throws IOException;

    boolean restoreIfMatching(
            String worldName,
            WorldGeneratorSnapshot expectedCurrent,
            WorldGeneratorSnapshot restoration
    ) throws IOException;
}
