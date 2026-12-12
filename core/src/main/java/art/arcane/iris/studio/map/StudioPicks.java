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

package art.arcane.iris.studio.map;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.studio.map.NoisePickSpread.Option;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * How the noise picks the regions or biomes across an area of the map, measured on a grid of spots: for each noise, how
 * its values in the area spread over the bands that pick each option, and how much ground each option gets there
 * against its share of the noise. The studio's pick inspector charts it.
 */
public final class StudioPicks {
    static final int SAMPLES_PER_SIDE = 96;
    private static final String REGION = "REGION";
    private static final String BIOME = "BIOME";

    private StudioPicks() {
    }

    /** @param previewRegionKey the region the region view previews everywhere, or null for the world as it is */
    public static Inspection measure(Engine engine, boolean regionView, String previewRegionKey, Area area) {
        IrisComplex complex = engine.getComplex();
        if (complex.getFocusBiome() != null) {
            return new Inspection("One biome is focused", List.of());
        }
        if (previewRegionKey != null) {
            return measurePreview(engine, engine.getData().getRegionLoader().load(previewRegionKey), area);
        }
        return regionView ? measureRegions(engine, area) : measureBiomes(engine, area);
    }

    private static Inspection measureRegions(Engine engine, Area area) {
        IrisComplex complex = engine.getComplex();
        if (complex.getFocusRegion() != null) {
            return new Inspection("One region is focused", List.of());
        }
        List<Option> regions = complex.noisePickedRegions().stream().map(region -> PickMeasuring.regionOption(engine, region)).toList();
        NoisePickSpread spread = NoisePickSpread.of("Region noise", regions);
        area.forEachSpot((x, z) -> spread.add(complex.getRegionStyleStream().get(x, z)));
        return new Inspection("Region noise by weight", List.of(new Section(null, 1D, 0, List.of(spreadOf(spread, REGION)))));
    }

    // The previewed region owns every spot, so each spot's biome list is the one its surface needs.
    private static Inspection measurePreview(Engine engine, IrisRegion region, Area area) {
        IrisComplex complex = engine.getComplex();
        RegionSamples samples = new RegionSamples(engine, region);
        area.forEachSpot((x, z) -> samples.add(complex.surfacePickAsIfIn(region, x, z).type(), x, z));
        return new Inspection("Biome noise by weight", List.of(samples.section(samples.count())));
    }

    // Each region picks the base biomes on its ground from the list the terrain chose there.
    private static Inspection measureBiomes(Engine engine, Area area) {
        IrisComplex complex = engine.getComplex();
        Map<IrisRegion, RegionSamples> samplesByRegion = new IdentityHashMap<>();
        int[] picked = {0};
        area.forEachSpot((x, z) -> {
            IrisRegion region = complex.getRegionStream().get(x, z);
            if (region == null) {
                return;
            }
            picked[0]++;
            samplesByRegion.computeIfAbsent(region, owner -> new RegionSamples(engine, owner))
                    .add(complex.basePickIn(region, x, z).type(), x, z);
        });
        List<Section> sections = samplesByRegion.values().stream()
                .sorted(Comparator.comparingInt(RegionSamples::count).reversed())
                .map(samples -> samples.section(picked[0]))
                .toList();
        return new Inspection("Each region's biome noise", sections);
    }

    private static Spread spreadOf(NoisePickSpread spread, String kind) {
        List<StudioHover.Band> bands = spread.bands().stream()
                .map(band -> new StudioHover.Band(StudioHover.label(kind, band.option()), band.fromNoise(), band.toNoise()))
                .toList();
        List<Share> rows = spread.rows().stream()
                .map(row -> new Share(StudioHover.label(kind, row.option()), row.weightShare(), row.actualShare()))
                .toList();
        return new Spread(spread.title(), bands, spread.histogram().clone(), spread.sampleCount(), rows);
    }

    /** The spots of one region in the area, and the noise that picked their biomes from each of its biome lists. */
    private static final class RegionSamples {
        private final Engine engine;
        private final IrisRegion region;
        private final Map<InferredType, NoisePickSpread> spreadsByList = new EnumMap<>(InferredType.class);
        private int count;

        private RegionSamples(Engine engine, IrisRegion region) {
            this.engine = engine;
            this.region = region;
        }

        void add(InferredType list, double x, double z) {
            count++;
            if (list == null || !PickMeasuring.PLACED_TYPES.contains(list)) {
                return;
            }
            spreadsByList.computeIfAbsent(list, this::spreadOf).add(engine.getComplex().biomePickNoise(region, list, x, z));
        }

        int count() {
            return count;
        }

        Section section(int pickedSpots) {
            List<Spread> spreads = new ArrayList<>();
            for (InferredType list : PickMeasuring.PLACED_TYPES) {
                NoisePickSpread spread = spreadsByList.get(list);
                if (spread != null) {
                    spreads.add(StudioPicks.spreadOf(spread, BIOME));
                }
            }
            double share = pickedSpots == 0 ? 0D : count / (double) pickedSpots;
            Option option = PickMeasuring.regionOption(engine, region);
            return new Section(StudioHover.label(REGION, option), share, distinctOptions(spreads), spreads);
        }

        private NoisePickSpread spreadOf(InferredType list) {
            List<Option> biomes = engine.getComplex().noisePickedBiomes(region, list).stream()
                    .map((IrisBiome biome) -> PickMeasuring.biomeOption(engine, biome))
                    .toList();
            return NoisePickSpread.of(PickMeasuring.typeName(list) + " biome noise", biomes);
        }

        private static int distinctOptions(List<Spread> spreads) {
            return (int) spreads.stream().flatMap(spread -> spread.rows().stream()).map(row -> row.option().key()).distinct().count();
        }
    }

    /** A rectangle of the world, sampled at the centres of a {@value #SAMPLES_PER_SIDE}² grid. */
    public record Area(double minX, double minZ, double maxX, double maxZ) {
        public Area {
            if (!Double.isFinite(minX) || !Double.isFinite(minZ) || !Double.isFinite(maxX) || !Double.isFinite(maxZ)
                    || maxX <= minX || maxZ <= minZ) {
                throw new IllegalArgumentException("An area needs finite corners, the second beyond the first");
            }
        }

        void forEachSpot(SpotVisitor visitor) {
            double stepX = (maxX - minX) / SAMPLES_PER_SIDE;
            double stepZ = (maxZ - minZ) / SAMPLES_PER_SIDE;
            for (int row = 0; row < SAMPLES_PER_SIDE; row++) {
                for (int column = 0; column < SAMPLES_PER_SIDE; column++) {
                    visitor.visit(minX + (column + 0.5D) * stepX, minZ + (row + 0.5D) * stepZ);
                }
            }
        }
    }

    @FunctionalInterface
    interface SpotVisitor {
        void visit(double x, double z);
    }

    /** @param detail what the picks in the area are, in a few words */
    public record Inspection(String detail, List<Section> sections) {
    }

    /**
     * The picks on one region's ground, or on all of it in the region view.
     *
     * @param region     null in the region view, where the regions themselves are picked
     * @param share      how much of the area's picked ground the region holds
     * @param biomeCount how many biomes its noises can pick here
     */
    public record Section(StudioHover.Label region, double share, int biomeCount, List<Spread> spreads) {
    }

    /**
     * One noise in the area.
     *
     * @param histogram how many spots had a value in each of {@value NoisePickSpread#HISTOGRAM_BINS} equal steps from 0 to 1
     * @param rows      every option once, in the order the noise meets it
     */
    public record Spread(String title, List<StudioHover.Band> bands, long[] histogram, long samples, List<Share> rows) {
    }

    /**
     * @param weight how much of the noise from 0 to 1 picks the option
     * @param inView how much of the area's values pick it
     */
    public record Share(StudioHover.Label option, double weight, double inView) {
    }
}
