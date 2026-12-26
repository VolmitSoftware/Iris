package art.arcane.iris.generation.datapack.pack;

import java.util.Map;

/**
 * One pack: its files by path ({@code data/minecraft/worldgen/noise/ridge.json}) with the overlays already applied,
 * the format they are written in, and the files of lower packs that it hides.
 */
public record PackFiles(String name, PackFormat format, PackFilter filter, Map<String, byte[]> files) {
    public static PackFiles of(String name, PackFormat format, Map<String, byte[]> files) {
        return new PackFiles(name, format, PackFilter.NONE, files);
    }
}
