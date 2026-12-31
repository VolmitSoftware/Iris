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

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionStack;
import art.arcane.iris.pack.PackValidationResult;
import art.arcane.iris.pack.PackValidator;
import art.arcane.iris.pack.datapack.export.WorldgenDatapackExporter;
import art.arcane.iris.pack.datapack.export.WorldgenExportRequest;
import art.arcane.iris.pack.datapack.export.WorldgenExportResult;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.datapack.export.ir.ExportTopic;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.probe.StudioBlocks;
import art.arcane.volmlib.util.io.IO;
import com.google.gson.Gson;
import com.google.gson.JsonParser;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Validates, packages or converts the pack in {@code input} for Iris Studio. One process per export.
 */
public final class StudioExport {
    private static final int COMPRESSION_LEVEL = 9;

    private final Path root = Path.of(".").toAbsolutePath().normalize();
    private final Path output = root.resolve("product");
    private final List<String> errors = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private final Map<String, Object> report = new LinkedHashMap<>();

    private StudioExport() {
    }

    public static void main(String[] args) {
        StudioExport job = new StudioExport();
        try {
            StudioPlatform.bind(job.root);
            job.run(args);
        } catch (Throwable error) {
            error.printStackTrace();
            job.errors.add(error.toString());
        }
        try {
            job.report.put("errors", job.errors);
            job.report.put("warnings", job.warnings);
            Files.writeString(job.root.resolve("preview.bin"), new Gson().toJson(job.report));
        } catch (IOException error) {
            error.printStackTrace();
            System.exit(1);
        }
        System.exit(0);
    }

    private static void progress(String text) {
        System.out.println("STUDIO_PROGRESS " + text);
    }

    private void run(String[] args) throws IOException {
        String key = args[0];
        if (!key.matches("[a-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Invalid dimension key");
        }
        Path source = root.resolve("input");
        if (args[1].equals("limits")) {
            report.put("limits", limits(WorldgenDatapackExporter.limits(datapack(source, key, args))));
            return;
        }
        progress("Checking files and references with Iris");
        PackValidationResult validation = PackValidator.validateForPackaging(source.toFile());
        warnings.addAll(validation.getWarnings());
        errors.addAll(validation.getBlockingErrors());
        report.put("version", validation.getMinecraftVersion());
        if (!validation.isLoadable()) {
            return;
        }
        switch (args[1]) {
            case "validate" -> {
            }
            case "package" -> {
                progress("Compiling " + key + ".iris");
                compile(source, key, Boolean.parseBoolean(args[2]));
                verifyPackage(key);
            }
            case "datapack" -> exportDatapack(source, key, args);
            default -> throw new IllegalArgumentException("Unknown export operation");
        }
    }

    private void exportDatapack(Path source, String key, String[] args) throws IOException {
        WorldgenExportResult result = WorldgenDatapackExporter.create().export(datapack(source, key, args), stage -> progress("Datapack   •   " + stage));
        report.put("limits", limits(result.diagnostics()));
        if (!result.isSuccess()) {
            errors.add(result.message());
            return;
        }
        Files.move(result.output(), output);
        try (ZipFile zip = new ZipFile(output.toFile())) {
            if (zip.getEntry("pack.mcmeta") == null) {
                throw new IOException("Missing pack.mcmeta");
            }
            report.put("entries", zip.size());
        }
    }

    private WorldgenExportRequest datapack(Path source, String key, String[] args) throws IOException {
        // Buildings ask for the cracked, mossy and cut kinds of their blocks and use the ones the platform has.
        StudioBlocks.load(source);
        return WorldgenExportRequest.builder()
                .pack(source).dimension(key).version(args[2]).mode(args[3])
                .namespace(args[4]).objects(Boolean.parseBoolean(args[5]))
                .exportRoot(root.resolve("datapacks")).build();
    }

    /**
     * Each limit once, in the order of the topics, with the files it is about.
     */
    private static Collection<Limit> limits(List<ExportDiagnostic> diagnostics) {
        Map<ExportLimit, Limit> limits = new TreeMap<>(Comparator.comparing(ExportLimit::topic).thenComparing(Comparator.naturalOrder()));
        for (ExportDiagnostic diagnostic : new LinkedHashSet<>(diagnostics)) {
            limits.computeIfAbsent(diagnostic.limit(), id -> new Limit(id, id.topic(), id.text(), new ArrayList<>()))
                    .places().add(new Place(diagnostic.resource(), diagnostic.message()));
        }
        return limits.values();
    }

    private void compile(Path source, String key, boolean minify) throws IOException {
        StringBuilder hashes = new StringBuilder();
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("version", checkedDimensionVersion(source, key));
        Set<Path> directories = new HashSet<>();
        try (Stream<Path> files = Files.walk(source);
             ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(output)))) {
            zip.setLevel(COMPRESSION_LEVEL);
            for (Path input : files.filter(Files::isRegularFile).sorted().toList()) {
                Path relative = source.relativize(input);
                if (relative.getNameCount() < 2 || relative.toString().startsWith(".")) {
                    continue;
                }
                // Preserve the directory entries counted by the Studio export report.
                for (int depth = 1; depth < relative.getNameCount(); depth++) {
                    Path parent = relative.subpath(0, depth);
                    if (directories.add(parent)) {
                        zip.putNextEntry(new ZipEntry(parent.toString().replace('\\', '/') + "/"));
                        zip.closeEntry();
                    }
                }
                zip.putNextEntry(new ZipEntry(relative.toString().replace('\\', '/')));
                if (minify && input.toString().endsWith(".json")) {
                    String json = JsonParser.parseString(Files.readString(input)).toString();
                    zip.write(json.getBytes(StandardCharsets.UTF_8));
                    hashes.append(IO.hash(json));
                } else {
                    Files.copy(input, zip);
                    hashes.append(IO.hash(input.toFile()));
                }
                zip.closeEntry();
            }
            metadata.put("hash", IO.hash(hashes.toString()));
            metadata.put("time", System.currentTimeMillis());
            zip.putNextEntry(new ZipEntry("package.json"));
            zip.write(new Gson().toJson(metadata).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }

    private static int checkedDimensionVersion(Path source, String key) throws IOException {
        IrisData data = IrisData.openRuntime(source.toFile());
        try {
            IrisDimension dimension = data.getDimensionLoader().load(key, false);
            if (dimension == null) {
                throw new IOException("Could not load " + key);
            }
            requireStackedDimensions(data, dimension);
            return dimension.getVersion();
        } finally {
            data.close();
        }
    }

    private static void requireStackedDimensions(IrisData data, IrisDimension main) throws IOException {
        Set<String> checked = new HashSet<>();
        Deque<IrisDimension> pending = new ArrayDeque<>(List.of(main));
        while (!pending.isEmpty()) {
            IrisDimensionStack stack = pending.remove().getDimensionStack();
            for (String key : stack == null ? List.<String>of() : stack.getDimensions()) {
                if (!checked.add(key)) {
                    continue;
                }
                IrisDimension stacked = data.getDimensionLoader().load(key, false);
                if (stacked == null) {
                    throw new IOException("Missing dimension " + key);
                }
                pending.add(stacked);
            }
        }
    }

    private void verifyPackage(String key) throws IOException {
        progress("Validating the compiled archive");
        Path folder = Files.createDirectories(root.resolve("verify").resolve(key));
        try (ZipFile zip = new ZipFile(output.toFile())) {
            for (ZipEntry member : zip.stream().toList()) {
                if (member.isDirectory()) {
                    continue;
                }
                Path file = folder.resolve(member.getName()).normalize();
                if (!file.startsWith(folder)) {
                    throw new IOException("Unexpected path in package");
                }
                Files.createDirectories(file.getParent());
                try (InputStream input = zip.getInputStream(member)) {
                    Files.copy(input, file);
                }
            }
            report.put("entries", zip.size());
        }
        if (!Files.exists(folder.resolve("dimensions/" + key + ".json")) || !Files.exists(folder.resolve("package.json"))) {
            throw new IOException("Incomplete Iris package");
        }
        PackValidationResult validation = PackValidator.validateForPackaging(folder.toFile());
        for (String message : validation.getBlockingErrors()) {
            errors.add("Compiled pack   •   " + message);
        }
        for (String message : validation.getWarnings()) {
            warnings.add("Compiled pack   •   " + message);
        }
    }

    private record Limit(ExportLimit id, ExportTopic topic, String text, List<Place> places) {
    }

    private record Place(String resource, String message) {
    }
}
