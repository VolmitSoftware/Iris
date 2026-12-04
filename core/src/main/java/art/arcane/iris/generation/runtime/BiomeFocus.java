package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.studio.generation.BiomeBuffetLayout;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;

import java.util.function.Function;

/**
 * What pins a complex's biomes and regions instead of the noise: the Studio biome buffet's cells, or a focused biome
 * and its region. A registrant the version-content gate excluded never becomes the focus.
 */
final class BiomeFocus {
    private final BiomeBuffetLayout buffet;
    private final IrisBiome biome;
    private final IrisRegion region;
    private final ProceduralStream<IrisBiome> biomes;
    private final ProceduralStream<IrisRegion> regions;

    private BiomeFocus(BiomeBuffetLayout buffet, IrisBiome biome, IrisRegion region) {
        this.buffet = buffet;
        this.biome = biome;
        this.region = region;
        boolean buffetActive = buffetActive();
        biomes = buffetActive ? buffetStream(buffet, BiomeBuffetLayout.Cell::biome) : biome == null ? null : constant(biome);
        regions = buffetActive ? buffetStream(buffet, BiomeBuffetLayout.Cell::region) : region == null ? null : constant(region);
    }

    static BiomeFocus of(Engine engine) {
        BiomeBuffetLayout buffet = laysOutBuffet(engine) ? new BiomeBuffetLayout(engine.getDimension(), engine) : null;
        if (buffet != null && !buffet.cells().isEmpty()) {
            return new BiomeFocus(buffet, null, null);
        }
        IrisBiome focusBiome = compatUsable(engine.getFocus());
        IrisRegion focusRegion = compatUsable(engine.getFocusRegion());
        if (focusBiome == null) {
            return new BiomeFocus(buffet, null, focusRegion);
        }
        IrisBiome landBiome = focusBiome.withInferredType(InferredType.LAND);
        return new BiomeFocus(buffet, landBiome, engine.getDimension().resolveFocusRegion(landBiome, engine));
    }

    BiomeBuffetLayout buffet() {
        return buffet;
    }

    boolean buffetActive() {
        return buffet != null && !buffet.cells().isEmpty();
    }

    IrisBiome biome() {
        return biome;
    }

    IrisRegion region() {
        return region;
    }

    /** Whether every spot's biome comes from the focus, so no noise picks one. */
    boolean pinsBiomes() {
        return biomes != null;
    }

    /** The pinned biome of every spot, or null when the noise picks them. */
    ProceduralStream<IrisBiome> biomes() {
        return biomes;
    }

    /** The pinned region of every spot, or null when the noise picks them. */
    ProceduralStream<IrisRegion> regions() {
        return regions;
    }

    /** The buffet cell's biome at the spot, else the focused biome, else null. */
    IrisBiome biomeAt(double x, double z) {
        BiomeBuffetLayout.Cell cell = buffet == null ? null : buffet.terrain(x, z);
        return cell == null ? biome : cell.biome();
    }

    private static boolean laysOutBuffet(Engine engine) {
        return engine.isStudio() && engine.getEnvironment().laysOutStudioBiomeBuffet()
                && engine.getDimension().getStudioMode().biomeSizeChunks() > 0;
    }

    private static <T> ProceduralStream<T> buffetStream(BiomeBuffetLayout buffet, Function<BiomeBuffetLayout.Cell, T> part) {
        return ProceduralStream.of((x, z) -> part.apply(buffet.terrain(x, z)),
                Interpolated.of(value -> 0D, value -> part.apply(buffet.cells().getFirst())));
    }

    private static <T> ProceduralStream<T> constant(T value) {
        return ProceduralStream.of((x, z) -> value, Interpolated.of(ignored -> 0D, ignored -> value));
    }

    private static <T extends IrisRegistrant> T compatUsable(T registrant) {
        return registrant == null || registrant.isCompatExcluded() ? null : registrant;
    }
}
