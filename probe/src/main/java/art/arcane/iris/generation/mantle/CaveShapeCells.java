package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingEntry;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisRegion;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Finds which named shapes reach a chunk and the cells each of them carves there. */
public final class CaveShapeCells {
    private static final Field CELLS = field("cells");
    private static final Field SOURCE = field("source");

    private final Engine engine;
    /** One world height inside every vertical band whose carving entry differs. */
    private final List<Integer> bandHeights = new ArrayList<>();
    private final ThreadLocal<CaveProbe> probe = new ThreadLocal<>();

    public CaveShapeCells(Engine engine) {
        this.engine = engine;
        IrisDimensionCarvingEntry previous = null;
        for (int y = engine.getWorld().minHeight(); y < engine.getWorld().maxHeight(); y++) {
            IrisDimensionCarvingEntry root = IrisDimensionCarvingResolver.resolveRootEntry(engine, y);
            if (bandHeights.isEmpty() || root != previous) {
                bandHeights.add(y);
            }
            previous = root;
        }
    }

    public List<IrisCave> reaching(int chunkX, int chunkZ) {
        IrisDimension dimension = engine.getDimension();
        IrisComplex complex = engine.getComplex();
        Set<IrisCave> shapes = Collections.newSetFromMap(new IdentityHashMap<>());
        IrisRegion region = null;
        IrisBiome surface = null;
        IrisBiome underground = null;
        for (int y : bandHeights) {
            boolean banded = IrisDimensionCarvingResolver.resolveRootEntry(engine, y) != null;
            for (int column = 0; column < 256; column++) {
                int x = (chunkX << 4) + (column >> 4);
                int z = (chunkZ << 4) + (column & 15);
                IrisRegion columnRegion = complex.getRegionStream().get(x, z);
                IrisBiome columnSurface = complex.getNaturalTrueBiomeStream().get(x, z);
                IrisBiome columnUnderground = banded ? IrisDimensionCarvingResolver.resolveBiome(engine, x, y, z, null)
                        : complex.getCaveBiomeStream().get(x, z);
                if (column > 0 && columnRegion == region && columnSurface == surface && columnUnderground == underground) {
                    continue;
                }
                region = columnRegion;
                surface = columnSurface;
                underground = columnUnderground;
                shapes.addAll(NamedCaveCarving.select(dimension, region, surface, underground));
            }
        }
        return new ArrayList<>(shapes);
    }

    /** Cells of the chunk whose last named or noise carve was {@code cave}, indexed {@code (y << 8) | (x << 4) | z}. */
    public BitSet carvedBy(IrisCave cave, long session, int chunkX, int chunkZ) {
        CaveProbe carver = probe.get();
        if (carver == null) {
            carver = new CaveProbe(engine, cave);
            probe.set(carver);
        }
        try {
            // A new probe for every shape would sample the same noise again and fill the memory budget with its caches.
            SOURCE.set(carver, cave);
            carver.sample(engine, session, chunkX, chunkZ);
            return (BitSet) ((BitSet) CELLS.get(carver)).clone();
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("CaveProbe is not accessible", failure);
        }
    }

    private static Field field(String name) {
        try {
            Field field = CaveProbe.class.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (NoSuchFieldException failure) {
            throw new IllegalStateException("CaveProbe no longer has a field named " + name, failure);
        }
    }
}
