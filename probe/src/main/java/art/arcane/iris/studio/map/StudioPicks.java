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

package art.arcane.iris.studio.map;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.studio.map.components.MapLayer;
import art.arcane.iris.studio.map.components.TileType;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Measures the noise bands and rarity shares that the map's pick inspector shows.
 */
public final class StudioPicks {
    private StudioPicks() {
    }

    public static List<Section> measure(Engine engine, MapLayer layer, double x, double z, double width, double height) {
        if (!layer.type().drawsPickNoise()) {
            return List.of();
        }
        PickMeasuring.ViewArea area = new PickMeasuring.ViewArea(x - width / 2, z - height / 2, x + width / 2, z + height / 2);
        IrisComplex complex = engine.getComplex();
        if (layer.type() == TileType.REGION) {
            NoisePickSpread spread = NoisePickSpread.of("Region noise in view", PickMeasuring.regionOptions(engine));
            PickMeasuring.forEachSample(area, (u, v) -> spread.add(complex.getRegionStyleStream().get(u, v)));
            return List.of(new Section("", "Regions", 0, (int) spread.sampleCount(), List.of(chart(spread))));
        }
        IrisRegion selected = layer.previewRegionKey() == null ? null
                : engine.getData().getRegionLoader().load(layer.previewRegionKey());
        Map<String, Samples> groups = new LinkedHashMap<>();
        PickMeasuring.forEachSample(area, (u, v) -> {
            IrisRegion region = selected != null ? selected : complex.getRegionStream().get(u, v);
            // The biomes of land from another dimension are not picked by Iris.
            if (region != null && region.getLand() == null) {
                groups.computeIfAbsent(region.getLoadKey(), key -> new Samples(engine, region))
                        .record(engine, u, v, selected != null);
            }
        });
        return groups.values().stream().map(group -> group.section(engine))
                .sorted(Comparator.comparingInt(Section::samples).reversed()).toList();
    }

    private static Chart chart(NoisePickSpread spread) {
        return new Chart(spread.title(), spread.sampleCount(), spread.histogram(),
                spread.rows().stream().map(row -> new Row(row.option().key(), row.option().name(),
                        row.option().color(), row.weightShare(), row.actualShare())).toList());
    }

    public record Row(String key, String name, int color, double weight, double share) {
    }

    public record Chart(String title, long samples, long[] counts, List<Row> rows) {
    }

    public record Section(String key, String name, int color, int samples, List<Chart> charts) {
    }

    private static final class Samples {
        private final IrisRegion region;
        private final List<PickMeasuring.TypedSpread> spreads;
        private int count;

        private Samples(Engine engine, IrisRegion region) {
            this.region = region;
            this.spreads = PickMeasuring.biomeSpreads(engine, engine.getComplex(), region);
        }

        private void record(Engine engine, double x, double z, boolean isolate) {
            count++;
            IrisComplex complex = engine.getComplex();
            InferredType surface = isolate ? complex.surfacePickAsIfIn(region, x, z).type() : complex.baseTypeIn(region, x, z);
            for (PickMeasuring.TypedSpread entry : spreads) {
                if (entry.type() == surface) {
                    entry.spread().add(complex.biomePickNoise(region, surface, x, z));
                }
            }
        }

        private Section section(Engine engine) {
            return new Section(region.getLoadKey(), region.getName(), PickMeasuring.regionColor(engine, region),
                    count, spreads.stream().filter(entry -> entry.spread().sampleCount() > 0)
                    .map(entry -> chart(entry.spread())).toList());
        }
    }
}
