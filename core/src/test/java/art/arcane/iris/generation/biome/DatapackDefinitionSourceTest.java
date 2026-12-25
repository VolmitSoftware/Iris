package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionType;
import art.arcane.iris.pack.datapack.v1217.DataFixerV1217;
import art.arcane.iris.spi.PlatformGenerationRegistry;
import art.arcane.iris.world.history.GenerationEpochContractFactory;
import art.arcane.iris.world.history.GenerationRegistryContract;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;
import org.junit.Test;

import java.io.IOException;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class DatapackDefinitionSourceTest {
    @Test
    public void retainedDimensionTypeRendersBeforeTheServerRegistryExists() throws IOException {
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
        DatapackDefinitionSource retained = DatapackDefinitionSource.retained(
                GenerationRegistryContract.fromDefinitionsAndGeneratedSources(
                        Map.of(key, GenerationRegistryContractFactory.fingerprintGeneratedSemantic(key, saved)),
                        Map.of(key, saved)));

        assertEquals(source, retained.definition(key.registryKey(), key.resourceKey(), "{}", fixer));
        assertThrows(IOException.class, () -> retained.definition(
                key.registryKey(), "iris:missing_type", "{}", fixer));
        assertEquals("{}", DatapackDefinitionSource.currentPack().definition(
                key.registryKey(), "iris:missing_type", "{}", fixer));
    }
}
