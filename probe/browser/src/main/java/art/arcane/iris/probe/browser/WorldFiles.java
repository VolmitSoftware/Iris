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

package art.arcane.iris.probe.browser;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeEntry;
import art.arcane.iris.generation.biome.IrisBiomeGeneratorLink;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.image.IrisImageMapApplication;
import art.arcane.iris.generation.image.IrisImageMapBinding;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.runtime.BaseBiomes;
import art.arcane.iris.generation.terrain.FocusRegions;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.TerrainFiles;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.iris.pack.value.WeightedReference;
import art.arcane.volmlib.util.collection.KList;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** All files that the regions, biomes and heights of one dimension come from. */
final class WorldFiles implements TerrainFiles {
    private final PreviewPack pack;
    private final IrisDimension dimension;
    private final BaseBiomes.Focus focus;
    private final KList<IrisRegion> regions = new KList<>();
    private final Map<IrisRegion, Map<InferredType, KList<IrisBiome>>> biomes = new IdentityHashMap<>();
    private final Map<IrisBiome, KList<IrisBiome>> children = new IdentityHashMap<>();
    private final List<IrisBiome> reached = new ArrayList<>();
    private final Map<String, IrisGenerator> generators = new LinkedHashMap<>();
    // Iris logs a missing generator and takes one with default settings, which shows only where a link has a height.
    private final Map<String, IrisGenerator> unused = new HashMap<>();
    /** Everything that decides which biome is where before the coast, in the order it is listed. */
    private final List<Object> layout = new ArrayList<>();
    /** The biomes of shores and caves in the order they are listed. */
    private final List<Object> edges = new ArrayList<>();
    private PackProblem edgeProblem;
    /** The text of each dimension whose land a region takes. */
    private final Map<String, String> lands = new LinkedHashMap<>();
    /** Where the pack names each of them first. */
    private final Map<String, PackProblem.Place> landPlaces = new HashMap<>();

    WorldFiles(PreviewPack pack, String name) {
        this.pack = pack;
        PackProblem.Place file = PreviewPack.dimensionFile(name);
        PreviewPack.Known<IrisDimension> known = pack.dimension(name, file);
        dimension = known.value;
        requireDrawable(known, file);
        layout.add(dimension);
        PreviewPack.Known<IrisBiome> focusBiome = isBlank(dimension.getFocus()) ? null
                : pack.biome(dimension.getFocus(), InferredType.LAND, file.of("focus"));
        focus = new BaseBiomes.Focus(focusRegion(file), focusBiome == null ? null : focusBiome.value);
        if (focus.region() == null) {
            regions.addAll(listedRegions(file));
        } else {
            regions.add(focus.region());
        }
        if (regions.isEmpty()) {
            throw file.of("regions").problem("The dimension has no region");
        }
        Deque<PreviewPack.Known<IrisBiome>> open = new ArrayDeque<>();
        if (focusBiome != null) {
            layout.add(focus.biome());
            open.add(focusBiome);
        }
        for (IrisRegion region : regions) {
            layout.add(region);
            if (biomes.containsKey(region)) {
                continue;
            }
            if (region.getLand() != null) {
                readLand(region);
                continue;
            }
            if (region.getLandBiomes().isEmpty()) {
                throw PreviewPack.regionFile(region).of("landBiomes").problem("Every region needs a land biome");
            }
            Map<InferredType, KList<IrisBiome>> lists = new EnumMap<>(InferredType.class);
            biomes.put(region, lists);
            lists.put(InferredType.LAND, listed(region, InferredType.LAND, "landBiomes", layout, open));
            lists.put(InferredType.SEA, listed(region, InferredType.SEA, "seaBiomes", layout, open));
        }
        List<PreviewPack.Known<IrisBiome>> ground = descend(open, layout);
        for (PreviewPack.Known<IrisBiome> biome : focusBiome == null ? ground : List.of(focusBiome)) {
            readGenerators(biome);
        }
        try {
            for (IrisRegion region : regions) {
                Map<InferredType, KList<IrisBiome>> lists = biomes.get(region);
                if (lists.containsKey(InferredType.SHORE)) {
                    continue;
                }
                lists.put(InferredType.SHORE, listed(region, InferredType.SHORE, "shoreBiomes", edges, open));
                lists.put(InferredType.CAVE, listed(region, InferredType.CAVE, "caveBiomes", edges, open));
            }
            descend(open, edges);
        } catch (PackProblem problem) {
            edgeProblem = problem;
        }
    }

    private void readLand(IrisRegion region) {
        PackProblem.Place place = PreviewPack.regionFile(region).of("land").of("dimension");
        String asked = region.getLand().getDimension();
        lands.computeIfAbsent(asked, dimension -> pack.land(dimension, place));
        landPlaces.putIfAbsent(asked, place);
        Map<InferredType, KList<IrisBiome>> none = new EnumMap<>(InferredType.class);
        for (InferredType type : InferredType.values()) {
            none.put(type, new KList<>());
        }
        biomes.put(region, none);
    }

    private static boolean isBlank(String key) {
        return key == null || key.isBlank();
    }

    private KList<IrisRegion> listedRegions(PackProblem.Place file) {
        KList<IrisRegion> listed = new KList<>();
        for (int index = 0; index < dimension.getRegions().size(); index++) {
            listed.add(pack.region(dimension.getRegions().get(index).getRegion(), file.of("regions[" + index + "]")));
        }
        return listed;
    }

    /** Null when the noise picks the regions. */
    private IrisRegion focusRegion(PackProblem.Place file) {
        IrisRegion named = isBlank(dimension.getFocusRegion()) ? null : pack.region(dimension.getFocusRegion(), file.of("focusRegion"));
        if (isBlank(dimension.getFocus())) {
            return named;
        }
        KList<IrisRegion> available = listedRegions(file);
        if (named != null) {
            available.add(named);
        }
        IrisRegion found = FocusRegions.find(dimension, dimension.getFocus(), available, pack::biomeOrNull);
        return found == null ? pack.regionAround(dimension, dimension.getFocus()) : found;
    }

    /** The biomes that these lead to, and themselves, but none of those that were here before. */
    private List<PreviewPack.Known<IrisBiome>> descend(Deque<PreviewPack.Known<IrisBiome>> open, List<Object> order) {
        List<PreviewPack.Known<IrisBiome>> found = new ArrayList<>();
        while (!open.isEmpty()) {
            PreviewPack.Known<IrisBiome> next = open.poll();
            IrisBiome biome = next.value;
            if (children.containsKey(biome)) {
                continue;
            }
            children.put(biome, listed(biome.getChildren(), biome.getInferredType(), PreviewPack.biomeFile(biome).of("children"), order, open));
            reached.add(biome);
            found.add(next);
        }
        return found;
    }

    private void readGenerators(PreviewPack.Known<IrisBiome> biome) {
        for (IrisBiomeGeneratorLink link : biome.value.getGenerators()) {
            String key = keyOf(link);
            if (link.getMin() == 0 && link.getMax() == 0 && !pack.hasGenerator(key)) {
                unused.computeIfAbsent(key, WorldFiles::unused);
            } else if (!generators.containsKey(key)) {
                generators.put(key, pack.generator(key, place(link, biome)));
            }
        }
    }

    private static void requireDrawable(PreviewPack.Known<IrisDimension> known, PackProblem.Place file) {
        IrisDimension dimension = known.value;
        if (!dimension.getLandmarks().isEmpty()) {
            throw file.of("landmarks").limit("The preview does not show a dimension with landmarks");
        }
        for (Reading.Part part : known.parts) {
            if (part.value() instanceof IrisImageMapBinding map && (map.getApplication() == IrisImageMapApplication.REGION
                    || map.getApplication() == IrisImageMapApplication.BIOME || map.getApplication() == IrisImageMapApplication.TERRAIN_HEIGHT)) {
                throw part.place().limit("The preview does not show an image map that sets the " + switch (map.getApplication()) {
                    case REGION -> "region";
                    case BIOME -> "biome";
                    default -> "terrain height";
                });
            }
        }
    }

    private KList<IrisBiome> listed(IrisRegion region, InferredType type, String property, List<Object> order,
                                    Deque<PreviewPack.Known<IrisBiome>> open) {
        return listed(region.getBiomeEntries(type), type, PreviewPack.regionFile(region).of(property), order, open);
    }

    private KList<IrisBiome> listed(List<IrisBiomeEntry> entries, InferredType type, PackProblem.Place list, List<Object> order,
                                    Deque<PreviewPack.Known<IrisBiome>> open) {
        KList<IrisBiome> listed = new KList<>();
        for (int index = 0; index < entries.size(); index++) {
            PreviewPack.Known<IrisBiome> biome = pack.biome(entries.get(index).getBiome(), type, list.entry(index));
            listed.add(biome.value);
            order.add(biome.value);
            open.add(biome);
        }
        return listed;
    }

    private static IrisGenerator unused(String key) {
        IrisGenerator generator = new IrisGenerator();
        generator.setLoadKey(key);
        return generator;
    }

    private static PackProblem.Place place(IrisBiomeGeneratorLink link, PreviewPack.Known<IrisBiome> biome) {
        for (Reading.Part part : biome.parts) {
            if (part.value() == link) {
                return part.place().of("generator");
            }
        }
        return PreviewPack.biomeFile(biome.value).of("generators");
    }

    private static String keyOf(IrisBiomeGeneratorLink link) {
        return link.getGenerator() == null || link.getGenerator().isBlank() ? "default" : link.getGenerator();
    }

    /** Whether the same biomes are at the same places, whatever happened to the generators. */
    boolean sameLayout(WorldFiles other) {
        return same(layout, other.layout);
    }

    /** Whether shores and caves are the same too. */
    boolean sameEdges(WorldFiles other) {
        return sameLayout(other) && same(edges, other.edges)
                && (edgeProblem == null ? other.edgeProblem == null : edgeProblem.same(other.edgeProblem));
    }

    /** What keeps shores and caves from being drawn while the rest of the world is fine, or null. */
    PackProblem edgeProblem() {
        return edgeProblem;
    }

    BaseBiomes.Focus focus() {
        return focus;
    }

    boolean sameGenerators(WorldFiles other) {
        return same(List.copyOf(generators.values()), List.copyOf(other.generators.values()));
    }

    Collection<IrisGenerator> generators() {
        return generators.values();
    }

    /** Every biome that the regions and their biomes lead to, those that only shores and caves lead to at the end. */
    List<IrisBiome> biomes() {
        return reached;
    }

    IrisDimension dimension() {
        return dimension;
    }

    PreviewPack pack() {
        return pack;
    }

    /** What the pack asks for and the preview leaves out. */
    List<String> missing() {
        List<String> missing = new ArrayList<>();
        if (dimension.getHydrology() != null && dimension.getHydrology().isEnabled()) {
            missing.add("rivers");
        }
        if (reached.stream().anyMatch(WorldFiles::isShaped)) {
            missing.add("terrain3D");
        }
        if (dimension.getTerrainTransform() != null) {
            missing.add("terrainTransform");
        }
        return missing;
    }

    private static boolean isShaped(IrisBiome biome) {
        return biome.getTerrain3D() != null && biome.getTerrain3D().isEnabled();
    }

    /** Finds the 3D terrain that Iris would refuse. */
    void checkTerrain3D() {
        for (IrisBiome biome : reached) {
            if (!isShaped(biome)) {
                continue;
            }
            try {
                biome.getTerrain3D().validate();
            } catch (IllegalArgumentException refused) {
                throw PreviewPack.biomeFile(biome).of("terrain3D").problem(refused.getMessage());
            }
        }
    }

    /** Whether the same land shows, wherever it does. */
    boolean sameLand(WorldFiles other) {
        return List.copyOf(lands.entrySet()).equals(List.copyOf(other.lands.entrySet()));
    }

    DataFiles land(String dimension) {
        return PreviewLand.read(dimension, lands.get(dimension));
    }

    /** Where a problem with the land of a dimension belongs. */
    PackProblem.Place landPlace(String dimension) {
        return landPlaces.get(dimension);
    }

    /** Whether land from elsewhere can meet the land of Iris or that of a second dimension. */
    boolean hasLandBorders() {
        return lands.size() > 1 || !lands.isEmpty() && regions.stream().anyMatch(region -> region.getLand() == null);
    }

    private static boolean same(List<?> first, List<?> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int index = 0; index < first.size(); index++) {
            if (first.get(index) != second.get(index)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public KList<IrisRegion> regions(IrisDimension asked) {
        return regions;
    }

    @Override
    public KList<Weighted<IrisRegion>> weightedRegions(IrisDimension asked) {
        return weighted(regions, asked.getRegions());
    }

    @Override
    public KList<IrisBiome> biomes(IrisRegion region, InferredType type) {
        return biomes.get(region).get(type);
    }

    @Override
    public KList<Weighted<IrisBiome>> weightedBiomes(IrisRegion region, InferredType type) {
        return weighted(biomes(region, type), region.getBiomeEntries(type));
    }

    @Override
    public KList<IrisBiome> children(IrisBiome biome) {
        // The biome that stands in where the dimension has land alone is in no file.
        KList<IrisBiome> known = children.get(biome);
        return known == null ? new KList<>() : known;
    }

    @Override
    public KList<Weighted<IrisBiome>> weightedChildren(IrisBiome biome) {
        return weighted(children(biome), biome.getChildren());
    }

    @Override
    public IrisGenerator generator(IrisBiomeGeneratorLink link) {
        IrisGenerator generator = generators.get(keyOf(link));
        return generator == null ? unused.get(keyOf(link)) : generator;
    }

    private static <T> KList<Weighted<T>> weighted(List<T> values, List<? extends WeightedReference> entries) {
        KList<Weighted<T>> weighted = new KList<>();
        for (int index = 0; index < values.size(); index++) {
            weighted.add(new Weighted<>(values.get(index), entries.get(index).getWeight()));
        }
        return weighted;
    }
}
