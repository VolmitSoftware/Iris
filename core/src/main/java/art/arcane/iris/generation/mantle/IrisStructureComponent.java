/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.WorkAhead;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.layout.CaveWorks;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.structure.placement.IrisStructureTerrain;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy.StandInPart;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.structure.StructureTerrainMode;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Writes the structures of the world chunk by chunk: every chunk gets its own part of each {@link StructureWork} it lies in. */
@ComponentFlag(ReservedFlag.JIGSAW)
public class IrisStructureComponent extends IrisMantleComponent {
    static final int PRIORITY = 5;

    private final Object worksLock = new Object();
    private volatile StructureWorks works;

    public IrisStructureComponent(EngineMantle engineMantle) {
        super(engineMantle, ReservedFlag.JIGSAW, PRIORITY);
    }

    @Override
    public int getOutputRadius() {
        return 0;
    }

    /** The radius is only how far apart the caves are that decide together where a dungeon opens into one. */
    @Override
    public int getInputRadius() {
        return getRadius();
    }

    /** Few chunks look for a cave, so the terrain it takes is generated when they do. */
    @Override
    public int getEagerInputRadius(int inputRadius) {
        return 0;
    }

    /** The structures with blocks in the chunk, in the order they are written. */
    List<StructureWork> structures(int chunkX, int chunkZ) {
        return works().in(chunkX, chunkZ);
    }

    /** What the chunk has of the structures that stand in for one of the game's. */
    public List<StandInPart> standInsAt(int chunkX, int chunkZ) {
        List<StandInPart> found = new ArrayList<>();
        for (StructureWork structure : structures(chunkX, chunkZ)) {
            structure.addStandInsAt(chunkX, chunkZ, found);
        }
        return found;
    }

    /** The lowest world height a structure that may touch the chunk builds at, see {@link StructureStartReach#lowestTouching}. */
    public int lowestTouching(int chunkX, int chunkZ) {
        return works().starts().lowestTouching(chunkX, chunkZ);
    }

    /** The lowest world height a structure that may touch the chunk builds at, {@link Integer#MAX_VALUE} when none does. */
    static int lowestTouching(EngineMantle mantle, int chunkX, int chunkZ) {
        return mantle.getRegisteredComponents().get(ReservedFlag.JIGSAW) instanceof IrisStructureComponent structures
                && structures.isEnabled() ? structures.lowestTouching(chunkX, chunkZ) : Integer.MAX_VALUE;
    }

    /** Hands over all that is still to find out about the structures that could reach one of the chunks. */
    public void plan(ChunkArea chunks, Consumer<Runnable> unknown) {
        works().starts().plan(chunks, unknown);
    }

    @Override
    public void hotload() {
        super.hotload();
        forgetSites();
    }

    /** Asks every start again what it touches. */
    public void forgetSites() {
        replaceWorks(null);
    }

    private StructureWorks works() {
        Engine engine = getEngineMantle().getEngine();
        int revision = engine.getCacheID();
        StructureWorks current = works;
        if (current != null && current.starts().revision() == revision) {
            return current;
        }
        synchronized (worksLock) {
            current = works;
            if (current == null || current.starts().revision() != revision) {
                current = new StructureWorks(getEngineMantle(), startReach(engine, revision));
                replaceWorks(current);
            }
            return current;
        }
    }

    private void replaceWorks(StructureWorks replacement) {
        synchronized (worksLock) {
            if (works != null) {
                works.close();
            }
            works = replacement;
        }
    }

    private StructureStartReach startReach(Engine engine, int revision) {
        int objects = objectBlocks();
        Set<IrisStructurePlacement> placements = placements();
        loadTogether(placements);
        return new StructureStartReach(engine, revision, placements, this::blocksFrom,
                (placement, chunkX, chunkZ, possible) -> footprint(engine, placement, chunkX, chunkZ, objects, possible));
    }

    /** Null when no site stands there. */
    private static StructureStartReach.Footprint footprint(Engine engine, IrisStructurePlacement placement, int chunkX, int chunkZ,
                                                           int objects, ChunkArea possible) {
        IrisStructureLocator.SiteGround site;
        try {
            site = IrisStructureLocator.siteGround(engine, placement, chunkX, chunkZ);
        } catch (RuntimeException failure) {
            if (GenerationFailures.isEngineFailure(failure)) {
                throw failure;
            }
            return StructureStartReach.Footprint.of(possible);
        }
        if (site == null) {
            return null;
        }
        return new SiteFootprint(site.bounds(), site.built(), site.minY(), blocksMoved(placement), objects);
    }

    /** How far the farthest tree or object stands from a column it covers and still counts as touching it. */
    private int objectBlocks() {
        return 2 * Math.max(objectRadius(ReservedFlag.OBJECT), objectRadius(ReservedFlag.FLOATING_OBJECT));
    }

    private int objectRadius(MantleFlag flag) {
        MantleComponent objects = getEngineMantle().getRegisteredComponents().get(flag);
        return objects == null ? 0 : objects.getRadius();
    }

    @Override
    public GenerationMeter.Stage getStage() {
        return GenerationMeter.Stage.STRUCTURES;
    }

    @Override
    @ChunkCoordinates
    public void generateLayer(MantleWriter writer, int x, int z, ChunkContext context) {
        for (StructureWork structure : structures(x, z)) {
            try {
                structure.write(writer, x, z);
            } catch (Throwable failure) {
                StructureStart start = structure.start();
                GenerationFailures.skipPlacement(failure, "structure", String.valueOf(start.placement().getStructures()), start.chunkX() << 4, -1, start.chunkZ() << 4, "none");
            }
        }
    }

    @Override
    protected int computeRadius() {
        Set<IrisStructurePlacement> placements = placements();
        loadTogether(placements);
        for (IrisStructurePlacement placement : placements) {
            for (IrisStructure structure : structures(placement)) {
                if (isDungeon(structure)) {
                    return CaveWorks.REACH;
                }
            }
        }
        return 0;
    }

    /** A pack has hundreds of structures and all of them count, so their files are read side by side. */
    private void loadTogether(Set<IrisStructurePlacement> placements) {
        IrisData data = getData();
        Set<String> keys = new LinkedHashSet<>();
        for (IrisStructurePlacement placement : placements) {
            if (placement.hasIrisStructures()) {
                keys.addAll(placement.getStructures());
            }
        }
        List<Runnable> loads = new ArrayList<>(keys.size());
        for (String key : keys) {
            loads.add(() -> data.load(IrisStructure.class, key, false));
        }
        WorkAhead.find(getEngineMantle().getEngine(), loads);
    }

    private Set<IrisStructurePlacement> placements() {
        IrisDimension dimension = getDimension();
        Set<IrisStructurePlacement> placements = new LinkedHashSet<>(dimension.getStructures());
        for (IrisRegion region : dimension.getAllRegions(this::getData)) {
            placements.addAll(region.getStructures());
        }
        for (IrisBiome biome : dimension.getReachableBiomes(this::getData)) {
            placements.addAll(biome.getStructures());
        }
        placements.remove(null);
        return placements;
    }

    /**
     * How far from its start a placement may change anything: its largest structure, the terrain that one moves, its way into
     * a cave, and the trees it touches, which are left out whole and may stand two object radii away.
     */
    private int blocksFrom(IrisStructurePlacement placement) {
        int objects = objectBlocks();
        int max = 0;
        for (IrisStructure structure : structures(placement)) {
            int around = Math.max(Math.max(blocksMoved(placement), objects), isDungeon(structure) ? CaveWorks.WAY_REACH : 0);
            max = Math.max(max, Math.max(1, structure.getMaxSizeChunks()) * 16 + around);
        }
        return max;
    }

    private static boolean isDungeon(IrisStructure structure) {
        return structure.getLayout() != null && structure.getLayout().getDungeon() != null;
    }

    /** Those of the placement the pack has. */
    private List<IrisStructure> structures(IrisStructurePlacement placement) {
        List<IrisStructure> found = new ArrayList<>();
        if (placement.hasIrisStructures()) {
            for (String key : placement.getStructures()) {
                IrisStructure structure = getData().load(IrisStructure.class, key, false);
                if (structure != null) {
                    found.add(structure);
                }
            }
        }
        return found;
    }

    /** How far past its own columns the structure moves terrain. */
    private static int blocksMoved(IrisStructurePlacement placement) {
        IrisStructureTerrain terrain = placement.resolvedTerrain();
        boolean carves = terrain.resolvedMode() == StructureTerrainMode.FORCE_CARVE || terrain.resolvedMode() == StructureTerrainMode.BORE;
        return carves ? Math.max(0, terrain.getHorizontalPadding()) : 0;
    }

    /**
     * A planned site: its own columns, the terrain it moves around them, and the trees and objects it clears whole.
     *
     * @param built   the columns it may write in
     * @param objects how far around it the blocks of an object it clears may be
     */
    private record SiteFootprint(LayoutBounds ground, LayoutBounds built, int minY, int moved, int objects) implements StructureStartReach.Footprint {
        @Override
        public ChunkArea widest() {
            return ChunkArea.of(ground.grown(Math.max(moved, objects)).union(built));
        }

        @Override
        public ChunkArea blocks() {
            return ChunkArea.of(built.union(ground.grown(moved)));
        }

        @Override
        public int lowestY() {
            return minY - moved;
        }
    }
}
