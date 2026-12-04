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

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.documentation.BlockCoordinates;

/**
 * Which biome an engine places at a column or block, on the surface, in caves and inside dimension stacks, and the
 * biome environments built from those answers.
 */
public interface EngineBiomeQueries extends EngineTerrainQueries {
    default BiomeEnvironment getBiomeEnvironment(int x, int y, int z) {
        return new BiomeEnvironment(0L, getBiome(x, y, z), getRegion(x, y, z), getDimension(), getData());
    }

    default BiomeEnvironment getBiomeOrMantleEnvironment(int x, int y, int z) {
        return new BiomeEnvironment(0L, getBiomeOrMantle(x, y, z), getRegion(x, y, z), getDimension(), getData());
    }

    default BiomeEnvironment getSurfaceBiomeEnvironment(int x, int z) {
        return new BiomeEnvironment(0L, getSurfaceBiome(x, z), getRegion(x, z), getDimension(), getData());
    }

    default BiomeEnvironment.Scope openBiomeEnvironmentScope(BiomeEnvironment environment) {
        return () -> {};
    }

    @BlockCoordinates
    default IrisBiome getSurfaceBiome(int x, int z) {
        DimensionStackContext dimensionStackContext = getDimensionStackContext();
        if (dimensionStackContext != null) {
            DimensionStackLayout.Layer layer = dimensionStackContext.getLayout(x, z).surfaceLayer();
            if (layer != null && layer.biome() != null) {
                return layer.biome();
            }
        }
        return getHostSurfaceBiome(x, z);
    }

    @BlockCoordinates
    default IrisBiome getHostSurfaceBiome(int x, int z) {
        if (answersFromNaturalTerrain(x, z)) {
            return getComplex().naturalSurfaceBiome(x, z);
        }
        return getComplex().getTrueBiomeStream().get(x, z);
    }

    IrisBiome getBiome(int x, int y, int z);

    IrisBiome getBiomeOrMantle(int x, int y, int z);

    /**
     * Fills {@code biomes[i]} with {@link #getBiomeOrMantle(int, int, int)} and {@code regions[i]} with
     * {@link #getRegion(int, int, int)} at y = i * step of one column, resolving what does not vary along it once.
     */
    @BlockCoordinates
    void getBiomeOrMantleColumn(int x, int z, int step, IrisBiome[] biomes, IrisRegion[] regions);

    @BlockCoordinates
    default IrisBiome getSubterrainBiome(int x, int y, int z) {
        SubterrainCell cell = getSubterrainCell(x, y, z);
        return cell.occupied() && !cell.room().biome().isEmpty()
                ? getData().getBiomeLoader().load(cell.room().biome()) : null;
    }

    @BlockCoordinates
    IrisBiome getCaveOrMantleBiome(int x, int y, int z);

    @BlockCoordinates
    IrisBiome getCaveBiome(int x, int z);

    @BlockCoordinates
    default IrisBiome getCaveBiome(int x, int y, int z) {
        return getCaveBiome(x, y, z, null);
    }

    @BlockCoordinates
    IrisBiome getCaveBiome(int x, int y, int z, IrisDimensionCarvingResolver.State state);

    @BlockCoordinates
    IrisBiome getCaveBiome(
            int x,
            int y,
            int z,
            IrisDimensionCarvingResolver.State state,
            IrisBiome surfaceBiome,
            int surfaceY
    );

    @BlockCoordinates
    IrisBiome getCaveBiomeBelowSurface(int x, int y, int z);

    default KList<IrisBiome> getAllBiomes() {
        KMap<String, IrisBiome> v = new KMap<>();

        IrisDimension dim = getDimension();
        dim.getReachableBiomes(this).forEach((i) -> v.put(i.getLoadKey(), i));
        DimensionStackContext dimensionStackContext = getDimensionStackContext();
        if (dimensionStackContext != null) {
            for (DimensionTerrainContext terrainContext : dimensionStackContext.getLayersBottomToTop()) {
                if (!terrainContext.isSelfReferencing()) {
                    terrainContext.getDimension().getReachableBiomes(terrainContext)
                            .forEach((i) -> v.put(i.getLoadKey(), i));
                }
            }
        }

        return v.v();
    }
}
