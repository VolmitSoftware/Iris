package art.arcane.iris.modded;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.nativegen.NativeStructureOwnershipRecord;
import art.arcane.iris.structure.nativegen.NativeStructureStartPlan;
import art.arcane.iris.structure.nativegen.ReplacedStructureRecords;
import art.arcane.volmlib.nativelib.terrain.structure.StructureReferencePolicy;

final class RegeneratedStructurePolicy extends ModdedNativeStructurePolicy {
    RegeneratedStructurePolicy(IrisModdedChunkGenerator generator) {
        super(generator);
    }

    @Override
    public StructureReferencePolicy<NativeStructureStartPlan, NativeStructureOwnershipRecord> structurePolicy(Engine context) {
        return new ReplacedStructureRecords(context);
    }
}
