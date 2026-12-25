/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.hydrology.underground.WaterCaveRasterizer;
import art.arcane.iris.generation.stream.ProvisionalAnswerException;
import art.arcane.iris.generation.mantle.CaveForecast;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.mantle.MantleHydrologyComponent;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.stream.ProvisionalSampling;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainRasterizer;
import art.arcane.iris.structure.placement.StructurePlacementScope;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongCollection;

import java.util.function.Predicate;

/** The terrain an engine will generate. Each column is sampled once, so use one per plan; not safe to share between threads. */
public final class EngineLayoutTerrain implements LayoutTerrain {
    /** Planned cave rooms and flooded caves are wider than this, so some of the blocks tell. */
    private static final int ROOM_STEP = 3;

    private final Engine engine;
    /** Null under an outline of the water, which leaves the caves out. */
    private final CaveForecast caves;
    private final SuitedLand suited;
    private final int minHeight;
    private final Long2LongOpenHashMap columns = new Long2LongOpenHashMap();
    private final Long2ObjectOpenHashMap<WaterCaveRasterizer.Blocked> waterCaves = new Long2ObjectOpenHashMap<>();

    public EngineLayoutTerrain(Engine engine) {
        this(engine, new CaveForecast(engine), null);
    }

    /**
     * @param caves     one of this plan's own
     * @param structure the key of the structure that is planned, which keeps to the biomes it is placed in; null for any land
     */
    public EngineLayoutTerrain(Engine engine, CaveForecast caves, String structure) {
        this.engine = engine;
        this.caves = caves;
        this.suited = structure == null ? null : new SuitedLand((x, z) -> StructurePlacementScope.suits(engine, structure, x, z));
        this.minHeight = engine.getMinHeight();
    }

    /** The land as the thread sees it under an {@link IrisComplex#outlineWater outline of the water}, without its caves. Good for a guess, never for a site. */
    public static EngineLayoutTerrain outlined(Engine engine, String structure) {
        return new EngineLayoutTerrain(engine, null, structure);
    }

    @Override
    public int ground(int x, int z) {
        return (int) (column(x, z) >> 32);
    }

    @Override
    public int waterSurface(int x, int z) {
        return (int) column(x, z);
    }

    @Override
    public int minY() {
        return minHeight + 1;
    }

    @Override
    public int maxY() {
        return minHeight + engine.getHeight() - 1;
    }

    @Override
    public int lavaSurface() {
        int height = engine.getDimension().getCaveLavaHeight();
        return height <= 0 ? DRY : minHeight + height;
    }

    @Override
    public boolean suits(int x, int z) {
        return suited == null || suited.at(x, z);
    }

    @Override
    public int hole(int x, int y, int z) {
        return caves == null ? 0 : caves.hole(x, z, ground(x, z) - Math.min(y, ground(x, z)), ROOF);
    }

    @Override
    public boolean isMouth(int x, int z) {
        return caves != null && caves.isMouth(x, z);
    }

    @Override
    public void expectCaves(LongCollection columns) {
        if (caves != null) {
            caves.prepare(columns);
        }
    }

    @Override
    public boolean showsCaves() {
        return caves != null;
    }

    @Override
    public boolean isCave(int x, int y, int z) {
        int under = ground(x, z) - y;
        return under < 0 || caves != null && caves.isOpen(x, z, under);
    }

    @Override
    public boolean isTaken(LayoutBounds columns, int minY, int maxY) {
        return isTaken(columns, minY, maxY, SubterrainCell::owned);
    }

    @Override
    public boolean isKept(LayoutBox box) {
        return isTaken(box.columns(), box.minY(), box.maxY(), SubterrainRasterizer::protectsPlacement);
    }

    private boolean isTaken(LayoutBounds columns, int minY, int maxY, Predicate<SubterrainCell> takes) {
        for (int x = columns.minX(); x < columns.maxX() + ROOM_STEP; x += ROOM_STEP) {
            for (int z = columns.minZ(); z < columns.maxZ() + ROOM_STEP; z += ROOM_STEP) {
                int blockX = Math.min(x, columns.maxX());
                int blockZ = Math.min(z, columns.maxZ());
                WaterCaveRasterizer.Blocked water = waterCaves(blockX >> 4, blockZ >> 4);
                boolean planned = !engine.subterrainAbsentInChunk(blockX >> 4, blockZ >> 4);
                for (int y = minY; y < maxY + ROOM_STEP; y += ROOM_STEP) {
                    int height = Math.min(y, maxY) - minHeight;
                    if (water.at(blockX, height, blockZ) || planned && takes.test(engine.getSubterrainCell(blockX, height, blockZ))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private WaterCaveRasterizer.Blocked waterCaves(int chunkX, int chunkZ) {
        long key = GroundWorks.key(chunkX, chunkZ);
        WaterCaveRasterizer.Blocked blocked = waterCaves.get(key);
        if (blocked == null) {
            IrisComplex complex = engine.getComplex();
            boolean known = caves != null && complex != null && !complex.isPlatformMainThread();
            if (!known) {
                ProvisionalSampling.mark();
            }
            blocked = known ? MantleHydrologyComponent.waterCaveBlocks(complex, chunkX, chunkZ, minHeight) : (x, y, z) -> false;
            waterCaves.put(key, blocked);
        }
        return blocked;
    }

    /** The ground in the upper half, the water surface in the lower. */
    private long column(int x, int z) {
        long key = GroundWorks.key(x, z);
        if (columns.containsKey(key)) {
            return columns.get(key);
        }
        IrisComplex complex = engine.getComplex();
        long revision = ProvisionalSampling.revision();
        int ground = Engine.hostHeight(engine, x, z, true);
        int head = waterHead(complex, x, z);
        if (caves != null && ProvisionalSampling.revision() != revision && complex != null && !complex.isPlatformMainThread()) {
            throw new ProvisionalAnswerException("The ground at " + x + "," + z
                    + " read a provisional answer; layouts are only planned on final terrain.");
        }
        long column = (long) (ground + minHeight) << 32 | (head > ground ? head + minHeight : DRY) & 0xFFFFFFFFL;
        columns.put(key, column);
        return column;
    }

    private int waterHead(IrisComplex complex, int x, int z) {
        EngineMantle mantle = engine.getMantle();
        if (mantle != null) {
            return mantle.getFluidHeight(x, z);
        }
        return complex == null ? engine.getDimension().getFluidHeight() : (int) Math.round(complex.getWaterHeadStream().getDouble(x, z));
    }
}
