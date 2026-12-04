package art.arcane.iris.platform.bukkit.nms;

import net.minecraft.core.Vec3i;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacementType;

import java.util.Optional;

final class UnsupportedPlacement extends StructurePlacement {
    // Vanilla still uses this Mojang-deprecated API and offers no replacement; the test mirrors it.
    @SuppressWarnings("deprecation")
    UnsupportedPlacement(Optional<ExclusionZone> exclusionZone) {
        super(Vec3i.ZERO, FrequencyReductionMethod.DEFAULT, 1F, 1, exclusionZone);
    }

    @Override
    protected boolean isPlacementChunk(ChunkGeneratorStructureState state, int x, int z) {
        return false;
    }

    @Override
    public StructurePlacementType<?> type() {
        return null;
    }
}
