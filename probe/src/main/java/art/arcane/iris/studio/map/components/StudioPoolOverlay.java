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

package art.arcane.iris.studio.map.components;

import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.studio.render.IrisRenderer;

import java.util.BitSet;
import java.util.Set;

/**
 * Draws remembered cave pools onto a copy of a surface tile, below every surface water feature.
 */
public final class StudioPoolOverlay {
    private StudioPoolOverlay() {
    }

    public static MapTile apply(MapTile tile, MapTileRenderer renderer, double scale, BitSet wet, Set<Integer> riverColors) {
        if (wet.isEmpty()) {
            return tile;
        }
        int size = tile.size();
        int[] colors = tile.image(MapStyle.PLAIN).getRGB(0, 0, size, size, null, 0, size);
        int pool = IrisRenderer.hydrologyFeatureColor(HydrologyFeatureType.CAVE_POOL) & 0xffffff;
        for (int i = wet.nextSetBit(0); i >= 0; i = wet.nextSetBit(i + 1)) {
            int current = colors[i] & 0xffffff;
            if (riverColors != null) {
                if (!riverColors.contains(current)) {
                    colors[i] = pool;
                }
                continue;
            }
            // A pixel that no longer shows its plain biome colour already has a surface feature blended in.
            short id = tile.subjectAt(i % size, i / size);
            if (id == MapLabels.NONE) {
                continue;
            }
            int base = renderer.legendColor(tile.labels().label(id), TileType.BIOME) & 0xffffff;
            if (current == base) {
                colors[i] = overlay(base, pool);
            }
        }
        return withColors(tile, renderer, scale, colors);
    }

    private static MapTile withColors(MapTile tile, MapTileRenderer renderer, double scale, int[] colors) {
        int size = tile.size();
        // MapTile reads a one pixel halo for slopes and boundaries.
        int length = (size + 2) * (size + 2);
        short[] subjects = new short[length];
        short[] regions = new short[length];
        double[] heights = tile.hasHeights() ? new double[length] : null;
        int i = 0;
        for (int z = -1; z <= size; z++) {
            for (int x = -1; x <= size; x++, i++) {
                subjects[i] = tile.subjectAt(x, z);
                regions[i] = tile.regionAt(x, z);
                if (heights != null) {
                    heights[i] = tile.heightAt(x, z);
                }
            }
        }
        return new MapTile(size, scale, tile.labels(), tile.subjectKind(), colors,
                renderer.defaultHeightRange(), subjects, regions, heights);
    }

    private static int overlay(int biome, int pool) {
        int result = 0;
        for (int shift = 0; shift < 24; shift += 8) {
            int base = biome >> shift & 255;
            int feature = pool >> shift & 255;
            result |= (int) Math.round(base * .28 + feature * .72) << shift;
        }
        return result;
    }
}
