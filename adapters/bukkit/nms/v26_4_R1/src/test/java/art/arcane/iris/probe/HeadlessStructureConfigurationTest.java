package art.arcane.iris.probe;

import io.papermc.paper.configuration.WorldConfiguration;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalLong;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;

public class HeadlessStructureConfigurationTest {
    private static final List<LegacySeed> LEGACY_SEEDS = List.of(
            new LegacySeed("village", "villages"), new LegacySeed("desert", "desert_pyramids"),
            new LegacySeed("igloo", "igloos"), new LegacySeed("jungle", "jungle_temples"),
            new LegacySeed("swamp", "swamp_huts"), new LegacySeed("monument", "ocean_monuments"),
            new LegacySeed("shipwreck", "shipwrecks"), new LegacySeed("ocean", "ocean_ruins"),
            new LegacySeed("outpost", "pillager_outposts"), new LegacySeed("endcity", "end_cities"),
            new LegacySeed("nether", "nether_complexes"), new LegacySeed("mansion", "woodland_mansions"),
            new LegacySeed("fossil", "nether_fossils"), new LegacySeed("portal", "ruined_portals"),
            new LegacySeed("ancientcity", "ancient_cities"), new LegacySeed("trailruins", "trail_ruins"),
            new LegacySeed("trialchambers", "trial_chambers"), new LegacySeed("abandonedcamp", "abandoned_camp"),
            new LegacySeed("buriedtreasure", "buried_treasures"), new LegacySeed("mineshaft", "mineshafts"),
            new LegacySeed("stronghold", "strongholds"));

    private static HolderLookup<StructureSet> structureSets;

    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    @BeforeClass
    public static void initializeNative() {
        HeadlessNativeBootstrap.initialize();
        structureSets = VanillaRegistries.createWorldLookup().lookupOrThrow(Registries.STRUCTURE_SET);
    }

    @Test
    public void defaultsLeaveEveryStructureSetAtItsNativePlacementWithoutChangingTheSource() throws Exception {
        Path source = temporary.newFile("spigot.yml").toPath();
        Files.writeString(source, "config-version: 13\nworld-settings:\n  default:\n    verbose: false\n");
        byte[] original = Files.readAllBytes(source);
        WorldConfiguration configuration = HeadlessStructureConfiguration.load(options(source));
        assertEquals(WorldConfiguration.class, configuration.getClass());
        for (LegacySeed seed : LEGACY_SEEDS) {
            assertEquals(seed.structureSet(), OptionalLong.empty(), configuration.structureSeeds.seed(seed.key()));
        }
        assertArrayEquals(original, Files.readAllBytes(source));
    }

    @Test
    public void everyLegacySeedHonorsDefaultAndNamespacedOverrides() throws Exception {
        Path source = temporary.newFile("overrides.yml").toPath();
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("config-version", 13);
        int ordinal = 0;
        for (LegacySeed seed : LEGACY_SEEDS) {
            String path = "seed-" + seed.spigotName();
            yaml.set("world-settings.default." + path, 12000 + ordinal);
            yaml.set("world-settings.minecraft:overworld." + path, seed.longSeed() ? 9000000000L + ordinal : 24000L + ordinal);
            ordinal++;
        }
        yaml.set("world-settings.default.verbose", true);
        yaml.set("world-settings.legacy.seed-swamp", 9);
        yaml.save(source.toFile());
        byte[] original = Files.readAllBytes(source);
        WorldConfiguration configured = HeadlessStructureConfiguration.load(options(source));
        ordinal = 0;
        for (LegacySeed seed : LEGACY_SEEDS) {
            assertEquals(seed.structureSet(), OptionalLong.of(seed.longSeed() ? 9000000000L + ordinal : 24000L + ordinal),
                    configured.structureSeeds.seed(seed.key()));
            ordinal++;
        }
        assertArrayEquals(original, Files.readAllBytes(source));
        yaml.set("world-settings.minecraft:overworld", null);
        yaml.save(source.toFile());
        WorldConfiguration defaults = HeadlessStructureConfiguration.load(options(source));
        ordinal = 0;
        for (LegacySeed seed : LEGACY_SEEDS) {
            assertEquals(seed.structureSet(), OptionalLong.of(12000L + ordinal++), defaults.structureSeeds.seed(seed.key()));
        }
    }

    @Test
    public void paperWorldConfigurationSeedsApplyWithNativeValidation() throws Exception {
        Path source = temporary.newFile("paper-world.yml").toPath();
        Files.writeString(source, """
                structure-seeds:
                  structure-sets:
                    minecraft:villages: 17
                    minecraft:strongholds: 9000000000
                    minecraft:desert_pyramids: '41'
                    minecraft:igloos: 9000000000
                """);
        WorldConfiguration configured = HeadlessStructureConfiguration.load(options(source));
        assertEquals(Integer.valueOf(17), configured.structureSeeds.intSeed(key("villages")));
        assertEquals(OptionalLong.of(9000000000L), configured.structureSeeds.seed(key("strongholds")));
        assertEquals(Integer.valueOf(41), configured.structureSeeds.intSeed(key("desert_pyramids")));
        assertEquals(OptionalLong.empty(), configured.structureSeeds.seed(key("igloos")));
        assertEquals(OptionalLong.empty(), configured.structureSeeds.seed(key("swamp_huts")));
    }

    @Test
    public void legacyMigrationRetainsNativePrecedenceAndInvalidSeedsFail() throws Exception {
        Path source = temporary.newFile("legacy.yml").toPath();
        Files.writeString(source, """
                config-version: 12
                world-settings:
                  default:
                    seed-swamp: 11
                  legacy:
                    seed-swamp: 73
                    verbose: true
                  minecraft:overworld:
                    seed-swamp: 99
                """);
        byte[] original = Files.readAllBytes(source);
        assertEquals(Integer.valueOf(73), HeadlessStructureConfiguration.load(options(source)).structureSeeds.intSeed(key("swamp_huts")));
        assertArrayEquals(original, Files.readAllBytes(source));
        assertEquals(Integer.valueOf(99), HeadlessStructureConfiguration.load(new HeadlessStructureConfiguration.Options(
                source, "minecraft:overworld", Level.OVERWORLD, structureSets)).structureSeeds.intSeed(key("swamp_huts")));
        assertArrayEquals(original, Files.readAllBytes(source));
        for (String invalid : List.of("world-settings: [broken",
                "structure-seeds:\n  structure-sets:\n    minecraft:villages: 2.5\n",
                "structure-seeds:\n  structure-sets:\n    minecraft:missing_set: 4\n")) {
            Files.writeString(source, invalid);
            IOException failure = assertThrows(IOException.class, () -> HeadlessStructureConfiguration.load(options(source)));
            assertNotNull(failure.getCause());
            assertEquals(invalid, Files.readString(source));
        }
    }

    private static HeadlessStructureConfiguration.Options options(Path source) {
        return new HeadlessStructureConfiguration.Options(source, "legacy", Level.OVERWORLD, structureSets);
    }

    private static ResourceKey<StructureSet> key(String structureSet) {
        return ResourceKey.create(Registries.STRUCTURE_SET, Identifier.withDefaultNamespace(structureSet));
    }

    private record LegacySeed(String spigotName, String structureSet) {
        ResourceKey<StructureSet> key() {
            return HeadlessStructureConfigurationTest.key(structureSet);
        }

        boolean longSeed() {
            return spigotName.equals("stronghold");
        }
    }
}
