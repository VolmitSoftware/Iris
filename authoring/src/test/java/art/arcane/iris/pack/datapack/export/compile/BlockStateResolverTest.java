package art.arcane.iris.pack.datapack.export.compile;

import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.pack.datapack.export.ExportTestPacks;
import art.arcane.iris.pack.datapack.export.TargetBlocks;
import art.arcane.iris.pack.datapack.export.VanillaBlockState;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.testsupport.CompatTestPlatform;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.nativelib.terrain.NativeBlockProperty;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class BlockStateResolverTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Rule
    public ExportTestPacks.BoundPlatform platform = new ExportTestPacks.BoundPlatform();

    @Test
    public void invalidPropertyExportsDefaultStateWithDiagnostic() throws Exception {
        List<ExportDiagnostic> diagnostics = new ArrayList<>();
        IrisData data = IrisData.openRuntime(ExportTestPacks.basic(temporaryFolder.newFolder("pack")));
        try {
            BlockStateResolver resolver = new BlockStateResolver(data, target(Map.of()), registries(), diagnostics);

            Optional<VanillaBlockState> valid = resolver.resolve("oak_log[axis=x]", "biomes/a");
            Optional<VanillaBlockState> invalid = resolver.resolve("OAK_LOG[axis=q]", "biomes/a");

            assertEquals("minecraft:oak_log[axis=x]", valid.orElseThrow().canonical());
            assertEquals("minecraft:oak_log", invalid.orElseThrow().canonical());
            assertEquals(1, diagnostics.size());
            assertSame(ExportLimit.BLOCK_STATE, diagnostics.getFirst().limit());
            assertEquals("biomes/a", diagnostics.getFirst().resource());
            resolver.resolve("oak_log[axis=q]", "biomes/a");
            assertEquals(1, diagnostics.size());
        } finally {
            data.close();
        }
    }

    @Test
    public void foreignBlocksAreNotExported() throws Exception {
        List<ExportDiagnostic> diagnostics = new ArrayList<>();
        IrisData data = IrisData.openRuntime(ExportTestPacks.basic(temporaryFolder.newFolder("pack")));
        try {
            BlockStateResolver resolver = new BlockStateResolver(data, target(Map.of()), null, diagnostics);

            assertTrue(resolver.resolve("somemod:glowing_rock", "biomes/b").isEmpty());
            assertEquals(1, diagnostics.size());
            assertSame(ExportLimit.BLOCK_STATE, diagnostics.getFirst().limit());
        } finally {
            data.close();
        }
    }

    @Test
    public void legacyNamesFollowTheRenameTable() throws Exception {
        IrisData data = IrisData.openRuntime(ExportTestPacks.basic(temporaryFolder.newFolder("pack")));
        try {
            BlockStateResolver resolver = new BlockStateResolver(data, target(Map.of()), registries(), new ArrayList<>());

            assertEquals("minecraft:short_grass", resolver.resolve("grass", "biomes/c").orElseThrow().canonical());
        } finally {
            data.close();
        }
    }

    @Test
    public void aBlockTheVersionLacksIsReportedOncePerFile() throws Exception {
        List<ExportDiagnostic> diagnostics = new ArrayList<>();
        IrisData data = IrisData.openRuntime(ExportTestPacks.basic(temporaryFolder.newFolder("pack")));
        try {
            BlockStateResolver resolver = new BlockStateResolver(data, target(Map.of()), registries(), diagnostics);

            assertEquals(Optional.empty(), resolver.resolve("icicle[thickness=tip]", "biomes/a"));
            assertEquals(Optional.empty(), resolver.resolve("icicle[thickness=base]", "biomes/a"));
            assertEquals(Optional.empty(), resolver.resolve("icicle", "biomes/b"));
            assertEquals(Optional.empty(), resolver.resolveObject("icicle", "objects/a"));
            assertEquals(Optional.empty(), resolver.resolveObject("nexo:marble", "objects/a"));

            assertEquals(List.of(
                    lost(ExportLimit.BLOCK_STATE, "biomes/a", "minecraft:icicle"),
                    lost(ExportLimit.BLOCK_STATE, "biomes/b", "minecraft:icicle"),
                    lost(ExportLimit.BLOCK_STATE, "objects/a", "minecraft:icicle"),
                    lost(ExportLimit.CUSTOM_BLOCK, "objects/a", "nexo:marble")), diagnostics);
        } finally {
            data.close();
        }
    }

    @Test
    public void theFallbackOfThePackComesBeforeTheBackupOfAnEntry() throws Exception {
        List<ExportDiagnostic> diagnostics = new ArrayList<>();
        File pack = ExportTestPacks.basic(temporaryFolder.newFolder("pack"));
        CompatTestPlatform.write(pack, "blocks/pillar.json", "{\"block\":\"nexo:pillar\",\"backup\":{\"block\":\"oak_log\"}}");
        IrisData data = IrisData.openRuntime(pack);
        try {
            BlockStateResolver resolver = new BlockStateResolver(data, target(Map.of("nexo:marble", "stone")), registries(), diagnostics);
            IrisBlockData backup = new IrisBlockData("oak_log");

            assertEquals("minecraft:stone", resolver.resolve(new IrisBlockData("nexo:marble").setBackup(backup), "biomes/a").orElseThrow().name());
            assertEquals("minecraft:oak_log", resolver.resolve(new IrisBlockData("nexo:slate").setBackup(backup), "biomes/a").orElseThrow().name());
            assertEquals("minecraft:oak_log", resolver.resolve(new IrisBlockData("pillar"), "biomes/b").orElseThrow().name());

            assertEquals(List.of(
                    replaced("biomes/a", "nexo:marble", "minecraft:stone"),
                    replaced("biomes/a", "nexo:slate", "minecraft:oak_log"),
                    replaced("biomes/b", "nexo:pillar", "minecraft:oak_log")), diagnostics);
        } finally {
            data.close();
        }
    }

    private static ExportDiagnostic lost(ExportLimit limit, String resource, String block) {
        return new ExportDiagnostic(limit, resource,
                "Block '" + block + "' does not exist in Minecraft 26.3 and is not exported");
    }

    private static ExportDiagnostic replaced(String resource, String block, String replacement) {
        return new ExportDiagnostic(ExportLimit.BLOCK_STATE, resource,
                "Block '" + block + "' does not exist in Minecraft 26.3 and exports as '" + replacement + "'");
    }

    private static TargetBlocks target(Map<String, String> fallbacks) {
        return new TargetBlocks("26.3", Set.of("minecraft:oak_log", "minecraft:short_grass", "minecraft:stone"), fallbacks, Map.of());
    }

    private static PlatformRegistries registries() {
        PlatformRegistries registries = mock(PlatformRegistries.class);
        when(registries.blockStateProperties()).thenReturn(Map.of("minecraft:oak_log",
                List.of(new NativeBlockProperty("axis", "string", "y", List.of("x", "y", "z"), null))));
        return registries;
    }
}
