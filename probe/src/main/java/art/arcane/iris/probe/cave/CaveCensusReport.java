package art.arcane.iris.probe.cave;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/** The census as text, JSON and one table row per biome. */
public final class CaveCensusReport {
    private static final int COMMON_BLOCKS = 12;

    public record Seed(long seed, CaveMap map, Set<String> appearing, SortedMap<String, SortedSet<String>> unusedShapes, double seconds) {
    }

    public record Generated(long seed, List<CaveSite> sites, int areaChunks, int chunks, CaveGenerator generator, Map<Integer, CaveTally> tallies,
                            double seconds) {
        SortedMap<String, CaveTally> byBiome() {
            SortedMap<String, CaveTally> named = new TreeMap<>();
            tallies.forEach((Integer biome, CaveTally tally) -> named.put(generator.biomes().name(biome), tally));
            return named;
        }

        CaveTally overall() {
            CaveTally overall = new CaveTally();
            tallies.values().forEach(overall::merge);
            return overall;
        }
    }

    private final CaveReferences references;
    private final List<String> shapes;
    private final List<Seed> seeds;
    private final Generated generated;

    public CaveCensusReport(CaveReferences references, List<String> shapes, List<Seed> seeds, Generated generated) {
        this.references = references;
        this.shapes = shapes;
        this.seeds = seeds;
        this.generated = generated;
    }

    /** Referenced biomes that no seed has anywhere on its map. */
    public SortedMap<String, SortedSet<String>> missing() {
        Set<String> appearing = new TreeSet<>();
        for (Seed seed : seeds) {
            appearing.addAll(seed.appearing());
        }
        return references.missing(appearing);
    }

    /** Shapes no seed has a live host for. */
    public SortedMap<String, SortedSet<String>> unusedShapes() {
        SortedMap<String, SortedSet<String>> unused = new TreeMap<>(seeds.getFirst().unusedShapes());
        for (Seed seed : seeds) {
            unused.keySet().retainAll(seed.unusedShapes().keySet());
        }
        return unused;
    }

    /** Shapes that carved no cell of any generated area. */
    private SortedSet<String> uncarvedShapes() {
        SortedSet<String> uncarved = new TreeSet<>(shapes);
        generated.overall().sources().keySet().forEach((Integer source) -> uncarved.remove(generated.generator().sources().name(source)));
        return uncarved;
    }

    public String text() {
        StringBuilder text = new StringBuilder();
        for (Seed seed : seeds) {
            mapText(text, seed);
        }
        if (generated != null) {
            generatedText(text);
        }
        SortedMap<String, SortedSet<String>> missing = missing();
        line(text, "CAVE_CENSUS_REFERENCES referenced=%d missing=%d shapes=%d unused_shapes=%d", references.biomes().size(), missing.size(),
                shapes.size(), unusedShapes().size());
        missing.forEach((String biome, SortedSet<String> sources) -> line(text, "  never appears: %s (%s)", biome, String.join(", ", sources)));
        unusedShapes().forEach((String shape, SortedSet<String> hosts) -> line(text, "  unused shape: %s (%s)", shape,
                hosts.isEmpty() ? "nothing lists it" : "listed only by " + String.join(", ", hosts)));
        return text.toString();
    }

    private void mapText(StringBuilder text, Seed seed) {
        CaveMap.Options options = seed.map().options();
        double points = (double) options.points() * options.points();
        line(text, "CAVE_CENSUS_MAP seed=%d blocks=%d points=%.0f lines=%d step=%d regions=%d rooms=%d missing=%d seconds=%.1f", seed.seed(),
                options.blocks(), points, 2 * options.lines(), options.step(), seed.map().regions().size(), seed.map().rooms().size(),
                references.missing(seed.appearing()).size(), seed.seconds());
        for (CaveMap.Layer layer : seed.map().layers()) {
            SortedMap<String, CaveMap.Cover> cover = layer.cover();
            line(text, "  %s, Y %d to %d, %d biomes: share, then chord mean/median along X and Z", layer.name(), layer.minY(), layer.maxY(), cover.size());
            cover.entrySet().stream().sorted(Comparator.comparingLong((Map.Entry<String, CaveMap.Cover> entry) -> -entry.getValue().points()))
                    .forEach((Map.Entry<String, CaveMap.Cover> entry) -> line(text, "    %-42s %7.3f%%  X %6.1f/%-4d Z %6.1f/%-4d", entry.getKey(),
                            100D * entry.getValue().points() / points, entry.getValue().alongX().mean(), entry.getValue().alongX().percentile(0.5D),
                            entry.getValue().alongZ().mean(), entry.getValue().alongZ().percentile(0.5D)));
        }
        SortedMap<String, SortedSet<String>> missing = references.missing(seed.appearing());
        if (!missing.isEmpty()) {
            line(text, "  not on this map: %s", String.join(", ", missing.keySet()));
        }
    }

    private void generatedText(StringBuilder text) {
        CaveTally overall = generated.overall();
        line(text, "CAVE_CENSUS_GENERATED seed=%d areas=%d area_chunks=%d chunks=%d seconds=%.1f", generated.seed(), generated.sites().size(),
                generated.areaChunks(), generated.chunks(), generated.seconds());
        line(text, "  %-42s %6s  %-13s %-15s %-16s %-23s %s", "biome", "open%", "headroom", "span", "cells h/s p50", "filled fluid/solid/decor", "light");
        generated.byBiome().forEach((String biome, CaveTally tally) -> {
            if (references.biomes().containsKey(biome)) {
                tallyLine(text, biome, tally);
            }
        });
        tallyLine(text, "all sampled areas", overall);
        for (Map.Entry<String, CaveTally> entry : generated.byBiome().entrySet()) {
            if (!references.biomes().containsKey(entry.getKey())) {
                continue;
            }
            CaveTally tally = entry.getValue();
            line(text, "  %s", entry.getKey());
            line(text, "    carved by %s", common(sources(tally), Integer.MAX_VALUE));
            line(text, "    floors    %s", surface(tally.floors()));
            line(text, "    walls     %s", surface(tally.walls()));
            line(text, "    ceilings  %s", surface(tally.ceilings()));
            line(text, "    inside    %s", surface(tally.inside()));
            line(text, "    light     %s", tally.lights().isEmpty() ? "none" : tally.lights().toString());
        }
        SortedSet<String> uncarved = uncarvedShapes();
        line(text, "CAVE_CENSUS_SHAPES carved=%d not_carved=%d", shapes.size() - uncarved.size(), uncarved.size());
        line(text, "  no cell in any sampled area: %s", String.join(", ", uncarved));
    }

    private void tallyLine(StringBuilder text, String name, CaveTally tally) {
        CaveLengths headroom = tally.headroom();
        CaveLengths spans = tally.spans();
        line(text, "  %-42s %6.2f  %-13s %-15s %-16s %-23s %s", name, percent(tally.open(), tally.cells()),
                headroom.percentile(0.5D) + "/" + headroom.percentile(0.95D) + "/" + headroom.max(),
                spans.percentile(0.5D) + "/" + spans.percentile(0.95D) + "/" + spans.max() + (tally.clippedSpans() > 0L ? "+" : ""),
                headroom.cellPercentile(0.5D) + "/" + spans.cellPercentile(0.5D),
                String.format(Locale.ROOT, "%.1f/%.1f/%.1f", percent(tally.filled(CaveBlocks.Kind.FLUID), tally.carved()),
                        percent(tally.filled(CaveBlocks.Kind.SOLID), tally.carved()), percent(tally.filled(CaveBlocks.Kind.DECOR), tally.carved())),
                tally.lights().values().stream().mapToInt(Integer::intValue).max().orElse(0));
    }

    public String json() {
        JsonObject root = new JsonObject();
        root.add("referenced", sets(references.biomes()));
        root.add("neverAppears", sets(missing()));
        root.addProperty("shapeFiles", shapes.size());
        root.add("unusedShapes", sets(unusedShapes()));
        JsonArray maps = new JsonArray();
        for (Seed seed : seeds) {
            maps.add(mapJson(seed));
        }
        root.add("maps", maps);
        if (generated != null) {
            root.add("generated", generatedJson());
        }
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(root);
    }

    private JsonObject mapJson(Seed seed) {
        CaveMap map = seed.map();
        JsonObject json = new JsonObject();
        json.addProperty("seed", seed.seed());
        json.addProperty("seconds", seed.seconds());
        json.addProperty("blocks", map.options().blocks());
        json.addProperty("points", (long) map.options().points() * map.options().points());
        json.addProperty("step", map.options().step());
        json.add("neverAppears", sets(references.missing(seed.appearing())));
        JsonObject regions = new JsonObject();
        map.regions().forEach(regions::addProperty);
        json.add("regions", regions);
        JsonArray layers = new JsonArray();
        for (CaveMap.Layer layer : map.layers()) {
            JsonObject biomes = new JsonObject();
            layer.cover().forEach((String biome, CaveMap.Cover cover) -> {
                JsonObject entry = new JsonObject();
                entry.addProperty("share", share(map, cover));
                entry.addProperty("meanX", cover.alongX().mean());
                entry.addProperty("medianX", cover.alongX().percentile(0.5D));
                entry.addProperty("meanZ", cover.alongZ().mean());
                entry.addProperty("medianZ", cover.alongZ().percentile(0.5D));
                biomes.add(biome, entry);
            });
            JsonObject sheet = new JsonObject();
            sheet.addProperty("name", layer.name());
            sheet.addProperty("minY", layer.minY());
            sheet.addProperty("maxY", layer.maxY());
            sheet.add("biomes", biomes);
            layers.add(sheet);
        }
        json.add("layers", layers);
        SortedMap<String, Integer> rooms = new TreeMap<>();
        map.rooms().forEach((CaveMap.Room room) -> rooms.merge(room.definition(), 1, Integer::sum));
        JsonObject roomCounts = new JsonObject();
        rooms.forEach(roomCounts::addProperty);
        json.add("rooms", roomCounts);
        return json;
    }

    private JsonObject generatedJson() {
        JsonObject json = new JsonObject();
        json.addProperty("seed", generated.seed());
        json.addProperty("seconds", generated.seconds());
        json.addProperty("chunks", generated.chunks());
        json.addProperty("areaChunks", generated.areaChunks());
        JsonArray sites = new JsonArray();
        for (CaveSite site : generated.sites()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("biome", site.target());
            entry.addProperty("origin", site.origin());
            entry.addProperty("x", site.blockX());
            entry.addProperty("z", site.blockZ());
            sites.add(entry);
        }
        json.add("sites", sites);
        json.add("overall", tallyJson(generated.overall()));
        JsonObject biomes = new JsonObject();
        generated.byBiome().forEach((String biome, CaveTally tally) -> biomes.add(biome, tallyJson(tally)));
        json.add("biomes", biomes);
        JsonArray uncarved = new JsonArray();
        uncarvedShapes().forEach(uncarved::add);
        json.add("shapesNotCarved", uncarved);
        return json;
    }

    private JsonObject tallyJson(CaveTally tally) {
        JsonObject json = new JsonObject();
        json.addProperty("cells", tally.cells());
        json.addProperty("carved", tally.carved());
        json.addProperty("open", tally.open());
        json.addProperty("openPercent", percent(tally.open(), tally.cells()));
        json.add("headroom", lengths(tally.headroom()));
        JsonObject spans = lengths(tally.spans());
        spans.addProperty("clipped", tally.clippedSpans());
        json.add("spans", spans);
        JsonObject filled = new JsonObject();
        filled.addProperty("fluid", percent(tally.filled(CaveBlocks.Kind.FLUID), tally.carved()));
        filled.addProperty("solid", percent(tally.filled(CaveBlocks.Kind.SOLID), tally.carved()));
        filled.addProperty("decor", percent(tally.filled(CaveBlocks.Kind.DECOR), tally.carved()));
        json.add("filledPercent", filled);
        JsonObject carvers = new JsonObject();
        sources(tally).forEach(carvers::addProperty);
        json.add("carvedBy", carvers);
        json.add("floors", surfaceJson(tally.floors()));
        json.add("walls", surfaceJson(tally.walls()));
        json.add("ceilings", surfaceJson(tally.ceilings()));
        json.add("inside", surfaceJson(tally.inside()));
        JsonObject lights = new JsonObject();
        tally.lights().forEach(lights::addProperty);
        json.add("lights", lights);
        return json;
    }

    private static JsonObject lengths(CaveLengths lengths) {
        JsonObject json = new JsonObject();
        json.addProperty("runs", lengths.count());
        json.addProperty("mean", lengths.mean());
        json.addProperty("p50", lengths.percentile(0.5D));
        json.addProperty("p95", lengths.percentile(0.95D));
        json.addProperty("max", lengths.max());
        json.addProperty("cellP50", lengths.cellPercentile(0.5D));
        return json;
    }

    private JsonObject surfaceJson(CaveCounter counter) {
        Map<String, Long> names = counter.byName(generated.generator().blocks());
        JsonObject json = new JsonObject();
        json.addProperty("distinct", names.size());
        JsonObject common = new JsonObject();
        sorted(names).stream().limit(COMMON_BLOCKS).forEach((Map.Entry<String, Long> entry) -> common.addProperty(entry.getKey(), entry.getValue()));
        json.add("common", common);
        return json;
    }

    public String tsv() {
        StringBuilder table = new StringBuilder("biome\tsources\tsheet");
        for (Seed seed : seeds) {
            table.append("\tshare_").append(seed.seed()).append("\tmean_chord_").append(seed.seed()).append("\tmedian_chord_").append(seed.seed());
        }
        table.append("\tcells\topen_percent\theadroom_p50\theadroom_p95\theadroom_max\tspan_p50\tspan_p95\tspan_max\tclipped_span_percent"
                + "\theadroom_cell_p50\tspan_cell_p50\tfluid_percent\tsolid_percent\tdecor_percent\tfloor_blocks\twall_blocks\tceiling_blocks"
                + "\tinside_blocks\tlight\tshapes\n");
        SortedMap<String, CaveTally> tallies = generated == null ? new TreeMap<>() : generated.byBiome();
        for (Map.Entry<String, SortedSet<String>> reference : references.biomes().entrySet()) {
            String biome = reference.getKey();
            table.append(biome).append('\t').append(String.join("; ", reference.getValue())).append('\t').append(sheet(biome));
            for (Seed seed : seeds) {
                CaveMap.Cover cover = cover(seed.map(), biome);
                if (cover == null) {
                    table.append("\t0\t\t");
                    continue;
                }
                CaveLengths chords = new CaveLengths();
                chords.merge(cover.alongX());
                chords.merge(cover.alongZ());
                table.append(String.format(Locale.ROOT, "\t%.6f\t%.1f\t%d", share(seed.map(), cover), chords.mean(), chords.percentile(0.5D)));
            }
            CaveTally tally = tallies.get(biome);
            table.append(tally == null ? "\t".repeat(20) : tallyRow(tally)).append('\n');
        }
        return table.toString();
    }

    private String tallyRow(CaveTally tally) {
        CaveBlocks blocks = generated.generator().blocks();
        return String.format(Locale.ROOT, "\t%d\t%.3f\t%d\t%d\t%d\t%d\t%d\t%d\t%.2f\t%d\t%d\t%.2f\t%.2f\t%.2f\t%d\t%d\t%d\t%d\t%s\t%s", tally.cells(),
                percent(tally.open(), tally.cells()), tally.headroom().percentile(0.5D), tally.headroom().percentile(0.95D), tally.headroom().max(),
                tally.spans().percentile(0.5D), tally.spans().percentile(0.95D), tally.spans().max(),
                percent(tally.clippedSpans(), tally.spans().count()), tally.headroom().cellPercentile(0.5D), tally.spans().cellPercentile(0.5D),
                percent(tally.filled(CaveBlocks.Kind.FLUID), tally.carved()), percent(tally.filled(CaveBlocks.Kind.SOLID), tally.carved()),
                percent(tally.filled(CaveBlocks.Kind.DECOR), tally.carved()), tally.floors().byName(blocks).size(), tally.walls().byName(blocks).size(),
                tally.ceilings().byName(blocks).size(), tally.inside().byName(blocks).size(), String.join(",", tally.lights().keySet()),
                common(sources(tally), Integer.MAX_VALUE));
    }

    private String sheet(String biome) {
        for (Seed seed : seeds) {
            for (CaveMap.Layer layer : seed.map().layers()) {
                if (layer.cover().containsKey(biome)) {
                    return layer.name();
                }
            }
            if (seed.map().roomBiomes().contains(biome)) {
                return "rooms";
            }
        }
        return "never";
    }

    private static CaveMap.Cover cover(CaveMap map, String biome) {
        for (CaveMap.Layer layer : map.layers()) {
            CaveMap.Cover cover = layer.cover().get(biome);
            if (cover != null) {
                return cover;
            }
        }
        return null;
    }

    private static double share(CaveMap map, CaveMap.Cover cover) {
        return cover.points() / ((double) map.options().points() * map.options().points());
    }

    private Map<String, Long> sources(CaveTally tally) {
        Map<String, Long> named = new TreeMap<>();
        tally.sources().forEach((Integer source, Long count) -> named.put(generated.generator().sources().name(source), count));
        return named;
    }

    private String surface(CaveCounter counter) {
        Map<String, Long> names = counter.byName(generated.generator().blocks());
        return names.size() + " blocks: " + common(names, COMMON_BLOCKS);
    }

    private static String common(Map<String, Long> counts, int limit) {
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        return String.join(", ", sorted(counts).stream().limit(limit)
                .map((Map.Entry<String, Long> entry) -> String.format(Locale.ROOT, "%s %.1f%%", entry.getKey(), percent(entry.getValue(), total))).toList());
    }

    private static List<Map.Entry<String, Long>> sorted(Map<String, Long> counts) {
        List<Map.Entry<String, Long>> entries = new ArrayList<>(counts.entrySet());
        entries.sort(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
        return entries;
    }

    private static JsonElement sets(SortedMap<String, SortedSet<String>> sets) {
        JsonObject json = new JsonObject();
        sets.forEach((String key, SortedSet<String> values) -> {
            JsonArray array = new JsonArray();
            values.forEach(array::add);
            json.add(key, array);
        });
        return json;
    }

    private static double percent(long part, long whole) {
        return whole == 0L ? 0D : 100D * part / whole;
    }

    private static void line(StringBuilder text, String format, Object... values) {
        text.append(String.format(Locale.ROOT, format, values)).append('\n');
    }
}
