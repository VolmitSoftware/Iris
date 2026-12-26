package art.arcane.iris.platform.land;

import art.arcane.iris.generation.datapack.pack.PackFiles;
import art.arcane.iris.generation.datapack.pack.PackReader;
import art.arcane.iris.pack.AtomicDirectoryPublisher;
import art.arcane.iris.world.storage.Durability;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** The land that a world was made with: a datapack with a note that names the pack behind each biome. */
record LandCopy(Path file) {
    private static final String NOTE = "iris.json";
    private static final String BIOMES = "biomes";
    private static final LocalDateTime TIME = LocalDateTime.of(1980, 1, 1, 0, 0);

    boolean exists() {
        return Files.exists(file);
    }

    PackFiles read() throws IOException {
        return PackReader.read(file);
    }

    /** Each biome of the land with the datapack or mod that it came from. */
    SortedMap<String, String> biomes() throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry entry = zip.getEntry(NOTE);
            if (entry == null) {
                throw new IOException("it has no " + NOTE);
            }
            JsonObject note = JsonParser.parseString(new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            SortedMap<String, String> biomes = new TreeMap<>();
            note.getAsJsonObject(BIOMES).entrySet().forEach(biome -> biomes.put(biome.getKey(), biome.getValue().getAsString()));
            return biomes;
        }
    }

    /** Keeps the files if {@code check} can use what is read back. */
    PackFiles write(SortedMap<String, JsonElement> files, SortedMap<String, String> biomes, Consumer<PackFiles> check) throws IOException {
        return keep(made -> pack(made, files, biomes), check);
    }

    PackFiles take(Path other) throws IOException {
        return keep(made -> Files.copy(other, made), files -> {
        });
    }

    private PackFiles keep(Maker maker, Consumer<PackFiles> check) throws IOException {
        Files.createDirectories(file.getParent());
        Path folder = Files.createTempDirectory(file.getParent(), ".new-");
        try {
            Path made = folder.resolve(file.getFileName());
            maker.make(made);
            try (FileChannel written = FileChannel.open(made, StandardOpenOption.WRITE)) {
                Durability.force(written);
            }
            PackFiles read = PackReader.read(made);
            check.accept(read);
            Files.move(made, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return read;
        } finally {
            AtomicDirectoryPublisher.deleteTree(folder);
        }
    }

    private static void pack(Path target, SortedMap<String, JsonElement> files, SortedMap<String, String> biomes) throws IOException {
        JsonObject packs = new JsonObject();
        biomes.forEach(packs::addProperty);
        JsonObject note = new JsonObject();
        note.add(BIOMES, packs);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(target))) {
            put(zip, NOTE, note);
            for (Map.Entry<String, JsonElement> entry : files.entrySet()) {
                put(zip, entry.getKey(), entry.getValue());
            }
        }
    }

    private static void put(ZipOutputStream zip, String path, JsonElement json) throws IOException {
        ZipEntry entry = new ZipEntry(path);
        entry.setTimeLocal(TIME);
        zip.putNextEntry(entry);
        zip.write(json.toString().getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    @FunctionalInterface
    private interface Maker {
        void make(Path target) throws IOException;
    }
}
