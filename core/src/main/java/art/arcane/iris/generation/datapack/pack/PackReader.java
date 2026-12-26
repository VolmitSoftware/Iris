package art.arcane.iris.generation.datapack.pack;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Reads a datapack from a ZIP file or a folder. Nothing but the JSON files that describe land is opened. */
public final class PackReader {
    private static final String META = "pack.mcmeta";
    private static final int MAX_FILE = 32 << 20;
    private static final long MAX_TOTAL = 256L << 20;
    private static final Pattern LAND = Pattern.compile(
            "data/[^/]+/(?:worldgen|tags|dimension|dimension_type|context_(?:int|float)_provider|iris/biome_placement)/.+\\.json");

    private PackReader() {
    }

    public static PackFiles read(Path pack) throws IOException {
        String name = pack.getFileName().toString();
        return Files.isDirectory(pack) ? readFolder(name, pack) : readArchive(name, pack);
    }

    /** Reads files of a known format that have no {@code pack.mcmeta}, such as the ones of Minecraft itself. */
    public static PackFiles read(Path folder, PackFormat format) throws IOException {
        Map<String, Source> sources = folderSources(folder);
        return PackFiles.of(folder.getFileName().toString(), format, load(sources, List.of()));
    }

    private static PackFiles readFolder(String name, Path folder) throws IOException {
        return assemble(name, folderSources(folder));
    }

    private static Map<String, Source> folderSources(Path folder) throws IOException {
        Map<String, Source> sources = new HashMap<>();
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    String path = folder.relativize(file).toString().replace('\\', '/');
                    sources.put(path, () -> Files.newInputStream(file));
                }
            }
        }
        return sources;
    }

    private static PackFiles readArchive(String name, Path archive) throws IOException {
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            Map<String, Source> sources = new HashMap<>();
            for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                ZipEntry entry = entries.nextElement();
                if (!entry.isDirectory()) {
                    sources.putIfAbsent(entry.getName(), () -> zip.getInputStream(entry));
                }
            }
            return assemble(name, unwrap(sources));
        }
    }

    // A datapack from a download page often lies in a folder of its own.
    private static Map<String, Source> unwrap(Map<String, Source> sources) {
        if (sources.containsKey(META)) {
            return sources;
        }
        String top = null;
        for (String path : sources.keySet()) {
            if (path.endsWith('/' + META) && (top == null || path.length() < top.length())) {
                top = path;
            }
        }
        if (top == null) {
            return sources;
        }
        String folder = top.substring(0, top.length() - META.length());
        Map<String, Source> inner = new HashMap<>();
        for (Map.Entry<String, Source> source : sources.entrySet()) {
            if (source.getKey().startsWith(folder)) {
                inner.put(source.getKey().substring(folder.length()), source.getValue());
            }
        }
        return inner;
    }

    private static PackFiles assemble(String name, Map<String, Source> sources) throws IOException {
        Source metaFile = sources.get(META);
        if (metaFile == null) {
            throw new DatapackException(name + " has no " + META);
        }
        PackMeta meta = PackMeta.read(name, new String(bytes(META, metaFile), StandardCharsets.UTF_8));
        return new PackFiles(name, meta.format(), meta.filter(), load(sources, meta.overlays()));
    }

    private static Map<String, byte[]> load(Map<String, Source> sources, List<String> overlays) throws IOException {
        List<String> tops = new ArrayList<>();
        tops.add("");
        for (String overlay : overlays) {
            tops.add(overlay + '/');
        }
        Map<String, Source> chosen = new LinkedHashMap<>();
        for (String top : tops) {
            for (Map.Entry<String, Source> source : sources.entrySet()) {
                if (source.getKey().startsWith(top)) {
                    String local = source.getKey().substring(top.length());
                    if (LAND.matcher(local).matches()) {
                        chosen.put(local, source.getValue());
                    }
                }
            }
        }
        Map<String, byte[]> files = new HashMap<>();
        long total = 0L;
        for (Map.Entry<String, Source> file : chosen.entrySet()) {
            byte[] bytes = bytes(file.getKey(), file.getValue());
            total += bytes.length;
            if (total > MAX_TOTAL) {
                throw new DatapackException("The files of the pack are larger than " + (MAX_TOTAL >> 20) + " MB");
            }
            files.put(file.getKey(), bytes);
        }
        return files;
    }

    private static byte[] bytes(String path, Source source) throws IOException {
        try (InputStream stream = source.open()) {
            byte[] bytes = stream.readNBytes(MAX_FILE + 1);
            if (bytes.length > MAX_FILE) {
                throw new DatapackException(path + " is larger than " + (MAX_FILE >> 20) + " MB");
            }
            return bytes;
        }
    }

    @FunctionalInterface
    private interface Source {
        InputStream open() throws IOException;
    }
}
