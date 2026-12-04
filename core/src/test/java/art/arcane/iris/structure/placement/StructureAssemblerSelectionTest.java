package art.arcane.iris.structure.placement;

import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.graph.StructureAssemblyResult;
import art.arcane.iris.structure.graph.StructureAssemblyStatus;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceEntry;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceRules;
import art.arcane.iris.structure.jigsaw.IrisJigsawPool;
import art.arcane.iris.structure.jigsaw.IrisJigsawThemeSet;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class StructureAssemblerSelectionTest extends StructureAssemblerSupport {
    @Test
    public void selectionPriorityProcessesHigherConnectorsFirstAndPreservesStableTies() {
        Fixture fixture = new Fixture();
        IrisJigsawConnector eastSource = connector(
                IrisDirection.EAST_POSITIVE_X, "east", "start", "door").setSelectionPriority(-20);
        IrisJigsawConnector westSource = connector(
                IrisDirection.WEST_NEGATIVE_X, "west", "start", "door").setSelectionPriority(-10);
        IrisJigsawPiece startPiece = piece("start-object", false, eastSource, westSource);
        IrisJigsawPiece eastPiece = piece("east-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""));
        IrisJigsawPiece westPiece = piece("west-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "", "door", ""));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("east", pool("", "east-piece"));
        fixture.pool("west", pool("", "west-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("east-piece", eastPiece);
        fixture.piece("west-piece", westPiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("east-object", new IrisObject(1, 1, 1));
        fixture.object("west-object", new IrisObject(1, 1, 1));
        IrisStructure structure = structure("start", 1);

        List<PlacedStructurePiece> prioritized = completedPieces(
                fixture.assembler(structure, 0, 0, 0), new RNG(101L));

        assertEquals(3, prioritized.size());
        assertSame(westPiece, prioritized.get(1).getPiece());
        assertSame(eastPiece, prioritized.get(2).getPiece());

        eastSource.setSelectionPriority(-10);
        List<PlacedStructurePiece> tied = completedPieces(
                fixture.assembler(structure, 0, 0, 0), new RNG(101L));

        assertSame(eastPiece, tied.get(1).getPiece());
        assertSame(westPiece, tied.get(2).getPiece());
    }

    @Test
    public void selectionPriorityChoosesHigherCandidateConnectorAndPreservesStableTies() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "target", "start", "door"));
        IrisJigsawConnector low = connector(IrisDirection.WEST_NEGATIVE_X, "", "door", "")
                .setPosition(new IrisPosition(0, 0, 0))
                .setSelectionPriority(-20);
        IrisJigsawConnector high = connector(IrisDirection.WEST_NEGATIVE_X, "", "door", "")
                .setPosition(new IrisPosition(0, 0, 2))
                .setSelectionPriority(-10);
        IrisJigsawPiece targetPiece = piece("target-object", false, low, high);
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("target", pool("", "target-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("target-piece", targetPiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("target-object", new IrisObject(1, 1, 3));
        IrisStructure structure = structure("start", 1);

        List<PlacedStructurePiece> prioritized = completedPieces(
                fixture.assembler(structure, 0, 0, 0), new RNG(103L));

        assertEquals(-1, prioritized.get(1).getZ());

        low.setSelectionPriority(-10);
        List<PlacedStructurePiece> tied = completedPieces(
                fixture.assembler(structure, 0, 0, 0), new RNG(103L));

        assertEquals(1, tied.get(1).getZ());
    }

    @Test
    public void placementPrioritySchedulesChildExpansionAfterTheCurrentPieceAndPreservesStableTies() {
        Fixture fixture = new Fixture();
        IrisJigsawConnector eastSource = connector(
                IrisDirection.EAST_POSITIVE_X, "east", "start", "door").setPlacementPriority(-20);
        IrisJigsawConnector westSource = connector(
                IrisDirection.WEST_NEGATIVE_X, "west", "start", "door").setPlacementPriority(-10);
        IrisJigsawPiece startPiece = piece("start-object", false, eastSource, westSource);
        IrisJigsawPiece eastPiece = piece("east-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""),
                connector(IrisDirection.EAST_POSITIVE_X, "east-leaf", "east", "leaf"));
        IrisJigsawPiece westPiece = piece("west-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "", "door", ""),
                connector(IrisDirection.WEST_NEGATIVE_X, "west-leaf", "west", "leaf"));
        IrisJigsawPiece eastLeaf = piece("east-leaf-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "leaf", ""));
        IrisJigsawPiece westLeaf = piece("west-leaf-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "", "leaf", ""));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("east", pool("", "east-piece"));
        fixture.pool("west", pool("", "west-piece"));
        fixture.pool("east-leaf", pool("", "east-leaf-piece"));
        fixture.pool("west-leaf", pool("", "west-leaf-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("east-piece", eastPiece);
        fixture.piece("west-piece", westPiece);
        fixture.piece("east-leaf-piece", eastLeaf);
        fixture.piece("west-leaf-piece", westLeaf);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("east-object", new IrisObject(1, 1, 1));
        fixture.object("west-object", new IrisObject(1, 1, 1));
        fixture.object("east-leaf-object", new IrisObject(1, 1, 1));
        fixture.object("west-leaf-object", new IrisObject(1, 1, 1));
        IrisStructure structure = structure("start", 2);

        List<PlacedStructurePiece> prioritized = completedPieces(
                fixture.assembler(structure, 0, 0, 0), new RNG(109L));

        assertEquals(5, prioritized.size());
        assertSame(eastPiece, prioritized.get(1).getPiece());
        assertSame(westPiece, prioritized.get(2).getPiece());
        assertSame(westLeaf, prioritized.get(3).getPiece());
        assertSame(eastLeaf, prioritized.get(4).getPiece());

        westSource.setPlacementPriority(-20);
        List<PlacedStructurePiece> tied = completedPieces(
                fixture.assembler(structure, 0, 0, 0), new RNG(109L));

        assertSame(eastLeaf, tied.get(3).getPiece());
        assertSame(westLeaf, tied.get(4).getPiece());
    }

    @Test
    public void maximumWeightsCannotOverflowRuntimeSelection() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece first = piece("first-object", false);
        IrisJigsawPiece second = piece("second-object", false);
        IrisJigsawPool start = new IrisJigsawPool();
        start.getPieces().add(new IrisJigsawPieceEntry("first-piece", Integer.MAX_VALUE));
        start.getPieces().add(new IrisJigsawPieceEntry("second-piece", Integer.MAX_VALUE));
        fixture.pool("start", start);
        fixture.piece("first-piece", first);
        fixture.piece("second-piece", second);
        fixture.object("first-object", new IrisObject(1, 1, 1));
        fixture.object("second-object", new IrisObject(1, 1, 1));

        for (long seed = 0; seed < 32; seed++) {
            List<PlacedStructurePiece> placed = completedPieces(
                    fixture.assembler(structure("start", 1), 0, 0, 0), new RNG(seed));
            assertEquals(1, placed.size());
        }
    }

    @Test
    public void oneThemeIsSelectedForTheWholeAssembly() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece first = piece("first-object", false);
        first.getThemes().add("variant-1");
        IrisJigsawPiece second = piece("second-object", false);
        second.getThemes().add("variant-2");
        fixture.pool("start", pool("", "first-piece", "second-piece"));
        fixture.piece("first-piece", first);
        fixture.piece("second-piece", second);
        fixture.object("first-object", new IrisObject(1, 1, 1));
        fixture.object("second-object", new IrisObject(1, 1, 1));
        IrisStructure structure = structure("start", 1);
        structure.getThemeSets().add(new IrisJigsawThemeSet("variant-1", 1));
        structure.getThemeSets().add(new IrisJigsawThemeSet("variant-2", 1));

        StructureAssemblyResult result = fixture.assembler(structure, 0, 0, 0)
                .assemble(firstChoiceRng());

        assertEquals(StructureAssemblyStatus.COMPLETE, result.status());
        assertEquals("variant-1", result.selectedTheme());
        assertSame(first, result.pieces().getFirst().getPiece());
    }

    @Test
    public void unmetMinimumPlacementsTakePriorityWithinTheirPool() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece start = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "branch", "start", "door"));
        IrisJigsawPiece required = piece("required-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""));
        required.setRules(new IrisJigsawPieceRules().setMinimumPlacements(1));
        IrisJigsawPiece common = piece("common-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""));
        fixture.pool("start", pool("", "start-piece"));
        IrisJigsawPool branch = new IrisJigsawPool();
        branch.getPieces().add(new IrisJigsawPieceEntry("common-piece", 100));
        branch.getPieces().add(new IrisJigsawPieceEntry("required-piece", 1));
        fixture.pool("branch", branch);
        fixture.piece("start-piece", start);
        fixture.piece("required-piece", required);
        fixture.piece("common-piece", common);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("required-object", new IrisObject(1, 1, 1));
        fixture.object("common-object", new IrisObject(1, 1, 1));

        StructureAssemblyResult result = fixture.assembler(structure("start", 2), 0, 0, 0)
                .assemble(new RNG(61L));

        assertEquals(StructureAssemblyStatus.COMPLETE, result.status());
        assertSame(required, result.pieces().get(1).getPiece());
    }

    @Test
    public void terminalPiecesNeverEnqueueTheirRemainingConnectors() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece terminal = piece("terminal-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "child", "start", "door"));
        terminal.setRules(new IrisJigsawPieceRules().setTerminal(true));
        IrisJigsawPiece child = piece("child-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""));
        fixture.pool("start", pool("", "terminal-piece"));
        fixture.pool("child", pool("", "child-piece"));
        fixture.piece("terminal-piece", terminal);
        fixture.piece("child-piece", child);
        fixture.object("terminal-object", new IrisObject(1, 1, 1));
        fixture.object("child-object", new IrisObject(1, 1, 1));

        StructureAssemblyResult result = fixture.assembler(structure("start", 2), 0, 0, 0)
                .assemble(new RNG(67L));

        assertEquals(StructureAssemblyStatus.COMPLETE, result.status());
        assertEquals(1, result.pieces().size());
    }
}
