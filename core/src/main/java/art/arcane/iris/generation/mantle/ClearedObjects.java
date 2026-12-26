package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.structure.layout.LayoutBounds;

/** How far around a structure the trees and objects may stand that it clears, by what the biomes there place. */
final class ClearedObjects {
    private final EngineMantle engineMantle;
    private final int objects;
    private final int islands;
    private final ObjectReaches reaches;

    ClearedObjects(EngineMantle engineMantle, int objects, int islands) {
        this.engineMantle = engineMantle;
        this.objects = objects;
        this.islands = islands;
        this.reaches = new ObjectReaches(engineMantle.getEngine().getDimension(), engineMantle::getData);
    }

    /** The largest distance from the column an object stands on to its farthest block. */
    int maximum() {
        return Math.max(objects, islands);
    }

    /** The ground and every object that may reach onto it, whole. */
    LayoutBounds touchedBy(LayoutBounds ground) {
        return touchedBy(ground, maximum(), this::reach);
    }

    static LayoutBounds touchedBy(LayoutBounds ground, int maximum, SourceReach reach) {
        LayoutBounds touched = ground;
        LayoutBounds sources = ground.grown(maximum);
        for (int chunkX = sources.minX() >> 4; chunkX <= sources.maxX() >> 4; chunkX++) {
            for (int chunkZ = sources.minZ() >> 4; chunkZ <= sources.maxZ() >> 4; chunkZ++) {
                if (touched.contains(objectsFrom(chunkX, chunkZ, maximum, ground))) {
                    continue;
                }
                int blocks = reach.at(chunkX, chunkZ);
                LayoutBounds objects = objectsFrom(chunkX, chunkZ, blocks, ground);
                if (objects.intersects(ground, 0)) {
                    touched = touched.union(objects);
                }
            }
        }
        return touched;
    }

    /** The columns the objects of a chunk may take, less those that no object which reaches the ground does. */
    private static LayoutBounds objectsFrom(int chunkX, int chunkZ, int blocks, LayoutBounds ground) {
        LayoutBounds all = new LayoutBounds(chunkX << 4, chunkZ << 4, (chunkX << 4) + 15, (chunkZ << 4) + 15).grown(blocks);
        LayoutBounds reaching = ground.grown(2 * blocks);
        return all.intersects(reaching, 0) ? new LayoutBounds(Math.max(all.minX(), reaching.minX()), Math.max(all.minZ(), reaching.minZ()),
                Math.min(all.maxX(), reaching.maxX()), Math.min(all.maxZ(), reaching.maxZ())) : all;
    }

    /** What the object passes look at before they place anything from a chunk, so no object of it reaches farther. */
    private int reach(int chunkX, int chunkZ) {
        IrisComplex complex = engineMantle.getComplex();
        if (complex == null || engineMantle.getEngine().getDimension().isUpperDimensionObjects()) {
            return maximum();
        }
        int reach = reaches.underground();
        for (ObjectSide side : ObjectSide.of(complex.getLand(), chunkX, chunkZ)) {
            reach = Math.max(reach, Math.max(reaches.of(complex.getRegionStream().get(side.x(), side.z())),
                    reaches.of(complex.getTrueBiomeStream().get(side.x(), side.z()))));
        }
        return Math.min(maximum(), islands > reach && MantleFloatingObjectComponent.hasIslands(complex, chunkX, chunkZ) ? islands : reach);
    }

    @FunctionalInterface
    interface SourceReach {
        /** How far the objects reach that are placed from the chunk, in blocks from the column they stand on. */
        int at(int chunkX, int chunkZ);
    }
}
