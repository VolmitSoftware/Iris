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

package art.arcane.iris.studio.map.components;

import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.stream.ProvisionalSampling;

import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The water of one map tile, drawn on its own or over the tile's colours. Rendering again fills in what was not
 * planned yet and the cave pools recorded since.
 */
public final class WaterTile {
    private static final int NO_WATER = MapTileRenderer.rgb(28, 31, 38);
    private static final double OVERLAY = 0.72D;

    private final Engine engine;
    private final double startX;
    private final double startZ;
    private final double step;
    private final int resolution;
    private final WaterMap map;
    private boolean complete;
    private long poolRevision;

    public WaterTile(Engine engine, double startX, double startZ, double step, int resolution) {
        this.engine = engine;
        this.startX = startX;
        this.startZ = startZ;
        this.step = step;
        this.resolution = resolution;
        HydrologyRuntime runtime = engine.getComplex().getHydrologyRuntime();
        this.map = runtime == null || !runtime.enabled() || step > WaterMap.MAX_STEP
                ? null : new WaterMap(runtime, resolution, startX, startZ, step);
        complete = map == null;
    }

    /**
     * The water a map draws, the one that covers all others first.
     */
    public static List<HydrologyFeatureType> types() {
        return WaterMap.DRAWN;
    }

    public static int color(HydrologyFeatureType type) {
        return switch (type) {
            case STREAM -> MapTileRenderer.rgb(96, 166, 214);
            case RIVER -> MapTileRenderer.rgb(48, 112, 190);
            case MAJOR_RIVER -> MapTileRenderer.rgb(28, 72, 160);
            case CASCADE -> MapTileRenderer.rgb(135, 204, 232);
            case WATERFALL -> MapTileRenderer.rgb(190, 236, 255);
            case MOUTH -> MapTileRenderer.rgb(54, 164, 205);
            case POND -> MapTileRenderer.rgb(64, 140, 170);
            case LAKE -> MapTileRenderer.rgb(40, 96, 140);
            case DAM -> MapTileRenderer.rgb(150, 120, 84);
            case SEA_INLET -> MapTileRenderer.rgb(51, 174, 174);
            case GROTTO -> MapTileRenderer.rgb(150, 80, 200);
            case SINKING_RIVER -> MapTileRenderer.rgb(214, 96, 168);
            case CAVE_POOL -> MapTileRenderer.rgb(102, 86, 196);
        };
    }

    /**
     * @param base the colours to blend the water over, or null to draw only water
     */
    public int[] render(int[] base, BooleanSupplier cancelled) {
        MapTileRenderer.checkCancelled(cancelled);
        if (base != null && base.length != resolution * resolution) {
            throw new IllegalArgumentException("Water overlay requires matching base pixels");
        }
        int[] colors = base == null ? new int[resolution * resolution] : base.clone();
        if (base == null) {
            Arrays.fill(colors, NO_WATER);
        }
        if (map != null) {
            advance(cancelled);
            for (int z = 0; z < resolution; z++) {
                MapTileRenderer.checkCancelled(cancelled);
                for (int x = 0; x < resolution; x++) {
                    HydrologyFeatureType type = map.at(x, z);
                    if (type != null) {
                        int index = z * resolution + x;
                        colors[index] = base == null ? color(type) : MapTileRenderer.blend(colors[index], color(type), OVERLAY);
                    }
                }
            }
        }
        if (!complete) {
            ProvisionalSampling.mark();
        }
        return colors;
    }

    public boolean complete() {
        return complete;
    }

    private void advance(BooleanSupplier cancelled) {
        long revision = RecordedCavePools.revision(engine);
        boolean advanced = !complete;
        if (advanced) {
            map.advance(cancelled);
            complete = !map.provisional();
        }
        if (!advanced && revision == poolRevision) {
            return;
        }
        map.drawCavePools(RecordedCavePools.in(engine,
                Math.floorDiv((int) Math.floor(startX), 16), Math.floorDiv((int) Math.floor(startZ), 16),
                Math.floorDiv((int) Math.ceil(startX + resolution * step) - 1, 16),
                Math.floorDiv((int) Math.ceil(startZ + resolution * step) - 1, 16)));
        poolRevision = revision;
    }
}
