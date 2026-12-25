package art.arcane.iris.testsupport;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.datapack.v1217.DataFixerV1217;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.PlatformGenerationRegistry;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.world.history.GenerationEpoch;
import art.arcane.iris.world.history.GenerationEpochContractFactory;
import art.arcane.iris.world.history.GenerationHistory;
import art.arcane.iris.world.history.GenerationPackFingerprint;
import art.arcane.iris.world.history.GenerationRegistryContract;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Publishes the generation history of a world without a server. */
public final class WorldHistories {
    private static final long WORLD_SEED = 77L;

    private WorldHistories() {
    }

    public static GenerationHistory publish(Path worldRoot, Path pack, String dimensionKey) throws IOException {
        IrisData data = IrisData.openDatapackCompiler(pack.toFile());
        try {
            IrisDimension dimension = data.getDimensionLoader().load(dimensionKey);
            PlatformRegistries registries = mock(PlatformRegistries.class);
            when(registries.blockTypeKeys()).thenReturn(List.of());
            when(registries.entityKeys()).thenReturn(List.of());
            GenerationRegistryContract registryContract = GenerationRegistryContractFactory.create(
                    data, dimension, fingerprint(pack), new DataFixerV1217(), registries, new BootstrapRegistry());
            return publish(worldRoot, pack, GenerationEpochContractFactory.create(
                    dimension, dimensionKey, "iris:" + dimension.getDimensionTypeKey()), registryContract);
        } finally {
            data.close();
        }
    }

    /** Skips loading the pack, for a pack that cannot load or whose content does not matter. */
    public static GenerationHistory publishUnread(Path worldRoot, Path pack, String dimensionKey) throws IOException {
        GenerationEpoch.DimensionContract contract = new GenerationEpoch.DimensionContract(dimensionKey,
                "iris:" + dimensionKey, "NORMAL", "OVERWORLD", 127, -64, 384, 384, 1D, false, "none", 0,
                "0".repeat(64), GenerationEpochContractFactory.CURRENT_DIMENSION_TYPE_FINGERPRINT_SCHEMA,
                "c".repeat(64));
        return publish(worldRoot, pack, contract, GenerationRegistryContract.empty());
    }

    private static GenerationHistory publish(Path worldRoot, Path pack, GenerationEpoch.DimensionContract dimension,
                                             GenerationRegistryContract registryContract) throws IOException {
        Files.createDirectories(worldRoot);
        return GenerationHistory.create(worldRoot, pack, fingerprint(pack), WORLD_SEED, dimension, registryContract);
    }

    private static String fingerprint(Path pack) throws IOException {
        return GenerationPackFingerprint.compute(pack, GenerationPackFingerprint.CURRENT_VERSION);
    }

    private static final class BootstrapRegistry implements PlatformGenerationRegistry {
        @Override
        public String runtimeIdentity() {
            return "bootstrap-test";
        }

        @Override
        public String dimensionTypeResourceKey(String packName, String dimensionKey, String dimensionTypeKey) {
            return "iris:" + dimensionTypeKey;
        }

        @Override
        public Definition definition(String registryKey, String resourceKey) {
            return Definition.resourceIdentity(registryKey, resourceKey);
        }
    }
}
