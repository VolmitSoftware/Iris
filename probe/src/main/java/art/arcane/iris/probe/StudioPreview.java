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

package art.arcane.iris.probe;

import art.arcane.iris.generation.hydrology.engine.HydrologyPregeneration;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.generation.image.CompiledIrisImageMap;
import art.arcane.iris.generation.image.IrisImage;
import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.generation.mantle.CavePreview;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationSessionLease;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.graph.StructureAssemblyResult;
import art.arcane.iris.structure.graph.StructureGraphCatalog;
import art.arcane.iris.structure.graph.StructureGraphCompilation;
import art.arcane.iris.structure.placement.AssemblyReplay;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.structure.placement.StructureAssembler;
import art.arcane.iris.structure.placement.StructurePlacementScope;
import art.arcane.iris.studio.map.PackGeneratorSampler;
import art.arcane.iris.studio.map.StudioPicks;
import art.arcane.iris.studio.map.StudioWindow;
import art.arcane.iris.studio.map.components.MapLabels;
import art.arcane.iris.studio.map.components.MapLayer;
import art.arcane.iris.studio.map.components.MapStyle;
import art.arcane.iris.studio.map.components.MapTile;
import art.arcane.iris.studio.map.components.MapTileRenderer;
import art.arcane.iris.studio.map.components.PickDisplay;
import art.arcane.iris.studio.map.components.StudioPoolOverlay;
import art.arcane.iris.studio.map.components.TileType;
import art.arcane.iris.studio.render.IrisRenderer;
import art.arcane.volmlib.util.function.NoiseProvider;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import com.google.gson.Gson;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

/**
 * Serves previews of one immutable pack and seed to Iris Studio. Requests arrive on stdin; results are files in the
 * working folder, announced by a STUDIO_ line on stdout.
 */
public final class StudioPreview {
    private static final Gson JSON = new Gson();
    private static final Path RESULT = Path.of("preview.bin");
    private static final int MAX_GRID = 2048;
    private static final long PROGRESSIVE_BUDGET_NANOS = 250_000_000L;
    private static final long WATER_BUDGET_NANOS = 30_000_000_000L;
    private static final long WATER_RETRY_NANOS = 1_000_000_000L;

    private final String dimension;
    private final long seed;
    private final Engine engine;
    private final MapTileRenderer renderer;
    private final StudioPools pools = new StudioPools();
    private TileKey last;
    private MapTile cached;
    private MapTileRenderer.TileRender pendingWater;
    private String measurements;
    private List<String> surfaceMaterials;
    private StudioPools.Projection poolPixels;
    private MapTile withPools;
    private boolean complete;
    private long waterRevision;
    private long lastSample;
    private Thread focus;
    private Partial partial;

    private StudioPreview(Engine engine, String dimension, long seed) {
        this.dimension = dimension;
        this.seed = seed;
        this.engine = engine;
        this.renderer = new MapTileRenderer(engine);
    }

    public static void main(String[] args) {
        int code = 0;
        ImageIO.setUseCache(false);
        try {
            run(args[0], Long.parseLong(args[1]), args);
        } catch (Throwable error) {
            error.printStackTrace();
            code = 1;
        }
        System.exit(code);
    }

    private static void run(String dimension, long seed, String[] args) throws Exception {
        progress("Validating the draft with Iris");
        StudioBlocks.load(Path.of("input"));
        try (RealPackProbeSupport.Workspace workspace =
                     RealPackProbeSupport.openWorkspace(new File("input"), dimension, "[studio]")) {
            progress("Loading " + dimension + " and its generators");
            try (RealPackProbeSupport.EngineSession session = workspace.openEngine(seed, false, "studio");
                 BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
                if (args.length > 2 && args[2].equals("window")) {
                    new StudioWindow(session.engine(), dimension, workspace.pack().toPath())
                            .show(Integer.parseInt(args[3]), Integer.parseInt(args[4]), args[5],
                                    Boolean.parseBoolean(args[6]), args.length > 7 && args[7].equals("check"));
                    return;
                }
                StudioPreview preview = new StudioPreview(session.engine(), dimension, seed);
                RealPackProbeSupport.drainReported();
                for (String line = reader.readLine(); line != null && !line.equals("quit"); line = reader.readLine()) {
                    preview.serve(line.split(" "));
                    for (Throwable issue : RealPackProbeSupport.drainReported()) {
                        System.err.println("Iris reported " + issue);
                    }
                    System.out.println("STUDIO_READY");
                }
            }
        }
    }

    private void serve(String[] request) throws Exception {
        // Generation writes the same result file and can add cave pools.
        if (!request[0].equals("map")) {
            partial = null;
        }
        if (request[0].equals("chunk") || request[0].equals("region")) {
            surfaceMaterials = null;
        }
        int x = Integer.parseInt(request[1]);
        int z = Integer.parseInt(request[2]);
        switch (request[0]) {
            case "chunk" -> chunk(x, z);
            case "region" -> StudioRegion.write(engine, x, z, Integer.parseInt(request[3]), RESULT, pools);
            case "map" -> map(x, z, request);
            case "noise" -> noise(engine.getData(), seed, x, z, request);
            case "cave" -> cave(x, z, request);
            case "assemble" -> assemble(value(request[3]), Long.parseLong(request[4]),
                    request[5].equals("-") ? OptionalDouble.empty() : OptionalDouble.of(Double.parseDouble(request[5])));
            default -> throw new IllegalArgumentException("Unknown preview operation");
        }
    }

    private static void progress(String message) {
        System.out.println("STUDIO_PROGRESS " + message);
    }

    private static String value(String token) {
        return token.equals("-") ? null : new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
    }

    private static DataOutputStream open(Path file) throws IOException {
        return new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)));
    }

    private void chunk(int x, int z) throws IOException {
        progress("Generating chunk " + x + ", " + z);
        RealPackProbeSupport.GeneratedChunk chunk = RealPackProbeSupport.generateChunk(engine, x, z);
        pools.record(engine, chunk);
        progress("Reading " + chunk.height() + " levels");
        ChunkDump.Header header = new ChunkDump.Header(dimension, seed, engine.getMinHeight(), chunk.height());
        try (ChunkDump.Writer writer = new ChunkDump.Writer(RESULT, header)) {
            writer.write(ChunkDump.capture(x, z, chunk.blocks(), chunk.biomes(), chunk.height()));
        }
    }

    private void assemble(String key, long assemblySeed, OptionalDouble decay) throws Exception {
        progress("Compiling " + key);
        try (GenerationSessionLease lease = engine.acquireGenerationLease("studio_replay")) {
            IrisData data = engine.getData();
            IrisStructure structure = data.getStructureLoader().load(key, false);
            if (structure == null) {
                throw new IllegalArgumentException("Missing structure " + key);
            }
            if (structure.getLayout() != null) {
                progress("Planning " + key);
                Files.writeString(RESULT, JSON.toJson(StudioLayout.sample(data, structure, assemblySeed, decay)));
                return;
            }
            StructureGraphCompilation graph = StructureGraphCatalog.compile(data, structure);
            progress("Assembling " + key);
            AssemblyReplay replay = StructureAssembler.replay(graph, assemblySeed);
            // The replay has bounds but no rotations, so the same seed is placed again for the model transforms.
            StructureAssemblyResult layout = StructureAssembler.forCompilation(graph, new IrisPosition(0, 0, 0))
                    .assemble(new RNG(assemblySeed));
            Files.writeString(RESULT, JSON.toJson(Map.of("replay", replay,
                    "transforms", transforms(layout.pieces()), "diagnostics", graph.getDiagnostics())));
        }
    }

    private static List<Map<String, Object>> transforms(List<PlacedStructurePiece> pieces) {
        return pieces.stream().map(piece -> Map.<String, Object>of(
                "x", piece.getX(), "y", piece.getY(), "z", piece.getZ(),
                "north", piece.getRotation().rotate(IrisDirection.NORTH_NEGATIVE_Z).name(),
                "object", piece.getPiece().getObject())).toList();
    }

    private void cave(int x, int z, String[] args) throws Exception {
        int y = Integer.parseInt(args[3]);
        String key = value(args[4]);
        progress("Sampling " + (key == null ? "combined carving" : key));
        CavePreview volume = CavePreview.sample(engine, x, y, z, key == null ? CavePreview.COMBINED : key, Long.parseLong(args[5]));
        Map<String, Integer> biomes = new LinkedHashMap<>();
        int n = CavePreview.SIZE;
        try (DataOutputStream out = open(RESULT)) {
            for (int j = 0; j < n; j++) {
                for (int k = 0; k < n; k++) {
                    for (int i = 0; i < n; i++) {
                        out.writeByte(volume.cell(i, j, k).ordinal());
                        String biome = volume.biome(i, j, k);
                        out.writeShort(biome == null ? 0 : biomes.computeIfAbsent(biome, name -> biomes.size() + 1));
                        if (volume.hasDensity()) {
                            out.writeFloat(volume.density(i, j, k));
                        }
                    }
                }
            }
        }
        Files.writeString(Path.of("cave.json"), JSON.toJson(Map.of(
                "origin", new int[]{volume.x0(), volume.y0(), volume.z0()}, "size", n,
                "seed", Long.toString(volume.seed()), "density", volume.hasDensity(), "biomes", biomes.keySet())));
    }

    public static void noise(IrisData data, long seed, int x, int z, String[] args) throws IOException {
        String key = value(args[3]);
        double step = Double.parseDouble(args[4]);
        int size = Integer.parseInt(args[5]);
        if (size < 1 || size > MAX_GRID || !Double.isFinite(step) || step <= 0) {
            throw new IllegalArgumentException("Invalid sampling grid");
        }
        NoiseProvider sampler = sampler(data, seed, key, args[6]);
        progress("Sampling " + key);
        try (DataOutputStream out = open(RESULT)) {
            for (int j = 0; j < size; j++) {
                for (int i = 0; i < size; i++) {
                    out.writeFloat((float) sampler.noise(x + (i - size / 2) * step, z + (j - size / 2) * step));
                }
            }
        }
    }

    private static NoiseProvider sampler(IrisData data, long seed, String key, String type) {
        PackRuntime runtime = data.standalonePackRuntime();
        if (type.equals("image")) {
            IrisImageMap definition = data.getImageMapLoader().load(key);
            IrisImage image = data.getImageLoader().load(definition.getSource());
            return CompiledIrisImageMap.compile(definition, image)::sampleNormalized;
        }
        if (type.equals("expression")) {
            if (data.getExpressionLoader().load(key) == null) {
                throw new IllegalArgumentException("Missing " + key);
            }
            CNG style = new IrisGeneratorStyle().setExpression(key).create(seed, runtime);
            return (a, b) -> style.noise(a, b);
        }
        IrisGenerator generator = data.getGeneratorLoader().load(key);
        if (generator == null) {
            throw new IllegalArgumentException("Missing " + key);
        }
        return PackGeneratorSampler.of(generator, runtime, seed);
    }

    // A start is only a candidate: terrain, water and assembly checks happen during generation.
    private void placementStarts(int x, int z, double span, String target) throws IOException {
        if (!(span > 0 && span <= 4096)) {
            throw new IllegalArgumentException("Invalid placement extent");
        }
        progress("Checking structure placements");
        int left = (int) Math.ceil((x - span / 2 - 8) / 16);
        int top = (int) Math.ceil((z - span / 2 - 8) / 16);
        List<int[]> starts = new ArrayList<>();
        for (int cz = top; cz * 16L + 8 < z + span / 2; cz++) {
            for (int cx = left; cx * 16L + 8 < x + span / 2; cx++) {
                if (startsStructure(cx, cz, target)) {
                    starts.add(new int[]{cx, cz});
                }
            }
        }
        Files.writeString(Path.of("starts.json"), JSON.toJson(starts));
    }

    private boolean startsStructure(int cx, int cz, String target) {
        return !StructurePlacementScope.startsAt(engine, cx, cz, (IrisStructurePlacement placement) -> placement.hasIrisStructures()
                && (target.equals("*") || placement.getStructures().contains(target))).isEmpty();
    }

    private long revision() {
        return renderer.previewRevision() + renderer.riverRevision();
    }

    // A fall at the edge of the view can start in the next chunk, so the ring around it must be planned as well.
    private boolean waterReady(MapTileRenderer.TileRender job, TileKey key) {
        if (!job.complete()) {
            return false;
        }
        if (key.layer().type() != TileType.RIVER || key.step() > 2) {
            return true;
        }
        HydrologyRuntime runtime = engine.getComplex().getHydrologyRuntime();
        if (!runtime.enabled()) {
            return true;
        }
        double radius = key.size() * key.step() / 2;
        int x0 = (int) Math.floor(key.x() - radius) >> 4;
        int z0 = (int) Math.floor(key.z() - radius) >> 4;
        int x1 = ((int) Math.ceil(key.x() + radius) - 1) >> 4;
        int z1 = ((int) Math.ceil(key.z() + radius) - 1) >> 4;
        boolean ready = true;
        for (int x = x0 - 1; x <= x1 + 1; x++) {
            ready &= !runtime.rasterPreview(x, z0 - 1).provisional();
            ready &= !runtime.rasterPreview(x, z1 + 1).provisional();
        }
        for (int z = z0; z <= z1; z++) {
            ready &= !runtime.rasterPreview(x0 - 1, z).provisional();
            ready &= !runtime.rasterPreview(x1 + 1, z).provisional();
        }
        return ready;
    }

    // Planning the centre chunk in the foreground gives its catchment priority over offscreen shading.
    private void focusWater(int x, int z) {
        if (focus != null && focus.isAlive()) {
            return;
        }
        HydrologyRuntime runtime = engine.getComplex().getHydrologyRuntime();
        if (!runtime.enabled()) {
            return;
        }
        focus = Thread.startVirtualThread(() -> {
            try (GenerationSessionLease lease = engine.acquireGenerationLease("studio_water");
                 HydrologyPregeneration area = runtime.openPregeneration()) {
                // Without a bound, prefetch settings would grow this one request past its neighbours.
                area.bound(x >> 9, z >> 9, x >> 9, z >> 9);
                runtime.raster(x >> 4, z >> 4);
            } catch (Exception error) {
                System.err.println("Water focus failed: " + error);
            }
        });
    }

    private void map(int x, int z, String[] args) throws Exception {
        Partial previous = partial;
        partial = null;
        TileType type = TileType.valueOf(args[3]);
        double step = Double.parseDouble(args[4]);
        int size = Integer.parseInt(args[5]);
        if (size < 1 || size > MAX_GRID) {
            throw new IllegalArgumentException("Invalid map dimensions");
        }
        boolean shade = Boolean.parseBoolean(args[6]);
        String region = args.length > 10 ? value(args[10]) : null;
        String highlight = args.length > 11 ? value(args[11]) : null;
        String target = args.length > 14 ? value(args[14]) : null;
        boolean progressive = args.length > 15 && args[15].equals("progressive");
        if (target != null) {
            placementStarts(x, z, step * size, target);
        }
        MapLayer layer = region == null
                ? new MapLayer(type, null, PickDisplay.valueOf(args[9]), Boolean.parseBoolean(args[8]))
                : MapLayer.regionPreview(region, PickDisplay.valueOf(args[9]));
        MapStyle style = style(type, shade, Boolean.parseBoolean(args[7]), highlight);
        sample(new TileKey(x, z, step, size, layer), shade, progressive);
        MapTile tile = cached;
        measure(layer, x, z, size * step * (args.length > 12 ? Double.parseDouble(args[12]) : 1),
                size * step * (args.length > 13 ? Double.parseDouble(args[13]) : 1));
        progress("Drawing " + type.name().toLowerCase().replace('_', ' '));
        // The unshaded palette names the water type of a pixel whatever the shading and borders.
        BufferedImage plain = type == TileType.RIVER ? tile.image(MapStyle.PLAIN) : null;
        BufferedImage image = null;
        if (plain != null && progressive && !complete) {
            image = tile.image(style);
            partial = new Partial(args, plain, image);
            if (partial.matches(previous)) {
                System.out.println("STUDIO_UNCHANGED");
                return;
            }
        }
        Map<Short, Subject> labels = new LinkedHashMap<>();
        Map<Integer, Short> waterIds = new LinkedHashMap<>();
        if (plain != null) {
            labelWater(labels, waterIds);
        }
        if (surfaceMaterials == null) {
            boolean water = type == TileType.RIVER || layer.waterOverlay();
            poolPixels = water && step <= 16 ? pools.project(x, z, size, step) : new StudioPools.Projection();
            withPools = StudioPoolOverlay.apply(tile, renderer, step, poolPixels.wet(),
                    plain == null ? null : waterIds.keySet());
            surfaceMaterials = plain != null && complete && step > 0 && step <= 2
                    ? StudioWaterMaterials.write(engine, plain, waterIds.keySet(), poolPixels, size,
                    x - size * step / 2, z - size * step / 2, step) : List.of();
        }
        Files.writeString(Path.of("coverage.json"), JSON.toJson(Map.of(
                "complete", complete, "materials", surfaceMaterials)));
        if (image == null || withPools != tile) {
            image = withPools.image(style);
        }
        if (type == TileType.HEIGHT) {
            writeHeights(tile, size);
        }
        if (plain == null) {
            writeSubjects(tile, size, layer, labels);
        } else {
            if (highlight != null) {
                // MapTile caches the styled image, so a highlight dims a copy.
                image = new BufferedImage(image.getColorModel(), image.copyData(null), image.isAlphaPremultiplied(), null);
            }
            writeWater(plain, size, highlight, labels, waterIds, image);
        }
        Files.writeString(Path.of("labels.json"), JSON.toJson(labels.values()));
        ImageIO.write(image, "png", RESULT.toFile());
    }

    private MapStyle style(TileType type, boolean shade, boolean borders, String highlight) {
        MapStyle style = new MapStyle(shade, borders, null, renderer.defaultHeightRange());
        if (highlight == null || type == TileType.RIVER) {
            return style;
        }
        String key = highlight.substring(highlight.indexOf('/') + 1, highlight.lastIndexOf('.'));
        MapLabels.Kind kind = highlight.startsWith("regions/") ? MapLabels.Kind.REGION : MapLabels.Kind.BIOME;
        return style.withHighlight(new MapStyle.Highlight(kind, key, key));
    }

    private void sample(TileKey query, boolean shade, boolean progressive) throws InterruptedException {
        TileType type = query.layer().type();
        long revision = revision();
        boolean water = type == TileType.RIVER || query.layer().waterOverlay();
        if (query.equals(last) && cached != null && (!shade || cached.hasHeights())
                && (!water || (complete && revision == waterRevision))) {
            return;
        }
        int size = query.size();
        double step = query.step();
        progress("Sampling " + size + " × " + size + " map");
        // Partial frames of one tile share its rasters and terrain samples; a pan or zoom starts a new tile.
        boolean resume = pendingWater != null && query.equals(last) && (!shade || cached.hasHeights());
        if (!resume && type == TileType.RIVER && step <= 2) {
            focusWater(query.x(), query.z());
        }
        MapTileRenderer.TileRender job = resume ? pendingWater
                : renderer.prepareTile(query.x() - size * step / 2, query.z() - size * step / 2, step, size, query.layer(), shade);
        if (!resume || revision != waterRevision) {
            lastSample = System.nanoTime();
            cached = job.render(() -> false);
            complete = waterReady(job, query);
        }
        if (type == TileType.RIVER && !complete) {
            revision = planWater(job, query, revision, progressive ? PROGRESSIVE_BUDGET_NANOS : WATER_BUDGET_NANOS);
        }
        pendingWater = type == TileType.RIVER && !complete ? job : null;
        waterRevision = revision;
        last = query;
        if (!resume) {
            measurements = null;
        }
        surfaceMaterials = null;
    }

    private long planWater(MapTileRenderer.TileRender job, TileKey query, long start, long budget) throws InterruptedException {
        progress("Planning surface water");
        long revision = start;
        long started = System.nanoTime();
        while (!complete && System.nanoTime() - started < budget) {
            Thread.sleep(40);
            long next = revision();
            // Iris can drop a speculative request without a new revision, so the tile also retries on a timer.
            if (next == revision && System.nanoTime() - lastSample < WATER_RETRY_NANOS) {
                continue;
            }
            revision = next;
            lastSample = System.nanoTime();
            if (!job.complete()) {
                cached = job.render(() -> false);
            }
            complete = waterReady(job, query);
        }
        return revision;
    }

    private void measure(MapLayer layer, int x, int z, double width, double height) throws IOException {
        String area = width + "/" + height;
        if (area.equals(measurements)) {
            return;
        }
        if (layer.type().drawsPickNoise()) {
            progress("Measuring noise and picks");
        }
        Files.writeString(Path.of("picks.json"), JSON.toJson(StudioPicks.measure(engine, layer, x, z, width, height)));
        measurements = area;
    }

    private static void labelWater(Map<Short, Subject> labels, Map<Integer, Short> waterIds) {
        for (HydrologyFeatureType feature : IrisRenderer.mapWaterTypes()) {
            int color = IrisRenderer.hydrologyFeatureColor(feature) & 0xffffff;
            short id = (short) feature.code();
            String key = feature.key();
            labels.put(id, new Subject(id, "WATER", key,
                    Character.toUpperCase(key.charAt(0)) + key.substring(1).replace('_', ' '), color));
            waterIds.put(color, id);
        }
    }

    private void writeHeights(MapTile tile, int size) throws IOException {
        // Tile heights count from the dimension floor; Studio wants world Y.
        int floor = engine.getMinHeight();
        try (DataOutputStream out = open(Path.of("heights.bin"))) {
            for (int j = 0; j < size; j++) {
                for (int i = 0; i < size; i++) {
                    out.writeShort(floor + (int) Math.round(tile.heightAt(i, j)));
                }
            }
        }
    }

    private void writeSubjects(MapTile tile, int size, MapLayer layer, Map<Short, Subject> labels) throws IOException {
        try (DataOutputStream out = open(Path.of("labels.bin"))) {
            for (int j = 0; j < size; j++) {
                for (int i = 0; i < size; i++) {
                    short id = tile.subjectAt(i, j);
                    out.writeShort(id);
                    if (id != MapLabels.NONE && !labels.containsKey(id)) {
                        MapLabels.Label label = tile.labels().label(id);
                        labels.put(id, new Subject(id, label.kind().name(), label.key(), label.name(),
                                renderer.legendColor(label, layer.type()) & 0xffffff));
                    }
                }
            }
        }
    }

    private void writeWater(BufferedImage plain, int size, String highlight, Map<Short, Subject> labels,
                            Map<Integer, Short> waterIds, BufferedImage image) throws IOException {
        try (DataOutputStream out = open(Path.of("labels.bin"))) {
            for (int j = 0; j < size; j++) {
                for (int i = 0; i < size; i++) {
                    short id = waterIds.getOrDefault(plain.getRGB(i, j) & 0xffffff, (short) -1);
                    if (id < 0 && poolPixels.wet().get(j * size + i)) {
                        id = (short) HydrologyFeatureType.CAVE_POOL.code();
                    }
                    out.writeShort(id);
                    if (highlight != null && (id < 0 || !highlight.equals("water/" + labels.get(id).key()))) {
                        image.setRGB(i, j, (image.getRGB(i, j) & 0xfcfcfc) >>> 2);
                    }
                }
            }
        }
    }

    private record TileKey(int x, int z, double step, int size, MapLayer layer) {
    }

    private record Subject(short id, String kind, String key, String name, int color) {
    }

    // Shading can change without a feature change, and a dimmed highlight can hide a feature change, so both images count.
    private record Partial(String[] command, BufferedImage labels, BufferedImage styled) {
        private boolean matches(Partial other) {
            return other != null && Arrays.equals(command, other.command)
                    && samePixels(labels, other.labels) && samePixels(styled, other.styled);
        }

        private static boolean samePixels(BufferedImage a, BufferedImage b) {
            return a.getRaster().getDataBuffer() instanceof DataBufferInt left
                    && b.getRaster().getDataBuffer() instanceof DataBufferInt right
                    && Arrays.equals(left.getData(), right.getData());
        }
    }
}
