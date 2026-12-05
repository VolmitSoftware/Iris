/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.modded;

import art.arcane.volmlib.util.collection.KSet;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.v1217.DataFixerV1217;
import art.arcane.iris.world.history.GenerationEpochContractFactory;
import art.arcane.iris.world.history.GenerationRegistryContract;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;
import art.arcane.iris.generation.biome.IrisCustomBiomeAliasResolver;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionType;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformGenerationRegistry;
import java.lang.reflect.Constructor;
import java.util.Set;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ModdedForcedDatapackTest {
    @Test
    public void metadataUses263DataFormat() throws IOException {
        IrisPlatform previous = IrisPlatforms.getOrNull();
        Path packDirectory = Files.createTempDirectory("iris-modded-pack-format");
        IrisPlatforms.unbind();
        try {
            ModdedForcedDatapack.writePackMeta(packDirectory);
            JSONObject pack = new JSONObject(Files.readString(packDirectory.resolve("pack.mcmeta")))
                    .getJSONObject("pack");
            assertEquals(121, pack.getInt("pack_format"));
            assertEquals(121, pack.getInt("min_format"));
            assertEquals(121, pack.getInt("max_format"));
        } finally {
            if (previous != null) {
                IrisPlatforms.bind(previous);
            }
            deleteTree(packDirectory);
        }
    }

    @Test
    public void metadataFollowsTheRuntimeDataVersionThatValidationUses() throws IOException {
        IrisPlatform previous = IrisPlatforms.getOrNull();
        IrisPlatform runtime = mock(IrisPlatform.class);
        when(runtime.minecraftVersion()).thenReturn("26.2");
        Path packDirectory = Files.createTempDirectory("iris-modded-runtime-pack-format");
        IrisPlatforms.unbind();
        IrisPlatforms.bind(runtime);
        try {
            ModdedForcedDatapack.writePackMeta(packDirectory);
            JSONObject pack = new JSONObject(Files.readString(packDirectory.resolve("pack.mcmeta")))
                    .getJSONObject("pack");
            assertEquals(DataVersion.forPlatform(IrisPlatforms.live()).getPackFormat(), pack.getInt("pack_format"));
            assertEquals(DataVersion.V26_2.getPackFormat(), pack.getInt("pack_format"));
        } finally {
            IrisPlatforms.unbind();
            if (previous != null) {
                IrisPlatforms.bind(previous);
            }
            deleteTree(packDirectory);
        }
    }

    @Test
    public void retainedDimensionSourceRendersBeforeNativeRegistryExists() throws Exception {
        DataFixerV1217 fixer = new DataFixerV1217();
        IrisDimensionType type = new IrisDimension().getDimensionType();
        String source = type.toJson(fixer);
        GenerationRegistryContract.PhysicalResourceKey key = new GenerationRegistryContract.PhysicalResourceKey(
                GenerationRegistryContractFactory.DIMENSION_TYPE_REGISTRY, "iris:test_type");
        GenerationRegistryContract.GeneratedSource saved = new GenerationRegistryContract.GeneratedSource(
                GenerationRegistryContractFactory.DIMENSION_TYPE_EFFECTIVE_SOURCE_SCHEMA,
                GenerationEpochContractFactory.fingerprintDimensionType(type),
                GenerationEpochContractFactory.dimensionTypeSemanticJson(type), "test-renderer",
                GenerationRegistryContractFactory.fingerprintDefinition(
                        key, PlatformGenerationRegistry.Definition.exactJson(source), "generated"), source);
        GenerationRegistryContract contract = GenerationRegistryContract.fromDefinitionsAndGeneratedSources(
                Map.of(key, GenerationRegistryContractFactory.fingerprintGeneratedSemantic(key, saved)),
                Map.of(key, saved));
        Class<?> stageType = Class.forName(ModdedForcedDatapack.class.getName() + "$PackStageContext");
        Constructor<?> constructor = stageType.getDeclaredConstructor(Path.class, String.class, String.class,
                String.class, boolean.class, boolean.class, boolean.class, Set.class, GenerationRegistryContract.class, Path.class);
        constructor.setAccessible(true);
        IrisCustomBiomeAliasResolver resolver = (IrisCustomBiomeAliasResolver) constructor.newInstance(
                Path.of("retained"), "test", "test", "iris:test_type", false, false, true, Set.of(), contract, Path.of("dimension"));
        assertEquals(source, resolver.generatedSource(key.registryKey(), key.resourceKey(), "{}", fixer));
        assertThrows(IOException.class, () -> resolver.generatedSource(
                key.registryKey(), "iris:missing_type", "{}", fixer));
    }

    @Test
    public void packScopedIdsCannotCollideAndHaveReadableLabels() {
        String first = ModdedWorldgenIds.presetRef("overworld", "overworld");
        String second = ModdedWorldgenIds.presetRef("other", "overworld");

        assertFalse(first.equals(second));
        assertEquals("IRIS:Overworld",
                ModdedWorldgenIds.displayName(first.substring(first.indexOf(':') + 1)));
        assertEquals("IRIS:Other / Overworld",
                ModdedWorldgenIds.displayName(second.substring(second.indexOf(':') + 1)));
        assertEquals("iris:overworld", ModdedWorldgenIds.generatorIdentity("overworld"));
        assertEquals("iris:other/overworld",
                ModdedWorldgenIds.generatorIdentity("other:overworld"));
        assertEquals(
                new ModdedWorldgenIds.ScopedDimension("overworld", "overworld"),
                ModdedWorldgenIds.scopedDimensionType(
                        ModdedWorldgenIds.dimensionTypeRef("overworld", "overworld")
                ).orElseThrow()
        );
        assertEquals(
                List.of(
                        ModdedWorldgenIds.biomeRef("overworld", "overworld", "mist"),
                        "overworld:mist"
                ),
                ModdedWorldgenIds.legacyBiomeRefs("overworld", "overworld", "mist")
        );
    }

    @Test
    public void scopesSharedCustomBiomeIdsByNamespace() {
        Map<String, KSet<String>> seenBiomes = new LinkedHashMap<>();

        KSet<String> firstNamespace = ModdedForcedDatapack.biomesForNamespace(seenBiomes, "first_dimension");
        KSet<String> secondNamespace = ModdedForcedDatapack.biomesForNamespace(seenBiomes, "second_dimension");

        assertTrue(firstNamespace.add("shared_biome"));
        assertTrue(secondNamespace.add("shared_biome"));
        assertFalse(firstNamespace.add("shared_biome"));
        assertNotSame(firstNamespace, secondNamespace);
        assertEquals(2, seenBiomes.size());
    }

    @Test
    public void writesForgeBlockLootModifierListAndInstance() throws IOException {
        Path packDirectory = Files.createTempDirectory("iris-forge-loot-modifier");
        try {
            ModdedForcedDatapack.writeForgeBlockLootModifier(packDirectory);

            Path list = packDirectory.resolve("data/forge/loot_modifiers/global_loot_modifiers.json");
            Path modifier = packDirectory.resolve("data/irisworldgen/loot_modifiers/block_drops.json");
            assertTrue(Files.isRegularFile(list));
            assertTrue(Files.isRegularFile(modifier));
            assertEquals("{\n"
                    + "  \"replace\": false,\n"
                    + "  \"entries\": [\"irisworldgen:block_drops\"]\n"
                    + "}\n", Files.readString(list, StandardCharsets.UTF_8));
            assertEquals("{\n"
                    + "  \"type\": \"irisworldgen:block_drops\",\n"
                    + "  \"conditions\": []\n"
                    + "}\n", Files.readString(modifier, StandardCharsets.UTF_8));
        } finally {
            deleteTree(packDirectory);
        }
    }

    @Test
    public void publishesCompleteStagingDirectoryOverExistingPack() throws IOException {
        Path root = Files.createTempDirectory("iris-forced-pack-publish");
        try {
            Path published = Files.createDirectory(root.resolve("iris"));
            Files.writeString(published.resolve("old.txt"), "old", StandardCharsets.UTF_8);
            Path staging = Files.createDirectory(root.resolve("staging"));
            Files.writeString(staging.resolve("new.txt"), "new", StandardCharsets.UTF_8);

            ModdedForcedDatapack.publishDirectory(staging, published);

            assertFalse(Files.exists(staging));
            assertFalse(Files.exists(published.resolve("old.txt")));
            assertEquals("new", Files.readString(published.resolve("new.txt"), StandardCharsets.UTF_8));
            assertEquals(List.of("iris"), directoryEntries(root));
        } finally {
            deleteTree(root);
        }
    }

    @Test
    public void publishesStagingDirectoryWhenNoPriorPackExists() throws IOException {
        Path root = Files.createTempDirectory("iris-forced-pack-first-publish");
        try {
            Path published = root.resolve("iris");
            Path staging = Files.createDirectory(root.resolve("staging"));
            Files.writeString(staging.resolve("pack.mcmeta"), "first", StandardCharsets.UTF_8);

            ModdedForcedDatapack.publishDirectory(staging, published);

            assertEquals("first",
                    Files.readString(published.resolve("pack.mcmeta"), StandardCharsets.UTF_8));
            assertEquals(List.of("iris"), directoryEntries(root));
        } finally {
            deleteTree(root);
        }
    }

    @Test
    public void restoresPublishedPackWhenAtomicStagingMoveFails() throws IOException {
        Path root = Files.createTempDirectory("iris-forced-pack-rollback");
        try {
            Path published = Files.createDirectory(root.resolve("iris"));
            Files.writeString(published.resolve("pack.mcmeta"), "known-good", StandardCharsets.UTF_8);
            Path missingStaging = root.resolve("missing-staging");

            assertThrows(IOException.class,
                    () -> ModdedForcedDatapack.publishDirectory(missingStaging, published));

            assertEquals("known-good",
                    Files.readString(published.resolve("pack.mcmeta"), StandardCharsets.UTF_8));
            assertEquals(List.of("iris"), directoryEntries(root));
        } finally {
            deleteTree(root);
        }
    }

    @Test
    public void rejectsConflictingRegistryDefinitionsDuringMerge() throws IOException {
        Path root = Files.createTempDirectory("iris-forced-pack-conflict");
        try {
            Path source = Files.createDirectories(root.resolve("source/data/iris/worldgen/biome"));
            Path destination = Files.createDirectories(root.resolve("destination/data/iris/worldgen/biome"));
            Files.writeString(source.resolve("shared.json"), "{\"temperature\":1}", StandardCharsets.UTF_8);
            Files.writeString(destination.resolve("shared.json"), "{\"temperature\":2}", StandardCharsets.UTF_8);

            assertThrows(
                    IOException.class,
                    () -> ModdedForcedDatapack.mergeDirectory(root.resolve("source"), root.resolve("destination"))
            );
        } finally {
            deleteTree(root);
        }
    }

    @Test
    public void mergesTagFilesFromDifferentPacksIntoTheUnionOfTheirValues() throws IOException {
        Path root = Files.createTempDirectory("iris-forced-pack-tag-merge");
        try {
            Path tag = Path.of("data/minecraft/tags/worldgen/biome/water_on_map_outlines.json");
            Path source = root.resolve("source");
            Path destination = root.resolve("destination");
            Files.createDirectories(source.resolve(tag).getParent());
            Files.createDirectories(destination.resolve(tag).getParent());
            Files.writeString(source.resolve(tag),
                    "{\"replace\":false,\"values\":[\"iris:biomes/b\",\"iris:biomes/c\",{\"id\":\"mod:river\",\"required\":false}]}",
                    StandardCharsets.UTF_8);
            Files.writeString(destination.resolve(tag),
                    "{\"replace\":false,\"values\":[\"iris:biomes/a\",\"iris:biomes/b\"]}",
                    StandardCharsets.UTF_8);

            ModdedForcedDatapack.mergeDirectory(source, destination);

            JSONObject merged = new JSONObject(Files.readString(destination.resolve(tag), StandardCharsets.UTF_8));
            assertFalse(merged.getBoolean("replace"));
            List<String> values = new ArrayList<>();
            for (int index = 0; index < merged.getJSONArray("values").length(); index++) {
                Object value = merged.getJSONArray("values").get(index);
                values.add(value instanceof JSONObject entry ? entry.getString("id") : value.toString());
            }
            assertEquals(List.of("iris:biomes/a", "iris:biomes/b", "iris:biomes/c", "mod:river"), values);
        } finally {
            deleteTree(root);
        }
    }

    @Test
    public void tagMergeKeepsFirstSeenOrderAndUnionsRemoveLists() throws IOException {
        Path root = Files.createTempDirectory("iris-forced-pack-tag-order");
        try {
            Path tag = Path.of("data/minecraft/tags/worldgen/world_preset/normal.json");
            Path source = root.resolve("source");
            Path destination = root.resolve("destination");
            Files.createDirectories(source.resolve(tag).getParent());
            Files.createDirectories(destination.resolve(tag).getParent());
            Files.writeString(destination.resolve(tag),
                    "{\"replace\":false,\"values\":[\"irisworldgen:z\",\"irisworldgen:a\"],\"remove\":[\"minecraft:large_biomes\"]}",
                    StandardCharsets.UTF_8);
            Files.writeString(source.resolve(tag),
                    "{\"replace\":false,\"values\":[\"irisworldgen:m\",\"irisworldgen:a\"],\"remove\":[\"minecraft:amplified\",\"minecraft:large_biomes\"]}",
                    StandardCharsets.UTF_8);

            ModdedForcedDatapack.mergeDirectory(source, destination);

            JSONObject merged = new JSONObject(Files.readString(destination.resolve(tag), StandardCharsets.UTF_8));
            assertEquals(List.of("irisworldgen:z", "irisworldgen:a", "irisworldgen:m"), strings(merged.getJSONArray("values")));
            assertEquals(List.of("minecraft:large_biomes", "minecraft:amplified"), strings(merged.getJSONArray("remove")));
        } finally {
            deleteTree(root);
        }
    }

    @Test
    public void tagMergeWithoutRemoveListsWritesNone() throws IOException {
        Path root = Files.createTempDirectory("iris-forced-pack-tag-no-remove");
        try {
            Path tag = Path.of("data/minecraft/tags/worldgen/biome/is_overworld.json");
            for (String side : List.of("source", "destination")) {
                Files.createDirectories(root.resolve(side).resolve(tag).getParent());
                Files.writeString(root.resolve(side).resolve(tag),
                        "{\"replace\":false,\"values\":[\"iris:biomes/" + side + "\"]}", StandardCharsets.UTF_8);
            }

            ModdedForcedDatapack.mergeDirectory(root.resolve("source"), root.resolve("destination"));

            JSONObject merged = new JSONObject(Files.readString(root.resolve("destination").resolve(tag), StandardCharsets.UTF_8));
            assertFalse(merged.has("remove"));
        } finally {
            deleteTree(root);
        }
    }

    private static List<String> strings(JSONArray array) {
        List<String> values = new ArrayList<>();
        for (int index = 0; index < array.length(); index++) {
            values.add(array.get(index).toString());
        }
        return values;
    }

    @Test
    public void tagMergeKeepsStrictConflictsForNonTagFilesInTheSameMerge() throws IOException {
        Path root = Files.createTempDirectory("iris-forced-pack-tag-strict");
        try {
            Path tag = Path.of("data/minecraft/tags/worldgen/biome/is_overworld.json");
            Path biome = Path.of("data/iris/worldgen/biome/shared.json");
            for (String side : List.of("source", "destination")) {
                Files.createDirectories(root.resolve(side).resolve(tag).getParent());
                Files.createDirectories(root.resolve(side).resolve(biome).getParent());
                Files.writeString(root.resolve(side).resolve(tag),
                        "{\"replace\":false,\"values\":[\"iris:biomes/" + side + "\"]}", StandardCharsets.UTF_8);
            }
            Files.writeString(root.resolve("source").resolve(biome), "{\"temperature\":1}", StandardCharsets.UTF_8);
            Files.writeString(root.resolve("destination").resolve(biome), "{\"temperature\":2}", StandardCharsets.UTF_8);

            assertThrows(
                    IOException.class,
                    () -> ModdedForcedDatapack.mergeDirectory(root.resolve("source"), root.resolve("destination"))
            );
        } finally {
            deleteTree(root);
        }
    }

    private List<String> directoryEntries(Path root) throws IOException {
        try (Stream<Path> entries = Files.list(root)) {
            return entries.map((Path path) -> path.getFileName().toString())
                    .sorted()
                    .toList();
        }
    }

    private void deleteTree(Path root) throws IOException {
        List<Path> paths = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.comparingInt(Path::getNameCount).reversed()).forEach(paths::add);
        }
        for (Path path : paths) {
            Files.deleteIfExists(path);
        }
    }
}
