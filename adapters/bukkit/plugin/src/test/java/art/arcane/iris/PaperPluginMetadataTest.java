package art.arcane.iris;

import art.arcane.iris.studio.editor.IrisEditor;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginLoadOrder;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.junit.Test;

import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class PaperPluginMetadataTest {
    private static final List<String> JOINED_PLUGIN_IDS = List.of(
            "PlaceholderAPI",
            "CraftEngine",
            "Nexo",
            "Oraxen",
            "ItemsAdder",
            "SCore",
            "MMOItems",
            "eco",
            "MythicMobs",
            "MythicCrucible",
            "KGenerators",
            "WorldEdit"
    );

    @Test
    public void paperMetadataDeclaresBootstrapAndFoliaSupport() throws Exception {
        String metadata;
        try (InputStream stream = PaperPluginMetadataTest.class.getResourceAsStream("/paper-plugin.yml")) {
            assertNotNull(stream);
            metadata = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertTrue(metadata.contains("bootstrapper: " + IrisBootstrap.class.getName()));
        assertTrue(metadata.contains("loader: " + IrisPluginLoader.class.getName()));
        assertTrue(metadata.contains("folia-supported: true"));
        assertTrue(metadata.contains("load: STARTUP"));
        assertFalse(metadata.lines().anyMatch("commands:"::equals));
        assertTrue(metadata.contains("permissions:\n"));
        assertTrue(metadata.contains("  iris.debugdump:\n"
                + "    description: Allows creating and optionally uploading diagnostic reports.\n"
                + "    default: op"));
        assertTrue(metadata.contains("  iris.language.self:\n"
                + "    description: Allows choosing your own language for this plugin.\n"
                + "    default: true"));
        assertTrue(metadata.contains("  iris.all:\n"
                + "    description: Allows use of the full /iris command tree (worlds, studio, pregen, packs, developer tools).\n"
                + "    default: op\n"
                + "    children:\n"
                + "      iris.editor.pair: true\n"
                + "      iris.editor.notify: true\n"
                + "  iris.editor:\n"));
        assertTrue(metadata.contains("  iris.treefeller:\n"
                + "    description: Allows survival players to fell Iris-managed trees with an axe.\n"
                + "    default: op"));
        for (String pluginId : JOINED_PLUGIN_IDS) {
            assertTrue(metadata.contains(optionalDependencyBlock(pluginId, "OMIT", true)));
        }
        assertFalse(metadata.contains("    ExecutableItems:"));
        assertFalse(metadata.contains("    EcoItems:"));
        assertFalse(metadata.contains("    MythicLib:"));
        assertEquals(1, metadata.lines().filter(line -> line.equals("      load: AFTER")).count());
        assertEquals(0, metadata.lines().filter(line -> line.equals("      load: BEFORE")).count());
        assertTrue(metadata.contains(optionalDependencyBlock("Multiverse-Core", "AFTER", true)));
    }

    @Test
    public void bukkitMetadataRetainsStartupCommandAndAliases() throws Exception {
        PluginDescriptionFile metadata;
        try (InputStream stream = PaperPluginMetadataTest.class.getResourceAsStream("/plugin.yml")) {
            assertNotNull(stream);
            metadata = new PluginDescriptionFile(stream);
        }

        assertEquals(Iris.class.getName(), metadata.getMain());
        assertEquals(PluginLoadOrder.STARTUP, metadata.getLoad());
        Map<String, Map<String, Object>> commands = metadata.getCommands();
        assertTrue(commands.containsKey("iris"));
        assertEquals(List.of("ir", "irs"), commands.get("iris").get("aliases"));
        assertTrue(metadata.getSoftDepend().isEmpty());
        assertEquals(List.of("Multiverse-Core"), metadata.getLoadBeforePlugins());
        Permission all = metadata.getPermissions().stream()
                .filter(permission -> "iris.all".equals(permission.getName()))
                .findFirst()
                .orElse(null);
        assertNotNull(all);
        assertEquals(
                "Allows use of the full /iris command tree (worlds, studio, pregen, packs, developer tools).",
                all.getDescription());
        assertEquals(PermissionDefault.OP, all.getDefault());
        assertEquals("console commands stay a grant of their own",
                Map.of("iris.editor.pair", true, "iris.editor.notify", true), all.getChildren());
        Map<String, Permission> permissions = metadata.getPermissions().stream()
                .collect(Collectors.toMap(Permission::getName, permission -> permission));
        for (String node : List.of("iris.editor", IrisEditor.PAIR, IrisEditor.COMMANDS, IrisEditor.NOTIFY)) {
            assertEquals(node, PermissionDefault.OP, permissions.get(node).getDefault());
        }
        assertEquals(Set.of(IrisEditor.PAIR, IrisEditor.COMMANDS, IrisEditor.NOTIFY), permissions.get("iris.editor").getChildren().keySet());
        Permission treeFeller = metadata.getPermissions().stream()
                .filter(permission -> "iris.treefeller".equals(permission.getName()))
                .findFirst()
                .orElse(null);
        assertNotNull(treeFeller);
        assertEquals("Allows survival players to fell Iris-managed trees with an axe.", treeFeller.getDescription());
        assertEquals(PermissionDefault.OP, treeFeller.getDefault());
    }

    @Test
    public void processedResourcesContainBothMetadataFormats() throws Exception {
        URL paperMetadata = PaperPluginMetadataTest.class.getResource("/paper-plugin.yml");
        assertNotNull(paperMetadata);
        assertEquals("file", paperMetadata.getProtocol());
        Path bukkitMetadata = Path.of(paperMetadata.toURI()).resolveSibling("plugin.yml");
        assertTrue(Files.isRegularFile(bukkitMetadata));
        assertFalse(Files.readString(bukkitMetadata, StandardCharsets.UTF_8).contains("${"));
    }

    private static String optionalDependencyBlock(String pluginId, String loadOrder, boolean joinClasspath) {
        return "    " + pluginId + ":\n"
                + "      load: " + loadOrder + "\n"
                + "      required: false\n"
                + "      join-classpath: " + joinClasspath + "\n";
    }
}
