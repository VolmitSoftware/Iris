package art.arcane.iris.generation.datapack.pack;

import art.arcane.iris.pack.datapack.DataVersion;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Pattern;

/** The format of files that say it otherwise than in a {@code pack.mcmeta}, such as those of a mod. */
public final class PackVersions {
    private static final Pattern VERSION = Pattern.compile("\\d{1,4}(?:\\.\\d{1,4}){1,2}");
    private static final Pattern NEW_FOLDER = Pattern.compile(
            "data/[^/]+/worldgen/(?:feature|carver|block_state_provider|material_rule|material_condition)/.+");
    // Both ended with 26.4.
    private static final Pattern OLD_CONTENT = Pattern.compile("\"(?:minecraft:)?interpolated\"|\"default_block\"\\s*:");

    private PackVersions() {
    }

    /**
     * The format of files that are written for a version of Minecraft. Every version of a line such as 1.21 or 26.1 counts
     * as the one that is known of it.
     *
     * @param version such as {@code 26.4} or {@code 1.21.4}, or null when nobody knows it
     * @param files   the files by path, which decide when the version is not known
     */
    public static PackFormat format(String version, Map<String, byte[]> files) {
        return version == null || version.isBlank() ? byContent(files) : byVersion(version.strip());
    }

    private static PackFormat byVersion(String version) {
        if (!VERSION.matcher(version).matches()) {
            throw new DatapackException("\"" + version + "\" is no version of Minecraft");
        }
        for (DataVersion known : DataVersion.values()) {
            if (known == DataVersion.V1_20_1 && !version.equals("1.20") && !version.equals(known.getVersion())) {
                continue;
            }
            if (known != DataVersion.UNSUPPORTED && line(known.getVersion()).equals(line(version))) {
                return PackFormat.of(known.getPackFormat());
            }
        }
        throw new DatapackException("Files for Minecraft " + version + " cannot be read, only those from " + DataVersion.V1_20_1.getVersion()
                + " to " + DataVersion.getLatest().getVersion());
    }

    private static String line(String version) {
        int second = version.indexOf('.', version.indexOf('.') + 1);
        return second < 0 ? version : version.substring(0, second);
    }

    private static PackFormat byContent(Map<String, byte[]> files) {
        if (files.keySet().stream().noneMatch(path -> NEW_FOLDER.matcher(path).matches())) {
            throw new DatapackException("Nothing says which version of Minecraft these files are for. Give the version.");
        }
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            if (file.getKey().contains("/worldgen/") && OLD_CONTENT.matcher(new String(file.getValue(), StandardCharsets.UTF_8)).find()) {
                return PackFormat.of(DataVersion.V26_3.getPackFormat());
            }
        }
        return PackFormat.CURRENT;
    }
}
