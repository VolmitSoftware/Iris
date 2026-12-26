package art.arcane.iris.generation.datapack.pack;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** What {@code pack.mcmeta} says: the format to read the pack in, the overlays of that format, and the filter. */
public record PackMeta(PackFormat format, PackFilter filter, List<String> overlays) {
    private static final Pattern DIRECTORY = Pattern.compile("[-_a-zA-Z0-9.]+");

    public static PackMeta read(String packName, String text) {
        try {
            return read(Json.parse(text));
        } catch (RuntimeException error) {
            throw new DatapackException(packName + ": pack.mcmeta cannot be read: " + error.getMessage(), error);
        }
    }

    private static PackMeta read(Json meta) {
        Json pack = meta.get("pack");
        if (pack == null) {
            throw new IllegalArgumentException("the section pack is missing");
        }
        Range supported = range(pack, "supported_formats");
        if (PackFormat.CURRENT.before(supported.min)) {
            throw new IllegalArgumentException("the pack needs format " + supported.min + ", newer than " + PackFormat.CURRENT);
        }
        PackFormat format = PackFormat.CURRENT.before(supported.max) ? PackFormat.CURRENT : supported.max;
        List<String> overlays = new ArrayList<>();
        Json section = meta.get("overlays");
        if (section != null) {
            for (Json entry : section.get("entries").elements()) {
                String directory = entry.get("directory").asString();
                if (!DIRECTORY.matcher(directory).matches()) {
                    throw new IllegalArgumentException(directory + " is no name for an overlay");
                }
                if (entry.has("min_format") || entry.has("formats")) {
                    Range range = range(entry, "formats");
                    if (!format.before(range.min) && !range.max.before(format)) {
                        overlays.add(directory);
                    }
                }
            }
        }
        return new PackMeta(format, PackFilter.read(meta.get("filter")), overlays);
    }

    private static Range range(Json from, String oldName) {
        if (from.has("min_format") || from.has("max_format")) {
            if (!from.has("min_format") || !from.has("max_format")) {
                throw new IllegalArgumentException("min_format and max_format belong together");
            }
            return new Range(format(from.get("min_format"), 0), format(from.get("max_format"), Integer.MAX_VALUE));
        }
        Json old = from.has(oldName) ? from.get(oldName) : from.get("pack_format");
        if (old == null) {
            throw new IllegalArgumentException("no format is given");
        }
        if (old.isObject()) {
            return new Range(PackFormat.of(old.get("min_inclusive").asInt()), PackFormat.of(old.get("max_inclusive").asInt()));
        }
        if (old.isArray()) {
            return new Range(PackFormat.of(old.elements().get(0).asInt()), PackFormat.of(old.elements().get(1).asInt()));
        }
        return new Range(PackFormat.of(old.asInt()), PackFormat.of(old.asInt()));
    }

    private static PackFormat format(Json value, int missingMinor) {
        if (value.isArray()) {
            List<Json> parts = value.elements();
            return new PackFormat(parts.get(0).asInt(), parts.size() > 1 ? parts.get(1).asInt() : missingMinor);
        }
        return new PackFormat(value.asInt(), missingMinor);
    }

    private record Range(PackFormat min, PackFormat max) {
    }
}
