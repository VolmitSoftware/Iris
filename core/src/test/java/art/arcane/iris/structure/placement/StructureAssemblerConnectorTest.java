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

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class StructureAssemblerConnectorTest extends StructureAssemblerSupport {
    @Test
    public void attachedNonRotatablePieceKeepsItsAuthoredFacing() {
        Fixture fixture = new Fixture();
        IrisJigsawConnector startConnector = connector(IrisDirection.EAST_POSITIVE_X, "target", "start", "door");
        IrisJigsawPiece startPiece = piece("start-object", false, startConnector);
        IrisJigsawConnector candidateConnector = connector(IrisDirection.NORTH_NEGATIVE_Z, "", "door", "");
        IrisJigsawPiece candidatePiece = piece("candidate-object", false, candidateConnector);
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("target", pool("", "candidate-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("candidate-piece", candidatePiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("candidate-object", new IrisObject(1, 1, 1));

        StructureAssemblyResult fixed = fixture.assembler(
                structure("start", 1), 0, 0, 0).assemble(new RNG(11L));

        assertEquals(StructureAssemblyStatus.FAILED_UNCAPPED, fixed.status());

        candidatePiece.setRotatable(true);
        List<PlacedStructurePiece> rotatable = completedPieces(
                fixture.assembler(structure("start", 1), 0, 0, 0), new RNG(11L));

        assertEquals(2, rotatable.size());
        assertSame(candidatePiece, rotatable.get(1).getPiece());
    }

    @Test
    public void alignedRuntimeConnectorsPreserveTopOrientation() {
        Fixture fixture = new Fixture();
        IrisJigsawConnector source = connector(IrisDirection.EAST_POSITIVE_X, "target", "start", "door")
                .setJoint(JigsawJoint.ALIGNED)
                .setTop(IrisDirection.UP_POSITIVE_Y);
        IrisJigsawConnector target = connector(IrisDirection.WEST_NEGATIVE_X, "target", "door", "unused")
                .setTop(IrisDirection.DOWN_NEGATIVE_Y);
        IrisJigsawPiece startPiece = piece("start-object", false, source);
        IrisJigsawPiece targetPiece = piece("target-object", false, target);
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("target", pool("", "target-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("target-piece", targetPiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("target-object", new IrisObject(1, 1, 1));

        assertEquals(StructureAssemblyStatus.FAILED_UNCAPPED,
                fixture.assembler(structure("start", 1), 0, 0, 0)
                        .assemble(new RNG(13L)).status());

        target.setTop(IrisDirection.UP_POSITIVE_Y);
        List<PlacedStructurePiece> placed = completedPieces(
                fixture.assembler(structure("start", 1), 0, 0, 0), new RNG(13L));
        assertEquals(2, placed.size());
    }

    @Test
    public void rotatableCandidatesAttachThroughEitherCornerConnectorAcrossSeeds() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", false,
                connector(IrisDirection.NORTH_NEGATIVE_Z, "turns", "door", "door")
                        .setPosition(new IrisPosition(1, 0, 0))
                        .setJoint(JigsawJoint.ALIGNED));
        IrisJigsawPiece cornerPiece = piece("corner-object", true,
                connector(IrisDirection.NORTH_NEGATIVE_Z, "", "door", "door")
                        .setPosition(new IrisPosition(1, 0, 0))
                        .setJoint(JigsawJoint.ALIGNED),
                connector(IrisDirection.EAST_POSITIVE_X, "", "door", "door")
                        .setPosition(new IrisPosition(2, 0, 1))
                        .setJoint(JigsawJoint.ALIGNED));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("turns", pool("", "corner-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("corner-piece", cornerPiece);
        fixture.object("start-object", new IrisObject(3, 1, 3));
        fixture.object("corner-object", new IrisObject(3, 1, 3));
        StructureAssembler assembler = fixture.assembler(structure("start", 1), 0, 0, 0);

        Set<Integer> attachedConnectors = new HashSet<>();
        for (long seed = 0; seed < 64; seed++) {
            PlacedStructurePiece corner = requirePlacedPiece(completedPieces(assembler, new RNG(seed)), cornerPiece);
            for (int index = 0; index < cornerPiece.getConnectors().size(); index++) {
                if (corner.getRotation().rotate(cornerPiece.getConnectors().get(index).getDirection())
                        == IrisDirection.SOUTH_POSITIVE_Z) {
                    attachedConnectors.add(index);
                }
            }
        }

        assertEquals(Set.of(0, 1), attachedConnectors);
    }

    @Test
    public void connectorChannelsMustMatchExactly() {
        Fixture fixture = new Fixture();
        IrisJigsawConnector source = connector(
                IrisDirection.EAST_POSITIVE_X, "target", "start", "door").setChannel("road");
        IrisJigsawConnector target = connector(
                IrisDirection.WEST_NEGATIVE_X, "", "door", "").setChannel("room");
        IrisJigsawPiece startPiece = piece("start-object", false, source);
        IrisJigsawPiece targetPiece = piece("target-object", false, target);
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("target", pool("", "target-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("target-piece", targetPiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("target-object", new IrisObject(1, 1, 1));
        IrisStructure structure = structure("start", 1);

        assertEquals(StructureAssemblyStatus.FAILED_UNCAPPED,
                fixture.assembler(structure, 0, 0, 0).assemble(new RNG(107L)).status());

        target.setChannel("Road");
        assertEquals(StructureAssemblyStatus.FAILED_UNCAPPED,
                fixture.assembler(structure, 0, 0, 0).assemble(new RNG(107L)).status());

        target.setChannel(" road");
        assertEquals(StructureAssemblyStatus.FAILED_UNCAPPED,
                fixture.assembler(structure, 0, 0, 0).assemble(new RNG(107L)).status());

        target.setChannel("road");
        List<PlacedStructurePiece> placed = completedPieces(
                fixture.assembler(structure, 0, 0, 0), new RNG(107L));

        assertEquals(2, placed.size());
    }
}
