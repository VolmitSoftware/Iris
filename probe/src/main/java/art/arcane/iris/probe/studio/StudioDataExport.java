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

package art.arcane.iris.probe.studio;

import art.arcane.iris.pack.StudioValidationCases;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.LegacyBlockRenames;
import art.arcane.iris.probe.BlockTable;
import art.arcane.iris.probe.StubPlatform;
import art.arcane.iris.studio.map.StudioShapes;
import art.arcane.iris.structure.layout.IrisObjectDoor;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Queue;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Stream;

/**
 * Writes {@code iris.zip}, the archive Iris Studio reads every Iris and Minecraft fact from.
 */
public final class StudioDataExport {
    private static final List<String> BROWSER_MODULE = List.of("noise.js", "noise.wasm", "noise-script.js", "reads.json");
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();

    private StudioDataExport() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 5) {
            throw new IllegalArgumentException("Expected output archive, folder of the Minecraft files, source folder of the core, folder of the browser module and Iris version");
        }
        Path output = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(output.getParent());
        Path minecraft = Path.of(args[1]);
        Path work = Files.createTempDirectory("iris-studio-data-");
        try {
            StudioArchive.write(output, export(work, Files.readAllBytes(minecraft.resolve("registries.json")),
                    Files.readAllBytes(minecraft.resolve("placed-blocks.json")), Files.readAllBytes(minecraft.resolve("block-joins.json")), Path.of(args[2]), Path.of(args[3]), args[4]));
        } finally {
            delete(work);
        }
    }

    static SortedMap<String, byte[]> export(Path work, byte[] registries, byte[] placedBlocks, byte[] blockJoins, Path coreSources, Path browserModule, String irisVersion) throws IOException {
        SortedMap<String, byte[]> entries = new TreeMap<>();
        Queue<Throwable> failures = new ConcurrentLinkedQueue<>();
        StudioPlatform.bind(work);
        StubPlatform.errorSink(failures::add);
        IrisData pack = IrisData.get(work.resolve("blank").toFile());
        try {
            StudioModel model = StudioModel.of(pack);
            entries.put("schemas.json", json(StudioSchemas.export(pack)));
            JsonObject options = StudioOptions.export(pack, model);
            BlockTable blocks = BlockTable.read(Files.write(work.resolve("registries.json"), registries));
            addRecipes(entries, options, work, blocks, JsonParser.parseString(new String(blockJoins, StandardCharsets.UTF_8)).getAsJsonObject());
            entries.put("options.json", json(options));
            entries.put("defaults.json", json(StudioDefaults.export(pack, model)));
            entries.put("limits.json", json(StudioLimits.export()));
            entries.put("registries.json", registries);
            entries.put("placed-blocks.json", placedBlocks);
            entries.put("tiles.json", json(StudioTiles.export(blocks)));
            entries.put("golden/tiles.json", json(StudioTiles.golden()));
            entries.put("golden/doors.json", json(StudioDoors.golden()));
            entries.put("engine.dart", StudioEngine.dart(coreSources).getBytes(StandardCharsets.UTF_8));
            entries.put("golden/engine.json", json(StudioEngine.golden()));
            entries.put("shapes.json", StudioShapes.files());
            entries.put("tints.json", json(StudioShapes.tints(blocks)));
            entries.put("golden/shapes.json", json(StudioShapes.golden(blocks)));
            for (String file : BROWSER_MODULE) {
                entries.put("browser/" + file, Files.readAllBytes(browserModule.resolve(file)));
            }
            StudioNoiseStyles.tiles(entries);
            entries.put("golden/noise.json", json(StudioNoiseStyles.golden()));
            requireNone(failures);
            entries.put("golden/validation.json", json(StudioValidationCases.export(work.resolve("validation"))));
            entries.put("golden/expressions.json", json(StudioExpressions.golden()));
        } finally {
            pack.close();
            StudioPlatform.unbind();
        }
        entries.put("manifest.json", json(StudioArchive.manifest(entries, irisVersion)));
        return entries;
    }

    private static void addRecipes(SortedMap<String, byte[]> entries, JsonObject options, Path work, BlockTable blocks, JsonObject blockJoins) throws IOException {
        StubPlatform.blocks(blocks);
        try {
            StudioCarriers.describe(options, blocks, blockJoins);
            options.add("looseBlocks", StudioJoins.looseBlocks(blocks));
            options.addProperty("nowhereKind", IrisObjectDoor.NOWHERE);
            options.add("renamedBlocks", GSON.toJsonTree(new TreeMap<>(LegacyBlockRenames.names())));
            entries.put("golden/strands.json", json(StudioStrands.golden(work.resolve("strands"))));
            entries.put("golden/joined.json", json(StudioJoins.golden(work.resolve("joined"))));
            entries.put("golden/hands.json", json(StudioHands.golden(work.resolve("hands"))));
        } finally {
            StubPlatform.blocks(null);
        }
    }

    // Iris reports a schema or pack it cannot read and carries on, which would leave a gap in the archive.
    private static void requireNone(Queue<Throwable> failures) {
        if (!failures.isEmpty()) {
            IllegalStateException failure = new IllegalStateException("Iris reported errors while the Studio data was written");
            failures.forEach(failure::addSuppressed);
            throw failure;
        }
    }

    static void delete(Path directory) throws IOException {
        List<Path> paths;
        try (Stream<Path> found = Files.walk(directory)) {
            paths = found.sorted(Comparator.reverseOrder()).toList();
        }
        for (Path path : paths) {
            Files.delete(path);
        }
    }

    private static byte[] json(JsonElement value) {
        return GSON.toJson(value).getBytes(StandardCharsets.UTF_8);
    }
}
