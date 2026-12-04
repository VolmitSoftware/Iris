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

package art.arcane.iris.platform.biome;

import art.arcane.iris.generation.runtime.DimensionStackContext;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;

/** How Iris answers the shapes of biome query vanilla structure and spawn code asks a biome source. */
public final class BiomeQueryRules {
    private static final int STRONGHOLD_RING_SEARCH_Y = 0;
    private static final int STRONGHOLD_RING_SEARCH_RADIUS = 112;
    private static final int STRONGHOLD_RING_SEARCH_QUART_STEP = 4;
    private static final int UNSTEPPED_QUART_STEP = 1;
    private static final int MONUMENT_SEARCH_RADIUS = 29;
    private static final int CAVE_SWITCH_WORLD_Y = -8;
    private static final int CAVE_SWITCH_MIN_INTERNAL_Y = 40;
    private static final int UNDERGROUND_DEPTH_BLOCKS = 8;

    private BiomeQueryRules() {
    }

    /** The stronghold ring search samples one quart column per chunk; every other horizontal search is exhaustive. */
    public static int horizontalBiomeSearchQuartStep(int blockY, int searchRadius) {
        return blockY == STRONGHOLD_RING_SEARCH_Y && searchRadius == STRONGHOLD_RING_SEARCH_RADIUS
                ? STRONGHOLD_RING_SEARCH_QUART_STEP
                : UNSTEPPED_QUART_STEP;
    }

    /** The ocean monument checks its biome cube at sea level, where Iris answers with surface biomes. */
    public static boolean isMonumentSurfaceBiomeQuery(int blockY, int radius, int minHeight, int fluidHeight) {
        return radius == MONUMENT_SEARCH_RADIUS && blockY == minHeight + fluidHeight;
    }

    /** True when no subterrain feature can claim the quart and it lies above the cave switch. */
    public static boolean isGuaranteedSurfaceBiome(Engine engine, int quartY) {
        if (hasSubterrainFeatures(engine.getDimension())) {
            return false;
        }
        int minHeight = engine.getMinHeight();
        int internalY = (quartY << 2) - minHeight;
        return internalY > caveSwitchInternalY(minHeight);
    }

    public static int caveSwitchInternalY(int minHeight) {
        return Math.max(CAVE_SWITCH_WORLD_Y - minHeight, CAVE_SWITCH_MIN_INTERNAL_Y);
    }

    public static boolean isUnderground(int internalY, int surfaceY) {
        return internalY <= surfaceY - UNDERGROUND_DEPTH_BLOCKS;
    }

    /** A column answered from natural terrain is provisional until its hydrology settles, so it is not memoized. */
    public static boolean isBiomeCacheable(Engine engine, int blockX, int blockZ) {
        return !engine.answersFromNaturalTerrain(blockX, blockZ);
    }

    /** The quart Y of the visible surface at a sample column, through the dimension stack when there is one. */
    public static int surfaceQuartY(Engine engine, int sampleX, int sampleZ) {
        DimensionStackContext stackContext = engine.getDimensionStackContext();
        DimensionStackLayout.Layer layer = stackContext == null
                ? null
                : stackContext.getLayout(sampleX, sampleZ).surfaceLayer();
        int internalY = layer == null
                ? Engine.hostHeight(engine, sampleX, sampleZ, true)
                : layer.clippedSurfaceY();
        return (internalY + engine.getMinHeight()) >> 2;
    }

    private static boolean hasSubterrainFeatures(IrisDimension dimension) {
        return dimension != null && dimension.allowsSubterrainFeatures()
                && dimension.getSubterrainFeatures() != null && !dimension.getSubterrainFeatures().isEmpty();
    }
}
