package art.arcane.iris.generation.datapack.noise;

/** Per axis coordinates of a volume, kept between calls so that sampling allocates nothing. One per thread. */
public final class NoiseScratch {
    final Axis x = new Axis();
    final Axis y = new Axis();
    final Axis z = new Axis();

    static final class Axis {
        int[] cell = new int[0];
        float[] relative = new float[0];
        float[] fade = new float[0];

        void reserve(int size) {
            if (cell.length < size) {
                cell = new int[size];
                relative = new float[size];
                fade = new float[size];
            }
        }

        void fill(int size, int min, int step, double scale, double offset) {
            reserve(size);
            for (int i = 0; i < size; i++) {
                double position = PerlinNoise.wrap((min + i * step) * scale) + offset;
                double floor = Math.floor(position);
                float local = (float) (position - floor);
                cell[i] = (int) (long) floor;
                relative[i] = local;
                fade[i] = PerlinNoise.fade(local);
            }
        }
    }
}
