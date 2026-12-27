package art.arcane.iris.world.history;

import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.structure.nativegen.IrisNativeStructureDecision;
import art.arcane.iris.structure.placement.IrisStructureTerrain;
import art.arcane.iris.structure.nativegen.NativeStructureGenerationStatus;
import art.arcane.iris.structure.nativegen.NativeStructureOwnershipBundle;
import art.arcane.iris.structure.nativegen.NativeStructureOwnershipRecord;
import art.arcane.iris.testsupport.MantleChunks;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class RegenerationJournalTest {
    private final MantleChunks saved = new MantleChunks(64);
    private final MantleChunks regenerated = new MantleChunks(64);
    private final IrisEngine engine = mock(IrisEngine.class);

    public RegenerationJournalTest() {
        EngineMantle mantle = mock(EngineMantle.class);
        when(mantle.getMantle()).thenReturn(regenerated.mantle());
        when(engine.getMantle()).thenReturn(mantle);
    }

    @Test
    public void structureOwnersOfTheOldChunkStayWithTheNewOne() {
        NativeStructureOwnershipBundle owners = NativeStructureOwnershipBundle.empty().with(owner(2, 3));
        saved.set(2 << 4, 0, 3 << 4, NativeStructureOwnershipBundle.class, owners);
        saved.set(2 << 4, 5, 3 << 4, String.class, "old terrain");

        RegenerationJournal.keepStructureOwners(engine, 2, 3, chunk());

        assertEquals(owners, regenerated.at(2 << 4, 0, 3 << 4, NativeStructureOwnershipBundle.class));
        assertNull(regenerated.at(2 << 4, 5, 3 << 4, String.class));
    }

    @Test
    public void aChunkWithoutOwnersAddsNothing() {
        RegenerationJournal.keepStructureOwners(engine, 2, 3, chunk());

        assertNull(regenerated.at(2 << 4, 0, 3 << 4, NativeStructureOwnershipBundle.class));
    }

    private MantleChunk<Matter> chunk() {
        return saved.mantle().getChunk(2, 3);
    }

    private static NativeStructureOwnershipRecord owner(int x, int z) {
        IrisNativeStructureDecision decision = new IrisNativeStructureDecision(
                NativeStructureGenerationStatus.GENERATE_NATIVE, 0, null, false, null, new IrisStructureTerrain());
        return new NativeStructureOwnershipRecord(NativeStructureOwnershipRecord.CURRENT_SCHEMA, "minecraft:village_plains",
                x, z, 7L, 47, x << 4, 43, z << 4, (x << 4) + 31, 78, (z << 4) + 31, 58, x - 8, x + 8, z - 8, z + 8,
                "34".repeat(32), NativeStructureOwnershipRecord.DecisionSnapshot.capture(decision));
    }
}
