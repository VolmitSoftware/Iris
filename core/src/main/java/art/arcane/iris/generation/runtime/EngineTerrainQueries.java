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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import org.jetbrains.annotations.Nullable;

/**
 * Terrain shape questions about a column or block of an engine's world: heights, slope, regions, solidity and the
 * dimension stack or upper dimension that owns a position.
 */
public interface EngineTerrainQueries extends DataProvider {
    IrisComplex getComplex();

    IrisDimension getDimension();

    EngineMantle getMantle();

    /**
     * The server thread must never wait for a cold hydrology plan, so a height or biome query from it
     * on a column whose tiles are not planned yet is answered from natural terrain (the tiles are
     * requested from the planning pool meanwhile). Generation threads always wait for the real plan.
     */
    boolean answersFromNaturalTerrain(int x, int z);

    default @Nullable UpperDimensionContext getUpperContext() {
        return null;
    }

    default @Nullable DimensionStackContext getDimensionStackContext() {
        return null;
    }

    boolean isAdditionalTerrainOwned(int x, int y, int z);

    default boolean isTerrainSurfaceSolid(int x, int y, int z) {
        DimensionStackContext stack = getDimensionStackContext();
        if (stack != null) {
            DimensionStackLayout layout = stack.getLayout(x, z);
            if (layout.isHostFeatureProtectedY(y)) {
                return layout.isSolid(y);
            }
        }
        UpperDimensionContext upper = getUpperContext();
        if (upper != null) {
            UpperDimensionContext.Column column = upper.sampleColumn(x, z);
            if (column.ownsY(y)) {
                return column.isSolid(y);
            }
        }
        Terrain3DColumn column = getComplex().terrainColumn(x, z);
        return column == null || column.isSolid(y);
    }

    /** The terrain slope at a column, answered from natural terrain when the server thread may not wait. */
    @BlockCoordinates
    default double getSlope(int x, int z) {
        IrisComplex complex = getComplex();
        if (complex != null && complex.getTerrainTransform() != null) {
            return complex.getSlopeStream().getDouble(x, z);
        }
        if (answersFromNaturalTerrain(x, z)) {
            return getComplex().naturalSlope(x, z);
        }
        return getComplex().getSlopeStream().getDouble(x, z);
    }

    @BlockCoordinates
    default int getHeight(int x, int z) {
        return getHeight(x, z, true);
    }

    @BlockCoordinates
    default int getHeight(int x, int z, boolean ignoreFluid) {
        IrisComplex complex = getComplex();
        int transformed = complex == null || complex.getTerrainTransform() == null ? Integer.MIN_VALUE
                : complex.transformedHeight(x, z, ignoreFluid);
        if (transformed != Integer.MIN_VALUE) {
            return transformed;
        }
        DimensionStackContext dimensionStackContext = getDimensionStackContext();
        if (dimensionStackContext != null) {
            return ignoreFluid
                    ? dimensionStackContext.getStackTerrainHeight(x, z)
                    : dimensionStackContext.getStackTopHeight(x, z);
        }
        if (answersFromNaturalTerrain(x, z)) {
            int natural = getComplex().naturalTrueHeight(x, z);
            return ignoreFluid ? natural : Math.max(natural, getMantle().getFluidHeight());
        }
        return getMantle().getHighest(x, z, getData(), ignoreFluid);
    }

    @BlockCoordinates
    default IrisRegion getRegion(int x, int z) {
        DimensionStackContext dimensionStackContext = getDimensionStackContext();
        if (dimensionStackContext != null) {
            DimensionStackLayout.Layer layer = dimensionStackContext.getLayout(x, z).surfaceLayer();
            if (layer != null && layer.region() != null) {
                return layer.region();
            }
        }
        return getComplex().getRegionStream().get(x, z);
    }

    @BlockCoordinates
    default IrisRegion getRegion(int x, int y, int z) {
        if (getSubterrainCell(x, y, z).occupied()) {
            return getComplex().getRegionStream().get(x, z);
        }
        DimensionStackContext dimensionStackContext = getDimensionStackContext();
        if (dimensionStackContext != null) {
            DimensionStackLayout.Layer layer = dimensionStackContext.getLayout(x, z).layerAt(y);
            if (layer != null && layer.region() != null) {
                return layer.region();
            }
        }
        return getComplex().getRegionStream().get(x, z);
    }

    @BlockCoordinates
    SubterrainCell getSubterrainCell(int x, int y, int z);

    @ChunkCoordinates
    default boolean subterrainAbsentInChunk(int chunkX, int chunkZ) {
        IrisComplex complex = getComplex();
        SubterrainPlanner planner = complex == null ? null : SubterrainChunkCells.activePlanner(complex, getDimension());
        return planner == null || !planner.hasCandidates(chunkX, chunkZ);
    }
}
