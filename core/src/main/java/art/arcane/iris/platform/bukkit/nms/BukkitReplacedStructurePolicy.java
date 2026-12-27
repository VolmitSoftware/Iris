package art.arcane.iris.platform.bukkit.nms;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.nativegen.NativeStructureOwnershipRecord;
import art.arcane.iris.structure.nativegen.NativeStructureStartPlan;
import art.arcane.iris.structure.nativegen.ReplacedStructureRecords;
import art.arcane.volmlib.nativelib.terrain.structure.StructureReferencePolicy;

final class BukkitReplacedStructurePolicy extends BukkitStructureStagePolicy {
    BukkitReplacedStructurePolicy(Engine engine) {
        super(engine);
    }

    @Override
    public StructureReferencePolicy<NativeStructureStartPlan, NativeStructureOwnershipRecord> structurePolicy(Engine context) {
        return new ReplacedStructureRecords(context);
    }
}
