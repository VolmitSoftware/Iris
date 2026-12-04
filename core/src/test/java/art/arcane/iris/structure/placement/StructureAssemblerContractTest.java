package art.arcane.iris.structure.placement;

import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.structure.graph.StructureAssemblyResult;
import art.arcane.iris.structure.graph.StructureAssemblyStatus;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class StructureAssemblerContractTest extends StructureAssemblerSupport {
    @Test
    public void malformedStartConnectorDataFailsLoudly() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", false);
        startPiece.setConnectors(null);
        fixture.pool("start", pool("", "start-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));

        assertThrows(IllegalStateException.class,
                () -> fixture.assembler(structure("start", 1), 0, 0, 0).assemble(new RNG(3L)));
    }

    @Test
    public void corruptWeightedPeerFailsBeforeCandidateSelection() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "branch", "start", "door"));
        IrisJigsawPiece validPiece = piece("valid-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""));
        IrisJigsawPiece fallbackPiece = piece("fallback-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("branch", pool("fallback", "valid-piece", "missing-piece"));
        fixture.pool("fallback", pool("", "fallback-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("valid-piece", validPiece);
        fixture.piece("fallback-piece", fallbackPiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("valid-object", new IrisObject(1, 1, 1));
        fixture.object("fallback-object", new IrisObject(1, 1, 1));

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> fixture.assembler(structure("start", 2), 0, 0, 0).assemble(new RNG(17L)));

        assertTrue(failure.getMessage().contains("branch"));
        assertTrue(failure.getMessage().contains("missing-piece"));
    }

    @Test
    public void corruptUnselectedStartEntryFailsBeforeCandidateSelection() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece validPiece = piece("valid-object", false);
        fixture.pool("start", pool("", "valid-piece", "missing-piece"));
        fixture.piece("valid-piece", validPiece);
        fixture.object("valid-object", new IrisObject(1, 1, 1));

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> fixture.assembler(structure("start", 1), 0, 0, 0).assemble(new RNG(18L)));

        assertTrue(failure.getMessage().contains("start"));
        assertTrue(failure.getMessage().contains("missing-piece"));
    }

    @Test
    public void malformedNestedConnectorDoesNotFallThroughToAuthoredFallback() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "branch", "start", "door"));
        IrisJigsawPiece malformedPiece = piece("malformed-object", false);
        malformedPiece.getConnectors().add((IrisJigsawConnector) null);
        IrisJigsawPiece fallbackPiece = piece("fallback-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("branch", pool("fallback", "malformed-piece"));
        fixture.pool("fallback", pool("", "fallback-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("malformed-piece", malformedPiece);
        fixture.piece("fallback-piece", fallbackPiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("malformed-object", new IrisObject(1, 1, 1));
        fixture.object("fallback-object", new IrisObject(1, 1, 1));

        assertThrows(IllegalStateException.class,
                () -> fixture.assembler(structure("start", 2), 0, 0, 0).assemble(new RNG(19L)));
    }

    @Test
    public void assemblerRejectsLimitsOutsideTheDeclaredContract() {
        Fixture fixture = new Fixture();
        IrisStructure deep = structure("start", 31);
        IrisStructure wide = structure("start", 1).setMaxSizeChunks(33);
        IrisStructure overflowing = structure("start", 1).setMaxSizeChunks(Integer.MAX_VALUE);

        assertThrows(IllegalStateException.class,
                () -> fixture.assembler(deep, 0, 0, 0).assemble(new RNG(1L)));
        assertThrows(IllegalStateException.class,
                () -> fixture.assembler(wide, 0, 0, 0).assemble(new RNG(1L)));
        assertThrows(IllegalStateException.class,
                () -> fixture.assembler(overflowing, 0, 0, 0).assemble(new RNG(1L)));
    }

    @Test
    public void branchingGeometryReturnsATypedHardCapFailure() {
        Fixture fixture = new Fixture();
        IrisJigsawConnector[] connectors = {
                connector(IrisDirection.NORTH_NEGATIVE_Z, "branch", "door", "door"),
                connector(IrisDirection.EAST_POSITIVE_X, "branch", "door", "door"),
                connector(IrisDirection.SOUTH_POSITIVE_Z, "branch", "door", "door"),
                connector(IrisDirection.WEST_NEGATIVE_X, "branch", "door", "door"),
                connector(IrisDirection.UP_POSITIVE_Y, "branch", "door", "door"),
                connector(IrisDirection.DOWN_NEGATIVE_Y, "branch", "door", "door")
        };
        IrisJigsawPiece node = piece("node-object", false, connectors);
        fixture.pool("start", pool("", "node-piece"));
        fixture.pool("branch", pool("terminal", "node-piece"));
        fixture.piece("node-piece", node);
        fixture.object("node-object", new IrisObject(1, 1, 1));

        StructureAssemblyResult result = fixture.assembler(structure("start", 10), 0, 0, 0)
                .assemble(new RNG(83L));

        assertEquals(StructureAssemblyStatus.HARD_CAP, result.status());
        assertEquals(512, result.pieces().size());
        assertFalse(result.hasOutput());
    }
}
