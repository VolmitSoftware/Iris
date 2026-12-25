package art.arcane.iris.pack.datapack.export;

import art.arcane.iris.pack.datapack.DataVersion;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Mojang's biomes, structures and biome tags of one Minecraft version, by their path in a datapack, and the names of its blocks. */
public final class VanillaData {
    public static final String BLOCKS = "blocks.txt";
    private static final Map<DataVersion, VanillaData> BUNDLED = new ConcurrentHashMap<>();

    private final NavigableMap<String, String> files;

    public VanillaData(Map<String, String> files) {
        this.files = new TreeMap<>(files);
    }

    /** The files the build fetched from Mojang for {@code version}. */
    public static VanillaData bundled(DataVersion version) {
        return BUNDLED.computeIfAbsent(version, VanillaData::load);
    }

    public Optional<JsonObject> read(String path) {
        return Optional.ofNullable(files.get(path)).map((String json) -> JsonParser.parseString(json).getAsJsonObject());
    }

    /** Every path below {@code folder}, which ends with a slash. */
    public List<String> list(String folder) {
        return List.copyOf(files.subMap(folder, true, folder + Character.MAX_VALUE, false).keySet());
    }

    /** Every block of the version; empty when the files do not list them. */
    public Set<String> blocks() {
        return files.getOrDefault(BLOCKS, "").lines().map((String name) -> "minecraft:" + name).collect(Collectors.toUnmodifiableSet());
    }

    private static VanillaData load(DataVersion version) {
        String resource = "/iris/vanilla/" + version.getVersion() + ".zip";
        try (InputStream archive = VanillaData.class.getResourceAsStream(resource)) {
            if (archive == null) {
                throw new IllegalStateException("The vanilla data of Minecraft " + version.getVersion() + " is not bundled");
            }
            Map<String, String> files = new HashMap<>();
            ZipInputStream zip = new ZipInputStream(archive);
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (!entry.isDirectory()) {
                    files.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
            return new VanillaData(files);
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not read " + resource, failure);
        }
    }
}
