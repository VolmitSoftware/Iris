package art.arcane.iris.world.history;

import art.arcane.iris.world.history.GenerationRegistryContract.PhysicalResourceKey;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Decides whether two epochs generate the same land. Pack folders whose files shape no land are listed here, so a
 * resource type nobody thought of counts as land.
 */
final class GenerationLand {
    private static final Set<String> FOLDERS_WITHOUT_LAND = Set.of("loot", "entities", "spawners", "markers");
    private static final Set<String> REGISTRIES_NAMED_BY_ANY_FILE = Set.of(
            GenerationRegistryContractFactory.BLOCK_REGISTRY, GenerationRegistryContractFactory.ENTITY_TYPE_REGISTRY);

    private final Map<String, String> fingerprintsByEpoch = new HashMap<>();

    boolean isSame(GenerationEpoch previous, Path previousPack, GenerationEpoch next, Path nextPack) throws IOException {
        return previous.worldSeed() == next.worldSeed()
                && previous.kernelVersion().equals(next.kernelVersion())
                && previous.generatorRevision() == next.generatorRevision()
                && previous.dimensionContract().hasSameLand(next.dimensionContract())
                && fingerprint(previous, previousPack).equals(fingerprint(next, nextPack))
                && hasSameRegistry(previous.registryContract(), next.registryContract(), nextPack);
    }

    private String fingerprint(GenerationEpoch epoch, Path pack) throws IOException {
        String known = fingerprintsByEpoch.get(epoch.epochId());
        if (known == null) {
            known = GenerationPackFingerprint.computeWithout(pack, FOLDERS_WITHOUT_LAND);
            fingerprintsByEpoch.put(epoch.epochId(), known);
        }
        return known;
    }

    /** The land files are the same, so a key that differs and that they do not name comes from loot or mobs. */
    private static boolean hasSameRegistry(
            GenerationRegistryContract previous,
            GenerationRegistryContract next,
            Path pack
    ) throws IOException {
        if (previous.equals(next)) {
            return true;
        }
        if (previous.fingerprintSchema() != next.fingerprintSchema()
                || !previous.generatedSources().equals(next.generatedSources())
                || !previous.biomeTags().equals(next.biomeTags())
                || !previous.studioBiomeBindings().equals(next.studioBiomeBindings())) {
            return false;
        }
        Set<PhysicalResourceKey> definitions = new HashSet<>(previous.definitions().keySet());
        definitions.addAll(next.definitions().keySet());
        Set<String> changed = new HashSet<>();
        for (PhysicalResourceKey key : definitions) {
            if (Objects.equals(previous.definitions().get(key), next.definitions().get(key))) {
                continue;
            }
            if (!REGISTRIES_NAMED_BY_ANY_FILE.contains(key.registryKey())) {
                return false;
            }
            changed.add(key.resourceKey());
        }
        for (String key : previous.absentKeys()) {
            if (!next.absentKeys().contains(key)) {
                changed.add(key);
            }
        }
        for (String key : next.absentKeys()) {
            if (!previous.absentKeys().contains(key)) {
                changed.add(key);
            }
        }
        return changed.isEmpty() || !GenerationRegistryContractFactory.namesAny(pack, FOLDERS_WITHOUT_LAND, changed);
    }
}
