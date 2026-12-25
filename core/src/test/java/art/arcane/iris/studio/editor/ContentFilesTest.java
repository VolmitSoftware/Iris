package art.arcane.iris.studio.editor;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ContentFilesTest {
    private static final int FORMAT = 100;
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void onlyWhatStudioReadsLeavesTheJar() throws IOException {
        Map<String, Object> files = new TreeMap<>();
        List<String> kept = List.of("fabric.mod.json", "META-INF/neoforge.mods.toml", "META-INF/mods.toml",
                "data/craft/worldgen/biome/marsh.json", "data/craft/worldgen/feature/ore.json", "data/craft/tags/block/stone.json",
                "data/craft/forge/biome_modifier/ore.json", "data/craft/neoforge/biome_modifier/ore.json", "data/craft/lithostitched/worldgen_modifier/a.json",
                "data/craft/structure/hut.nbt", "data/craft/structures/old.nbt", "data/craft/dimension/sky.json", "data/craft/dimension_type/sky.json",
                "data/craft/context_int_provider/a.json", "data/craft/context_float_provider/a.json", "data/minecraft/tags/block/logs.json",
                "assets/craft/blockstates/ruby.json", "assets/craft/models/block/ruby.json", "assets/craft/items/ruby.json",
                "assets/craft/textures/block/ruby.png", "assets/craft/textures/block/ruby.png.mcmeta", "assets/craft/textures/item/ruby.png",
                "assets/craft/lang/en_us.json");
        for (String path : kept) files.put(path, "{}");
        for (String path : List.of("Main.class", "craft.mixins.json", "META-INF/MANIFEST.MF", "META-INF/CRAFT.RSA", "data/craft/recipe/ruby.json",
                "data/craft/loot_table/blocks/ruby.json", "data/craft/worldgen/notes.txt", "data/Upper/worldgen/biome/a.json",
                "assets/craft/lang/de_de.json", "assets/craft/textures/gui/a.png", "assets/craft/sounds/a.ogg", "assets/minecraft/models/block/stone.json")) {
            files.put(path, "{}");
        }

        assertEquals(new java.util.TreeSet<>(kept), archive(jar("craft.jar", files)).keySet());
        assertEquals(Set.of("craft"), namespaces(jar("craft.jar", files)));
    }

    @Test public void aTextureThatAModelNamesComesAlong() throws IOException {
        Map<String, byte[]> archive = archive(jar("craft.jar", Map.of(
                "assets/craft/models/block/lamp.json", "{\"textures\":{\"all\":\"craft:entity/lamp\",\"top\":{\"sprite\":\"craft:lamps/top\"},"
                        + "\"side\":\"#all\",\"end\":\"minecraft:block/stone\",\"out\":\"craft:../../../secret\"}}",
                "assets/craft/textures/entity/lamp.png", "a", "assets/craft/textures/entity/lamp.png.mcmeta", "b",
                "assets/craft/textures/lamps/top.png", "c", "assets/craft/textures/entity/other.png", "d", "secret.png", "e")));

        assertEquals(Set.of("assets/craft/models/block/lamp.json", "assets/craft/textures/entity/lamp.png",
                "assets/craft/textures/entity/lamp.png.mcmeta", "assets/craft/textures/lamps/top.png"), archive.keySet());
    }

    @Test public void jarsInsideAJarAreCutTheSameWayAndLibrariesStayBehind() throws IOException {
        byte[] deepest = ZipFiles.zip(Map.of("data/deep/worldgen/biome/a.json", "{}", "Deep.class", "x"));
        byte[] land = ZipFiles.zip(Map.of("data/land/worldgen/biome/a.json", "{}", "META-INF/jars/deep.jar", deepest));
        byte[] library = ZipFiles.zip(Map.of("Library.class", "x"));
        Map<String, byte[]> archive = archive(jar("craft.jar", Map.of("fabric.mod.json", "{\"jars\":[{\"file\":\"inner/land.jar\"},{\"file\":\"../out.jar\"}]}",
                "inner/land.jar", land, "META-INF/jarjar/library.jar", library, "META-INF/jarjar/broken.jar", "no archive")));

        assertEquals(Set.of("fabric.mod.json", "inner/land.jar"), archive.keySet());
        Map<String, byte[]> inner = ZipFiles.read(archive.get("inner/land.jar"));
        assertEquals(Set.of("data/land/worldgen/biome/a.json", "META-INF/jars/deep.jar"), inner.keySet());
        assertEquals(Set.of("data/deep/worldgen/biome/a.json"), ZipFiles.read(inner.get("META-INF/jars/deep.jar")).keySet());
        assertEquals(Set.of("deep", "land"), namespaces(temporary.getRoot().toPath().resolve("craft.jar")));
    }

    @Test public void theManifestComesOnlyForAVersionThatStandsInIt() throws IOException {
        String manifest = "Manifest-Version: 1.0\r\nImplementation-Version: 4.2\r\n\r\nName: a.class\r\nSHA-256-Digest: x\r\n";
        Map<String, byte[]> archive = archive(jar("craft.jar", Map.of("META-INF/mods.toml", "version=\"${file.jarVersion}\"",
                "META-INF/MANIFEST.MF", manifest)));

        assertEquals("Manifest-Version: 1.0\r\nImplementation-Version: 4.2\n", ZipFiles.text(archive, "META-INF/MANIFEST.MF"));
        assertFalse(archive(jar("plain.jar", Map.of("META-INF/mods.toml", "version=\"4.2\"", "META-INF/MANIFEST.MF", manifest)))
                .containsKey("META-INF/MANIFEST.MF"));
    }

    @Test public void overlaysAreAppliedForTheRunningGame() throws IOException {
        String meta = "{\"pack\":{\"description\":\"Highlands\",\"pack_format\":90},\"filter\":{\"block\":[{\"namespace\":\"minecraft\",\"path\":\"worldgen/.*\"}]},"
                + "\"features\":{\"enabled\":[]},\"overlays\":{\"entries\":["
                + "{\"directory\":\"number\",\"formats\":100},{\"directory\":\"range\",\"formats\":[99,101]},"
                + "{\"directory\":\"object\",\"formats\":{\"min_inclusive\":100,\"max_inclusive\":200}},"
                + "{\"directory\":\"minor\",\"min_format\":[100,1],\"max_format\":[100,9]},"
                + "{\"directory\":\"old\",\"formats\":[1,99]},{\"directory\":\"new\",\"min_format\":101,\"max_format\":200},"
                + "{\"directory\":\"..\",\"formats\":100}]}}";
        Map<String, Object> files = new TreeMap<>(Map.of("pack.mcmeta", meta, "data/high/worldgen/biome/a.json", "base", "data/high/worldgen/biome/b.json", "base"));
        for (String overlay : List.of("number", "range", "object", "minor", "old", "new")) {
            files.put(overlay + "/data/high/worldgen/biome/a.json", overlay);
            files.put(overlay + "/data/high/worldgen/biome/" + overlay + ".json", overlay);
        }
        Path pack = jar("highlands.zip", files);
        Map<String, byte[]> archive = archive(pack);

        assertEquals(Set.of("pack.mcmeta", "data/high/worldgen/biome/a.json", "data/high/worldgen/biome/b.json", "data/high/worldgen/biome/number.json",
                "data/high/worldgen/biome/range.json", "data/high/worldgen/biome/object.json", "data/high/worldgen/biome/minor.json"), archive.keySet());
        assertEquals("minor", ZipFiles.text(archive, "data/high/worldgen/biome/a.json"));
        assertEquals("{\"pack\":{\"description\":\"Highlands\",\"pack_format\":90},\"filter\":{\"block\":[{\"namespace\":\"minecraft\",\"path\":\"worldgen/.*\"}]}}",
                ZipFiles.text(archive, "pack.mcmeta"));
    }

    @Test public void foldersOfADevelopmentSetupAreReadAsOne() throws IOException {
        Path classes = temporary.newFolder("classes").toPath();
        Path resources = temporary.newFolder("resources").toPath();
        write(classes.resolve("Main.class"), "x");
        write(resources.resolve("fabric.mod.json"), "{}");
        write(resources.resolve("data/craft/worldgen/biome/marsh.json"), "{}");

        try (ContentFiles files = ContentFiles.open(List.of(classes, resources), FORMAT)) {
            assertEquals(Set.of("fabric.mod.json", "data/craft/worldgen/biome/marsh.json"), ZipFiles.read(files.archive()).keySet());
        }
    }

    @Test public void aLinkOutOfAFolderIsNotFollowed() throws IOException {
        Path outside = temporary.newFolder("outside").toPath();
        write(outside.resolve("biome/secret.json"), "secret");
        Path pack = temporary.newFolder("pack").toPath();
        write(pack.resolve("data/high/tags/block/a.json"), "{}");
        Files.createSymbolicLink(pack.resolve("data/high/worldgen"), outside);
        Files.createSymbolicLink(pack.resolve("data/other"), outside);
        Files.createSymbolicLink(pack.resolve("data/high/tags/block/b.json"), outside.resolve("biome/secret.json"));

        assertEquals(Set.of("data/high/tags/block/a.json"), archive(pack).keySet());
        assertTrue(namespaces(pack).isEmpty());
    }

    @Test public void minecraftIsNamedOnlyWhenAPackHasNothingElse() throws IOException {
        assertEquals(Set.of("minecraft"), namespaces(jar("a.zip", Map.of("data/minecraft/worldgen/biome/plains.json", "{}"))));
        assertEquals(Set.of("high"), namespaces(jar("b.zip", Map.of("data/minecraft/worldgen/biome/plains.json", "{}", "data/high/worldgen/biome/a.json", "{}"))));
        assertEquals(Set.of(), namespaces(jar("c.zip", Map.of("data/high/tags/block/a.json", "{}", "assets/high/textures/block/a.png", "x"))));
    }

    private Path jar(String name, Map<String, ?> files) throws IOException {
        return Files.write(temporary.getRoot().toPath().resolve(name), ZipFiles.zip(files));
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private static Map<String, byte[]> archive(Path root) throws IOException {
        try (ContentFiles files = ContentFiles.open(List.of(root), FORMAT)) {
            return ZipFiles.read(files.archive());
        }
    }

    private static Set<String> namespaces(Path root) throws IOException {
        try (ContentFiles files = ContentFiles.open(List.of(root), FORMAT)) {
            return files.namespaces();
        }
    }
}
