package art.arcane.iris.generation.hydrology.engine;

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.field.CaveCarver;
import art.arcane.iris.generation.cave.field.CngNoiseFactory;
import art.arcane.iris.generation.cave.field.HeightBand;
import art.arcane.iris.generation.hydrology.grid.CavePassages;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;

import java.util.Arrays;
import java.util.Objects;

/** Carves one cave shape of the pack the way world generation does, to find where its passages run clear of lava. */
public final class PackCavePassages implements CavePassages {
    private static final int COLUMNS = 256;

    private final Engine engine;
    private final String key;
    private volatile Shape shape;

    private PackCavePassages(Engine engine, String key) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.key = key;
    }

    private record Shape(CaveCarver carver, int lavaTop) {
    }

    public static CavePassages of(Engine engine, String key) {
        return key.isEmpty() ? NONE : new PackCavePassages(engine, key);
    }

    @Override
    public void open(int chunkX, int chunkZ, int[] surface, int lowest, int highest, Opened opened) {
        double[] weight = new double[COLUMNS];
        Arrays.fill(weight, 1D);
        Shape carved = shape();
        HeightBand band = new HeightBand(Math.max(lowest, carved.lavaTop() + 1), highest);
        carved.carver().carve(chunkX << 4, chunkZ << 4, new CaveCarver.ChunkColumns(surface, weight, new boolean[COLUMNS], null), band, opened::open);
    }

    private Shape shape() {
        Shape built = shape;
        if (built != null) {
            return built;
        }
        synchronized (this) {
            if (shape == null) {
                IrisCave cave = engine.getData().getCaveLoader().load(key);
                if (cave == null || !cave.shaped()) {
                    throw new IllegalArgumentException("Hydrology underground.passages names '" + key + "', which is not a tunnel or cavern under caves/");
                }
                CaveCarver carver = new CaveCarver(cave, new CngNoiseFactory(PackRuntime.of(engine, engine.getData())),
                        cave.generationSeed(engine.getSeedManager().getCarve()), engine.getDimension().getMinHeight(), engine.getHeight(),
                        engine.getDimension().isVaryCaveWalls());
                shape = new Shape(carver, cave.lavaTop(engine.getDimension().getMinHeight(), engine.getDimension().getCaveLavaHeight()));
            }
            return shape;
        }
    }
}
