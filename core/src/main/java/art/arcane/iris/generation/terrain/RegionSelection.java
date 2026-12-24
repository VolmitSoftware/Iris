package art.arcane.iris.generation.terrain;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.image.IrisImageMapRuntime;
import art.arcane.iris.generation.image.IrisImageMapApplication;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.stream.RarityStream;
import art.arcane.iris.generation.stream.WeightedStream;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.studio.generation.BiomeBuffetLayout;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;

public final class RegionSelection {
    private static final int REGION_SEED_SALT = 883;

    private RegionSelection() {
    }

    public static ProceduralStream<IrisRegion> select(Options options) {
        if (options.focused() != null) {
            return options.focused();
        }
        ProceduralStream<IrisRegion> selected = listed(options.dimension(), options.style(), new PackTerrainFiles(options::data));
        if (!options.imageMaps().has(IrisImageMapApplication.REGION)) {
            return selected;
        }
        return selected.convertAware2D((region, x, z) -> {
            IrisRegion mapped = options.imageMaps().sampleRegion(x, z);
            return mapped == null ? region : mapped;
        });
    }

    /** The noise the dimension's regions are picked with. */
    public static ProceduralStream<Double> noise(IrisDimension dimension, RNG seeds, NoiseRuntime runtime) {
        return dimension.getRegionStyle().create(seeds.nextParallelRNG(REGION_SEED_SALT), runtime).stream()
                .zoom(dimension.getRegionZoom());
    }

    /** The regions the dimension lists, each where the noise picks it. */
    public static ProceduralStream<IrisRegion> listed(IrisDimension dimension, ProceduralStream<Double> noise, TerrainFiles files) {
        return dimension.hasWeightedRegions()
                ? new WeightedStream<>(noise, files.weightedRegions(dimension))
                : new RarityStream<>(noise, files.regions(dimension));
    }

    public static ProceduralStream<IrisRegion> restore(Snapshot snapshot) {
        IrisData data = snapshot.data();
        IrisDimension dimension = snapshot.dimension();
        ProceduralStream<IrisRegion> focused = null;
        if (snapshot.buffet() && dimension.getStudioMode().biomeSizeChunks() > 0) {
            BiomeBuffetLayout layout = new BiomeBuffetLayout(dimension, () -> data);
            if (!layout.cells().isEmpty()) {
                focused = ProceduralStream.of((x, z) -> layout.terrain(x, z).region(),
                        Interpolated.of(value -> 0D, value -> layout.cells().getFirst().region()));
            }
        }
        if (focused == null) {
            IrisRegion focus = focusRegion(data, dimension);
            if (focus != null) {
                focused = ProceduralStream.of((x, z) -> focus, Interpolated.of(value -> 0D, value -> focus));
            }
        }
        return select(new Options(dimension, data,
                noise(dimension, new RNG(snapshot.complexSeed()), data.standalonePackRuntime()),
                IrisImageMapRuntime.compile(data, dimension, dimension.getMinHeight()), focused));
    }

    private static IrisRegion focusRegion(IrisData data, IrisDimension dimension) {
        if (dimension.getFocus() != null && !dimension.getFocus().isBlank()) {
            IrisBiome focus = data.getBiomeLoader().load(dimension.getFocus());
            if (focus != null && !focus.isCompatExcluded()) {
                return dimension.resolveFocusRegion(focus.withInferredType(InferredType.LAND), () -> data);
            }
        }
        if (dimension.getFocusRegion() == null || dimension.getFocusRegion().isBlank()) {
            return null;
        }
        IrisRegion focus = data.getRegionLoader().load(dimension.getFocusRegion());
        return focus == null || focus.isCompatExcluded() ? null : focus;
    }

    public record Options(IrisDimension dimension, IrisData data, ProceduralStream<Double> style,
                          IrisImageMapRuntime imageMaps, ProceduralStream<IrisRegion> focused) {
    }

    public record Snapshot(IrisDimension dimension, IrisData data, long complexSeed, boolean buffet) {
    }
}
