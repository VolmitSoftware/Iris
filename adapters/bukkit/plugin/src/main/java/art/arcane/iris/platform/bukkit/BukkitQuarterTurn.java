package art.arcane.iris.platform.bukkit;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.structure.object.IrisObjectRotation;
import org.bukkit.block.BlockFace;

/**
 * An object rotation applied at spins already snapped up to whole quarter turns.
 */
record BukkitQuarterTurn(IrisObjectRotation rotation, int spinxDegrees, int spinyDegrees, int spinzDegrees) {
    static BukkitQuarterTurn of(IrisObjectRotation rotation, int spinx, int spiny, int spinz) {
        return new BukkitQuarterTurn(rotation, IrisObjectRotation.quarterTurnDegrees(spinx),
                IrisObjectRotation.quarterTurnDegrees(spiny), IrisObjectRotation.quarterTurnDegrees(spinz));
    }

    IrisBlockVector apply(IrisBlockVector vector) {
        return rotation.rotate(vector, spinxDegrees, spinyDegrees, spinzDegrees);
    }

    IrisBlockVector apply(BlockFace face) {
        return apply(BukkitBlockFaces.vector(face));
    }

    BlockFace face(BlockFace face) {
        return BukkitBlockFaces.face(apply(face));
    }
}
