package art.arcane.iris.structure.placement;

import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.graph.StructureAssemblyResult;
import art.arcane.iris.structure.graph.StructureAssemblyStatus;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.JigsawJoint;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StructureAssemblerBoundsTest extends StructureAssemblerSupport {
    @Test
    public void evenSizedBoundsContainExactlyTheObjectFootprint() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", false);
        fixture.pool("start", pool("", "start-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.object("start-object", new IrisObject(4, 2, 6));

        PlacedStructurePiece placed = completedPieces(
                fixture.assembler(structure("start", 1), 10, 20, 30), new RNG(53L)).getFirst();

        assertBounds(placed, 8, 19, 27, 11, 20, 32);
    }

    @Test
    public void spatialRotatedEvenSizedBoundsPreserveExistingAsymmetricCentering() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", true);
        fixture.pool("start", pool("", "start-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.object("start-object", new IrisObject(4, 2, 6));

        StructureAssembler assembler = fixture.assembler(structure("start", 1), 10, 20, 30);
        assertBounds(completedPieces(assembler, rotationIndex(1)).getFirst(), 7, 19, 29, 12, 20, 32);
        assertBounds(completedPieces(assembler, rotationIndex(2)).getFirst(), 9, 19, 28, 12, 20, 33);
        assertBounds(completedPieces(assembler, rotationIndex(3)).getFirst(), 8, 19, 28, 13, 20, 31);
    }

    @Test
    public void collisionUsesHalfOpenEdgesForInclusivePieceBounds() {
        PlacedStructurePiece origin = bounds(0, 0, 0, 0, 0, 0);
        PlacedStructurePiece overlap = bounds(0, 0, 0, 0, 0, 0);
        PlacedStructurePiece adjacent = bounds(1, 0, 0, 1, 0, 0);

        assertTrue(origin.intersects(overlap));
        assertFalse(origin.intersects(adjacent));
        assertFalse(adjacent.intersects(origin));
    }

    @Test
    public void collisionRequiresBothOverlappingPiecesToBeCollidable() {
        StructureAssemblyResult bothCollidable = overlappingPair(true, true);
        StructureAssemblyResult placedScaffold = overlappingPair(false, true);
        StructureAssemblyResult candidateScaffold = overlappingPair(true, false);

        assertEquals(StructureAssemblyStatus.FAILED_UNCAPPED, bothCollidable.status());
        assertEquals(1, bothCollidable.pieces().size());
        assertEquals(StructureAssemblyStatus.COMPLETE, placedScaffold.status());
        assertEquals(2, placedScaffold.pieces().size());
        assertEquals(StructureAssemblyStatus.COMPLETE, candidateScaffold.status());
        assertEquals(2, candidateScaffold.pieces().size());
    }

    @Test
    public void pillagerOutpostAirScaffoldAllowsTheWatchtowerToOverlapItsNativeBounds() {
        Fixture fixture = new Fixture();
        IrisJigsawConnector baseEntrance = connector(
                IrisDirection.NORTH_NEGATIVE_Z,
                "towers",
                "minecraft:entrance",
                "minecraft:entrance")
                .setPosition(new IrisPosition(8, 1, 14))
                .setJoint(JigsawJoint.ALIGNED);
        IrisJigsawConnector towerEntrance = connector(
                IrisDirection.SOUTH_POSITIVE_Z,
                "terminal",
                "minecraft:entrance",
                "minecraft:entrance")
                .setPosition(new IrisPosition(7, 1, 13))
                .setJoint(JigsawJoint.ALIGNED);
        IrisJigsawPiece basePlate = piece("base-plate-object", true, baseEntrance);
        IrisJigsawPiece watchtower = piece("watchtower-object", true, towerEntrance);
        fixture.pool("start", pool("terminal", "base-plate"));
        fixture.pool("towers", pool("terminal", "watchtower"));
        fixture.piece("base-plate", basePlate);
        fixture.piece("watchtower", watchtower);
        fixture.object("base-plate-object", new IrisObject(16, 30, 16));
        fixture.object("watchtower-object", new IrisObject(15, 21, 15));
        IrisStructure structure = structure("start", 1);

        StructureAssemblyResult collidable = fixture.assembler(structure, 0, 0, 0)
                .assemble(firstChoiceRng());
        basePlate.setCollidable(false);
        List<PlacedStructurePiece> placed = completedPieces(
                fixture.assembler(structure, 0, 0, 0), firstChoiceRng());
        PlacedStructurePiece placedBase = requirePlacedPiece(placed, basePlate);
        PlacedStructurePiece placedTower = requirePlacedPiece(placed, watchtower);

        assertEquals(StructureAssemblyStatus.COMPLETE, collidable.status());
        assertEquals(1, collidable.pieces().size());
        assertEquals(2, placed.size());
        assertTrue(placedBase.intersects(placedTower));
        assertEquals(-8, placedBase.getMinX());
        assertEquals(7, placedBase.getMaxX());
        assertEquals(-7, placedTower.getMinX());
        assertEquals(7, placedTower.getMaxX());
    }

    private static StructureAssemblyResult overlappingPair(
            boolean placedCollidable,
            boolean candidateCollidable
    ) {
        Fixture fixture = new Fixture();
        IrisJigsawPiece start = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "target", "start", "door"))
                .setCollidable(placedCollidable);
        IrisJigsawPiece candidate = piece("candidate-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "terminal", "door", "unused"))
                .setCollidable(candidateCollidable);
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("target", pool("", "candidate-piece"));
        fixture.piece("start-piece", start);
        fixture.piece("candidate-piece", candidate);
        fixture.object("start-object", new IrisObject(3, 3, 3));
        fixture.object("candidate-object", new IrisObject(3, 3, 3));
        return fixture.assembler(structure("start", 1), 0, 0, 0).assemble(new RNG(137L));
    }

    private static PlacedStructurePiece bounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return new PlacedStructurePiece(null, null, 0, 0, 0, null, minX, minY, minZ, maxX, maxY, maxZ);
    }
}
