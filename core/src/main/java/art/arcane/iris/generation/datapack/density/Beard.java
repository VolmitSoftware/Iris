package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.noise.Volume;

/** The density that the structures around one chunk add to it. */
public interface Beard {
    /** Adds it to values that are 0. */
    void fill(float[] out, Volume volume);

    float value(int x, int y, int z);
}
