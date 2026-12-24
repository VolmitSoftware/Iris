package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.terrain.BiomeSelection;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.concurrent.ConcurrentHashMap;

/** One seeded dimension shares a distribution across regions with the same type and zoom. */
final class BiomePickFields {
    private final IrisDimension dimension;
    private final NoiseRuntime runtime;
    private final RNG rng;
    private final ConcurrentHashMap<Key, ProceduralStream<Double>> fields = new ConcurrentHashMap<>();

    BiomePickFields(IrisDimension dimension, NoiseRuntime runtime, RNG rng) {
        this.dimension = dimension;
        this.runtime = runtime;
        this.rng = rng;
    }

    ProceduralStream<Double> get(IrisRegion region, InferredType type) {
        double zoom = switch (type) {
            case LAND -> region.getLandBiomeZoom();
            case SEA -> region.getSeaBiomeZoom();
            case SHORE -> region.getShoreBiomeZoom();
            case CAVE -> region.getCaveBiomeZoom();
        };
        Key key = new Key(type, zoom, region.getBiomeEntries(type).size() > 1);
        return fields.computeIfAbsent(key, k -> {
            var field = dimension.getBiomeStyle(type).create(rng.nextParallelRNG(type.ordinal()), runtime)
                    .stream().zoom(dimension.getBiomeZoom());
            field = switch (type) {
                case LAND -> field.zoom(dimension.getLandZoom());
                case SEA -> field.zoom(dimension.getSeaZoom());
                case SHORE, CAVE -> field;
            };
            return BiomeSelection.prepare(region, type, field.zoom(zoom));
        });
    }

    private record Key(InferredType type, double zoom, boolean multiple) {
    }
}
