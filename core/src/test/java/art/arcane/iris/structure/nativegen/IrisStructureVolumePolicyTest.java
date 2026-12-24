package art.arcane.iris.structure.nativegen;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class IrisStructureVolumePolicyTest {
    @Test
    public void structureWhoseBiomesNeverOccurIsNotSearched() {
        IrisStructureVolumePolicy policy = new IrisStructureVolumePolicy(
                (String key) -> List.of("minecraft:soul_sand_valley"));

        IrisNativeStructureDecision decision = policy.resolve(
                engine("minecraft:plains", "minecraft:river"), "minecraft:nether_fossil", true);

        assertFalse(decision.generate());
        assertEquals(NativeStructureGenerationStatus.NO_BIOME, decision.status());
    }

    @Test
    public void structureWithOneOccurringBiomeIsSearched() {
        IrisStructureVolumePolicy policy = new IrisStructureVolumePolicy(
                (String key) -> List.of("minecraft:meadow", "minecraft:plains"));

        assertTrue(policy.resolve(engine("minecraft:plains"), "minecraft:village_plains", false).generate());
    }

    @Test
    public void everyRuntimeIsJudgedByItsOwnBiomes() {
        AtomicInteger lookups = new AtomicInteger();
        IrisStructureVolumePolicy policy = new IrisStructureVolumePolicy((String key) -> {
            lookups.incrementAndGet();
            return List.of("minecraft:desert");
        });

        assertTrue(policy.resolve(engine("minecraft:desert"), "minecraft:desert_pyramid", false).generate());
        assertFalse(policy.resolve(engine("minecraft:plains"), "minecraft:desert_pyramid", false).generate());
        assertEquals(1, lookups.get());
    }

    private static Engine engine(String... structureBiomes) {
        Engine engine = mock(Engine.class);
        IrisDimension dimension = mock(IrisDimension.class);
        when(engine.getData()).thenReturn(mock(IrisData.class));
        when(engine.getDimension()).thenReturn(dimension);
        when(dimension.getImportedStructures()).thenReturn(new IrisImportedStructureControl());
        when(dimension.getStructures()).thenReturn(new KList<>());
        when(dimension.getAllRegions(engine)).thenReturn(new KList<>());
        when(dimension.getReachableBiomes(engine)).thenReturn(new KList<>());
        when(dimension.getStructureBiomeKeys(any())).thenReturn(Set.of(structureBiomes));
        return engine;
    }
}
