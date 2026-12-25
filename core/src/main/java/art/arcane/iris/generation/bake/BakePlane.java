package art.arcane.iris.generation.bake;

import art.arcane.iris.generation.runtime.GenerationMeter;

public enum BakePlane {
    REGION(false, GenerationMeter.Stage.BIOMES),
    BASE_BIOME(false, GenerationMeter.Stage.BIOMES),
    BASE_HEIGHT(true, GenerationMeter.Stage.HEIGHT),
    NATURAL_HEIGHT(true, GenerationMeter.Stage.HEIGHT),
    NATURAL_TRUE_BIOME(false, GenerationMeter.Stage.BIOMES),
    HEIGHT(true, GenerationMeter.Stage.HEIGHT),
    TRUE_BIOME(false, GenerationMeter.Stage.BIOMES),
    ROCK(false, GenerationMeter.Stage.LAYERS),
    FLUID(false, GenerationMeter.Stage.LAYERS),
    CAVE_BIOME(false, GenerationMeter.Stage.BIOMES);

    static final BakePlane[] PLANES = values();

    private final boolean doubles;
    private final GenerationMeter.Stage stage;

    BakePlane(boolean doubles, GenerationMeter.Stage stage) {
        this.doubles = doubles;
        this.stage = stage;
    }

    public boolean doubles() {
        return doubles;
    }

    GenerationMeter.Stage stage() {
        return stage;
    }
}
