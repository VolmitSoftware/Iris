package art.arcane.iris.structure.nativegen;

import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import org.junit.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import java.util.Optional;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

public class ReplacedStructureRecordsTest {
    private static final String KEY = "minecraft:trial_chambers";

    private final IrisEngine engine = mock(IrisEngine.class);
    private final IrisEngine.GenerationRuntimeBinding live = mock(IrisEngine.GenerationRuntimeBinding.class);
    private final IrisEngine.GenerationRuntimeScope liveScope = mock(IrisEngine.GenerationRuntimeScope.class);
    private final NativeStructureOwnershipRecord record = mock(NativeStructureOwnershipRecord.class);

    @Test
    public void recordsOfAWorldWithoutHistoryComeFromTheLiveRuntime() {
        attach(null);
        try (MockedStatic<NativeStructureOwnershipStore> store = mockStatic(NativeStructureOwnershipStore.class);
             MockedStatic<NativeStructureGenerationPolicy> pack = pack(NativeStructureGenerationStatus.GENERATE_NATIVE)) {
            store.when(() -> NativeStructureOwnershipStore.findPersisted(engine, KEY, 4, 5)).thenReturn(record);

            assertSame(record, new ReplacedStructureRecords(engine).findPersisted(KEY, 4, 5));

            InOrder order = inOrder(engine, NativeStructureOwnershipStore.class, liveScope);
            order.verify(engine).openGenerationRuntimeScope(live);
            order.verify(store, () -> NativeStructureOwnershipStore.findPersisted(engine, KEY, 4, 5));
            order.verify(liveScope).close();
        }
    }

    @Test
    public void recordsOfAWorldWithHistoryUseTheRouteOfTheirOwnChunk() throws Exception {
        GenerationHistoryRuntimeRouter router = mock(GenerationHistoryRuntimeRouter.class);
        GenerationHistoryRuntimeRouter.RuntimeStage stage = mock(GenerationHistoryRuntimeRouter.RuntimeStage.class);
        when(router.openStage(4, 5)).thenReturn(stage);
        when(record.originChunkX()).thenReturn(4);
        when(record.originChunkZ()).thenReturn(5);
        attach(router);
        try (MockedStatic<NativeStructureOwnershipStore> store = mockStatic(NativeStructureOwnershipStore.class)) {
            new ReplacedStructureRecords(engine).record(record);
            new ReplacedStructureRecords(engine).discard(KEY, 4, 5);

            InOrder order = inOrder(router, NativeStructureOwnershipStore.class, stage);
            order.verify(router).openStage(4, 5);
            order.verify(store, () -> NativeStructureOwnershipStore.record(engine, record));
            order.verify(stage).close();
            order.verify(router).openStage(4, 5);
            order.verify(store, () -> NativeStructureOwnershipStore.discard(engine, KEY, 4, 5));
            order.verify(stage).close();
        }
    }

    @Test
    public void aStructureThePackSwitchedOffStaysOffDespiteItsRecord() {
        attach(null);
        try (MockedStatic<NativeStructureOwnershipStore> store = mockStatic(NativeStructureOwnershipStore.class);
             MockedStatic<NativeStructureGenerationPolicy> pack = pack(NativeStructureGenerationStatus.DISABLED_BY_PACK)) {
            store.when(() -> NativeStructureOwnershipStore.findPersisted(engine, KEY, 4, 5)).thenReturn(record);

            assertNull(new ReplacedStructureRecords(engine).findPersisted(KEY, 4, 5));

            store.verify(() -> NativeStructureOwnershipStore.findPersisted(engine, KEY, 4, 5), never());
        }
    }

    private void attach(GenerationHistoryRuntimeRouter router) {
        when(engine.getGenerationHistoryRuntimeRouter()).thenReturn(Optional.ofNullable(router));
        when(engine.getActiveGenerationRuntimeBinding()).thenReturn(live);
        when(engine.openGenerationRuntimeScope(live)).thenReturn(liveScope);
    }

    private MockedStatic<NativeStructureGenerationPolicy> pack(NativeStructureGenerationStatus status) {
        IrisNativeStructureDecision decision = mock(IrisNativeStructureDecision.class);
        when(decision.status()).thenReturn(status);
        MockedStatic<NativeStructureGenerationPolicy> pack = mockStatic(NativeStructureGenerationPolicy.class);
        pack.when(() -> NativeStructureGenerationPolicy.resolve(engine, KEY, false)).thenReturn(decision);
        return pack;
    }
}
