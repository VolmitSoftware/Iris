package art.arcane.iris.structure;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.NativeAdapters;
import art.arcane.volmlib.nativelib.terrain.NativeStructureReader;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.structure.Palette;
import org.bukkit.structure.Structure;
import org.bukkit.structure.StructureManager;
import org.bukkit.util.BlockVector;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class VillageImporterImportTest {
    private static final NamespacedKey VILLAGE = new NamespacedKey("minecraft", "village/test");
    private static final String START_POOL = "minecraft:village/start";
    private static final String STREET_POOL = "minecraft:village/street";
    private static final String FALLBACK_POOL = "minecraft:village/fallback";

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final Map<String, NativeStructureReader.Pool> pools = new HashMap<>();
    private final Map<String, Structure> templates = new HashMap<>();
    private MockedStatic<NativeAdapters> adapters;
    private MockedStatic<Bukkit> bukkit;
    private MockedStatic<IrisLogging> logging;
    private NativeStructureReader.Structure structure;
    private IrisData data;

    @Before
    public void bindServer() throws Exception {
        NativeStructureReader reader = mock(NativeStructureReader.class);
        NativeStructureReader.Session session = mock(NativeStructureReader.Session.class);
        structure = mock(NativeStructureReader.Structure.class);
        when(reader.open()).thenReturn(session);
        when(session.structure(VILLAGE.toString())).thenAnswer(invocation -> structure);
        when(session.pool(any())).thenAnswer(invocation -> pools.get(invocation.<String>getArgument(0)));
        when(structure.jigsaw()).thenReturn(true);
        when(structure.typeName()).thenReturn("JigsawStructure");
        when(structure.startPoolKey()).thenReturn(START_POOL);
        when(structure.maxDepth()).thenReturn(6);
        when(structure.maxDistanceFromCenter()).thenReturn(80);
        StructureManager structures = mock(StructureManager.class);
        when(structures.loadStructure(any(NamespacedKey.class)))
                .thenAnswer(invocation -> templates.get(invocation.<NamespacedKey>getArgument(0).toString()));
        adapters = mockStatic(NativeAdapters.class);
        adapters.when(() -> NativeAdapters.require(NativeStructureReader.class)).thenReturn(reader);
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getStructureManager).thenReturn(structures);
        bukkit.when(Bukkit::getBukkitVersion).thenReturn("26.2-R0.1-SNAPSHOT");
        logging = mockStatic(IrisLogging.class);
        data = mock(IrisData.class);
        when(data.getDataFolder()).thenReturn(temporaryFolder.getRoot());
    }

    @After
    public void unbindServer() {
        logging.close();
        bukkit.close();
        adapters.close();
    }

    @Test
    public void importsTheWholeGraphWithItsLossesAndResources() throws Exception {
        buildVillage();

        VillageImporter.Result result = VillageImporter.importVillage(data, VILLAGE, "town", StructureImporter.Mode.ADD_ONLY);

        assertTrue(result.message(), result.success());
        assertEquals("Imported jigsaw structure minecraft:village/test as 'town': 2 pieces, 3 pools, 3 blocks"
                + " (11 fidelity warning(s) recorded)", result.message());
        assertEquals(3, result.pools());
        assertEquals(2, result.pieces());
        assertFalse(result.retryableFailure());
        assertEquals(List.of(
                "native_placement_settings_not_imported",
                "palette_variants_not_imported",
                "connector_not_imported",
                "list_pool_overlays_not_imported",
                "connector_extraction_returned_null",
                "unsupported_pool_element",
                "pool_entry_not_imported",
                "fallback_pool_not_imported",
                "connector_extraction_unavailable",
                "connectorless_non_air_member_omitted",
                "connectorless_all_air_mixed_member_omitted"), lossCodes(result));
        assertEquals("0f57e2641cdde93a", treeDigest(temporaryFolder.getRoot().toPath()));
    }

    @Test
    public void rejectsTheGraphWhenAPoolIsNotRegistered() throws Exception {
        buildVillage();
        pools.remove(STREET_POOL);

        VillageImporter.Result result = VillageImporter.importVillage(data, VILLAGE, "town", StructureImporter.Mode.ADD_ONLY);

        assertFalse(result.success());
        assertEquals("Failed to capture the complete graph for minecraft:village/test: pool minecraft:village/street"
                + " is not registered", result.message());
        assertTrue(result.retryableFailure());
    }

    @Test
    public void rejectsAGraphWithoutAttachableMembers() throws Exception {
        pools.put(START_POOL, pool(null, entry(feature(), 1)));

        VillageImporter.Result result = VillageImporter.importVillage(data, VILLAGE, "town", StructureImporter.Mode.ADD_ONLY);

        assertFalse(result.success());
        assertEquals("Imported 0 attachable or empty pool members for minecraft:village/test", result.message());
    }

    @Test
    public void reportsARetryableFailureWhenTheStartPoolCannotBeRead() throws Exception {
        when(structure.startPoolKey()).thenThrow(new IllegalStateException("registry frozen"));

        VillageImporter.Result result = VillageImporter.importVillage(data, VILLAGE, "town", StructureImporter.Mode.ADD_ONLY);

        assertFalse(result.success());
        assertEquals("Could not resolve the start pool key for minecraft:village/test:"
                + " java.lang.IllegalStateException: registry frozen", result.message());
        assertTrue(result.retryableFailure());
    }

    @Test
    public void rejectsAStructureThatIsNotAJigsaw() {
        when(structure.jigsaw()).thenReturn(false);

        VillageImporter.Result result = VillageImporter.importVillage(data, VILLAGE, "town", StructureImporter.Mode.ADD_ONLY);

        assertFalse(result.success());
        assertEquals("Structure minecraft:village/test is not a jigsaw structure (JigsawStructure);"
                + " use 'import' for single-template structures", result.message());
    }

    @Test
    public void skipsAnExistingImportInAddOnlyMode() throws Exception {
        buildVillage();
        assertTrue(VillageImporter.importVillage(data, VILLAGE, "town", StructureImporter.Mode.ADD_ONLY).success());

        VillageImporter.Result again = VillageImporter.importVillage(data, VILLAGE, "town", StructureImporter.Mode.ADD_ONLY);

        assertFalse(again.success());
        assertEquals("Skipped (add-only): 'town' already exists", again.message());
        assertEquals(3, again.pools());
        assertEquals(2, again.pieces());
    }

    private void buildVillage() throws Exception {
        templates.put("minecraft:village/house", template(1, 2, Material.STONE, Material.OAK_PLANKS));
        templates.put("minecraft:village/tower", template(1, 1, Material.COBBLESTONE));
        templates.put("minecraft:village/road", template(2, 1, Material.DIRT_PATH));
        templates.put("minecraft:village/air", template(1, 1, Material.AIR));
        NativeStructureReader.Entry broken = mock(NativeStructureReader.Entry.class);
        when(broken.element()).thenThrow(new IllegalStateException("entry codec"));
        pools.put(START_POOL, pool(FALLBACK_POOL,
                entry(single("minecraft:village/house", connected(connector(STREET_POOL), failingConnector())), 3),
                entry(list(single("minecraft:village/tower", missingConnectors()), single("minecraft:village/overlay", missingConnectors())), 0),
                entry(empty(), 2),
                entry(feature(), 1),
                broken));
        pools.put(STREET_POOL, pool(null,
                entry(single("minecraft:village/road", unsupportedConnectors()), 1),
                entry(single("minecraft:village/air", connected()), 1)));
        NativeStructureReader.Pool fallback = pool(null, entry(empty(), 1));
        when(fallback.fallbackKey()).thenThrow(new IllegalStateException("fallback codec"));
        pools.put(FALLBACK_POOL, fallback);
    }

    private static NativeStructureReader.Pool pool(String fallbackKey, NativeStructureReader.Entry... entries) throws Exception {
        NativeStructureReader.Pool pool = mock(NativeStructureReader.Pool.class);
        when(pool.fallbackKey()).thenReturn(fallbackKey);
        when(pool.entries()).thenReturn(List.of(entries));
        return pool;
    }

    private static NativeStructureReader.Entry entry(NativeStructureReader.Element element, int weight) throws Exception {
        NativeStructureReader.Entry entry = mock(NativeStructureReader.Entry.class);
        when(entry.element()).thenReturn(element);
        when(entry.weight()).thenReturn(weight);
        return entry;
    }

    private static NativeStructureReader.Element single(String templateLocation, ConnectorSource connectors) throws Exception {
        NativeStructureReader.Element element = mock(NativeStructureReader.Element.class);
        when(element.typeName()).thenReturn("SinglePoolElement");
        when(element.children()).thenReturn(null);
        when(element.templateLocation()).thenReturn(templateLocation);
        when(element.connectors(any())).thenAnswer(invocation -> connectors.read(invocation.getArgument(0)));
        return element;
    }

    private static NativeStructureReader.Element list(NativeStructureReader.Element... children) throws Exception {
        NativeStructureReader.Element element = mock(NativeStructureReader.Element.class);
        when(element.typeName()).thenReturn("ListPoolElement");
        when(element.children()).thenReturn(List.of(children));
        ConnectorSource connectors = missingConnectors();
        when(element.connectors(any())).thenAnswer(invocation -> connectors.read(invocation.getArgument(0)));
        return element;
    }

    private static NativeStructureReader.Element empty() throws Exception {
        return templateless("EmptyPoolElement");
    }

    private static NativeStructureReader.Element feature() throws Exception {
        return templateless("FeaturePoolElement");
    }

    private static NativeStructureReader.Element templateless(String typeName) throws Exception {
        NativeStructureReader.Element element = mock(NativeStructureReader.Element.class);
        when(element.typeName()).thenReturn(typeName);
        when(element.children()).thenReturn(null);
        return element;
    }

    private interface ConnectorSource {
        NativeStructureReader.ConnectorSet read(LongSupplier seed) throws Exception;
    }

    private interface ConnectorFactory {
        NativeStructureReader.Connector create(long seed) throws Exception;
    }

    private static ConnectorSource connected(ConnectorFactory... factories) {
        return seed -> {
            List<NativeStructureReader.Connector> connectors = new ArrayList<>();
            for (ConnectorFactory factory : factories) {
                connectors.add(factory.create(seed.getAsLong()));
            }
            return new NativeStructureReader.ConnectorSet(NativeStructureReader.ConnectorStatus.AVAILABLE, connectors);
        };
    }

    private static ConnectorSource missingConnectors() {
        return seed -> new NativeStructureReader.ConnectorSet(NativeStructureReader.ConnectorStatus.MISSING, List.of());
    }

    private static ConnectorSource unsupportedConnectors() {
        return seed -> new NativeStructureReader.ConnectorSet(NativeStructureReader.ConnectorStatus.UNSUPPORTED, List.of());
    }

    private static ConnectorFactory connector(String targetPool) {
        return seed -> {
            NativeStructureReader.Connector connector = mock(NativeStructureReader.Connector.class);
            when(connector.read()).thenReturn(new NativeStructureReader.ConnectorData(0, 1, 0, "north", "up", targetPool,
                    "minecraft:seed_" + seed, "minecraft:street", "ALIGNED",
                    new NativeStructureReader.ConnectorMetadata("", 0, 0)));
            return connector;
        };
    }

    private static ConnectorFactory failingConnector() {
        return seed -> {
            NativeStructureReader.Connector connector = mock(NativeStructureReader.Connector.class);
            when(connector.read()).thenThrow(new IllegalStateException("connector codec"));
            return connector;
        };
    }

    private static Structure template(int width, int paletteCount, Material... materials) {
        Structure template = mock(Structure.class);
        Palette palette = mock(Palette.class);
        List<BlockState> blocks = new ArrayList<>();
        for (int index = 0; index < materials.length; index++) {
            blocks.add(block(materials[index], index % width, index / width));
        }
        when(template.getSize()).thenReturn(new BlockVector(width, Math.max(1, (materials.length + width - 1) / width), 1));
        when(template.getPalettes()).thenReturn(List.of(palette));
        when(template.getPaletteCount()).thenReturn(paletteCount);
        when(palette.getBlocks()).thenReturn(blocks);
        return template;
    }

    private static BlockState block(Material material, int x, int y) {
        BlockState block = mock(BlockState.class);
        BlockData data = mock(BlockData.class);
        Location location = mock(Location.class);
        when(block.getLocation()).thenReturn(location);
        when(block.getBlockData()).thenReturn(data);
        when(location.getBlockX()).thenReturn(x);
        when(location.getBlockY()).thenReturn(y);
        when(data.getMaterial()).thenReturn(material);
        when(data.getAsString()).thenReturn(material.getKey().toString());
        return block;
    }

    private static List<String> lossCodes(VillageImporter.Result result) {
        return result.losses().stream().map(loss -> loss.code()).toList();
    }

    private static String treeDigest(Path root) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        List<Path> files;
        try (Stream<Path> walk = Files.walk(root)) {
            files = walk.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
        }
        for (Path file : files) {
            String relative = root.relativize(file).toString().replace(File.separatorChar, '/');
            digest.update(relative.getBytes(StandardCharsets.UTF_8));
            digest.update(Files.readAllBytes(file));
        }
        return HexFormat.of().formatHex(digest.digest()).substring(0, 16);
    }
}
