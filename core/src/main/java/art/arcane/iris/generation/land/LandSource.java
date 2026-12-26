package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.pack.DataFiles;

/** Where the files of a dimension come from: the server or Studio. */
@FunctionalInterface
public interface LandSource {
    /** @throws LandMissingException when the server or the world lacks what the dimension needs */
    DataFiles files(String dimension);
}
