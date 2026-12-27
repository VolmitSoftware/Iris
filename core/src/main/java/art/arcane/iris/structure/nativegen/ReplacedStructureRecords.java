package art.arcane.iris.structure.nativegen;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.volmlib.nativelib.terrain.structure.StructureFingerprint;
import art.arcane.volmlib.nativelib.terrain.structure.StructureReferencePolicy;

import java.io.IOException;
import java.util.function.Supplier;

/** Keeps the scoped runtime's answers about the terrain, but reads and writes records of placed structures in the live one. */
public final class ReplacedStructureRecords
        implements StructureReferencePolicy<NativeStructureStartPlan, NativeStructureOwnershipRecord> {
    private final Engine engine;
    private final IrisStructurePolicy scoped;

    public ReplacedStructureRecords(Engine engine) {
        this.engine = engine;
        this.scoped = new IrisStructurePolicy(engine);
    }

    @Override
    public NativeStructureOwnershipRecord findPersisted(String structureKey, int chunkX, int chunkZ) {
        // A record always allows its structure, so the pack that switched it off since has to be asked first.
        if (scoped.resolve(structureKey, false).status() == NativeStructureGenerationStatus.DISABLED_BY_PACK) {
            return null;
        }
        return live(chunkX, chunkZ, () -> scoped.findPersisted(structureKey, chunkX, chunkZ));
    }

    @Override
    public void record(NativeStructureOwnershipRecord ownership) {
        live(ownership.originChunkX(), ownership.originChunkZ(), () -> {
            scoped.record(ownership);
            return null;
        });
    }

    @Override
    public void discard(String structureKey, int chunkX, int chunkZ) {
        live(chunkX, chunkZ, () -> {
            scoped.discard(structureKey, chunkX, chunkZ);
            return null;
        });
    }

    private <T> T live(int chunkX, int chunkZ, Supplier<T> operation) {
        if (!(engine instanceof IrisEngine irisEngine)) {
            return operation.get();
        }
        GenerationHistoryRuntimeRouter router = irisEngine.getGenerationHistoryRuntimeRouter().orElse(null);
        if (router == null) {
            try (IrisEngine.GenerationRuntimeScope runtime = irisEngine.openGenerationRuntimeScope(
                    irisEngine.getActiveGenerationRuntimeBinding())) {
                return operation.get();
            }
        }
        try (GenerationHistoryRuntimeRouter.RuntimeStage stage = router.openStage(chunkX, chunkZ)) {
            return operation.get();
        } catch (IOException failure) {
            throw new IllegalStateException("Unable to reach the structure records of chunk "
                    + chunkX + "," + chunkZ + ".", failure);
        }
    }

    @Override
    public NativeStructureStartPlan matchingPlan(String structureKey, int chunkX, int chunkZ) {
        return scoped.matchingPlan(structureKey, chunkX, chunkZ);
    }

    @Override
    public NativeStructureOwnershipRecord capture(StructureFingerprint fingerprint, NativeStructureStartPlan plan) {
        return scoped.capture(fingerprint, plan);
    }

    @Override
    public boolean sourceReplaced(String structureKey, boolean underground) {
        return scoped.sourceReplaced(structureKey, underground);
    }

    @Override
    public int surfaceHeight(int blockX, int blockZ) {
        return scoped.surfaceHeight(blockX, blockZ);
    }

    @Override
    public GenerationHistoryRuntimeRouter.CoordinateScope openOriginScope(int chunkX, int chunkZ) {
        return scoped.openOriginScope(chunkX, chunkZ);
    }

    @Override
    public IrisNativeStructureDecision resolve(String structureKey, boolean underground) {
        return scoped.resolve(structureKey, underground);
    }

    @Override
    public void invalidated(String structureKey) {
        scoped.invalidated(structureKey);
    }
}
