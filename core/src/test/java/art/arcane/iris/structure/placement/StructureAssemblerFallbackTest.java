package art.arcane.iris.structure.placement;

import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.structure.graph.StructureAssemblyResult;
import art.arcane.iris.structure.graph.StructureAssemblyStatus;
import art.arcane.iris.structure.jigsaw.IrisJigsawBranchFailurePolicy;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceEntry;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceRules;
import art.arcane.iris.structure.jigsaw.IrisJigsawPool;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class StructureAssemblerFallbackTest extends StructureAssemblerSupport {
    @Test
    public void fallbackCandidatesAreTriedAfterPrimaryCandidatesFail() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "branch", "start", "door"));
        IrisJigsawPiece incompatiblePiece = piece("incompatible-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "wrong", ""));
        IrisJigsawPiece fallbackPiece = piece("fallback-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("branch", pool("fallback", "incompatible-piece"));
        fixture.pool("fallback", pool("", "fallback-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("incompatible-piece", incompatiblePiece);
        fixture.piece("fallback-piece", fallbackPiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("incompatible-object", new IrisObject(1, 1, 1));
        fixture.object("fallback-object", new IrisObject(1, 1, 1));

        List<PlacedStructurePiece> placed = completedPieces(
                fixture.assembler(structure("start", 2), 0, 0, 0), new RNG(29L));

        assertEquals(2, placed.size());
        assertSame(fallbackPiece, placed.get(1).getPiece());

        List<PlacedStructurePiece> vanillaPolicyPlaced = completedPieces(
                fixture.assembler(structure("start", 2)
                        .setBranchFailurePolicy(IrisJigsawBranchFailurePolicy.TERMINATE_BRANCH),
                        0, 0, 0), new RNG(29L));

        assertEquals(2, vanillaPolicyPlaced.size());
        assertSame(fallbackPiece, vanillaPolicyPlaced.get(1).getPiece());
    }

    @Test
    public void branchTerminationPolicyEndsOnlyAnUnmatchedOptionalBranch() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "target", "start", "door"),
                connector(IrisDirection.SOUTH_POSITIVE_Z, "sibling", "start", "hall"));
        IrisJigsawPiece incompatiblePiece = piece("incompatible-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "wrong", ""));
        IrisJigsawPiece siblingPiece = piece("sibling-object", false,
                connector(IrisDirection.NORTH_NEGATIVE_Z, "", "hall", ""));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("target", pool("", "incompatible-piece"));
        fixture.pool("sibling", pool("", "sibling-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("incompatible-piece", incompatiblePiece);
        fixture.piece("sibling-piece", siblingPiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("incompatible-object", new IrisObject(1, 1, 1));
        fixture.object("sibling-object", new IrisObject(1, 1, 1));

        StructureAssemblyResult strict = fixture.assembler(
                structure("start", 2), 0, 0, 0).assemble(new RNG(17L));
        StructureAssemblyResult terminating = fixture.assembler(
                structure("start", 2)
                        .setBranchFailurePolicy(IrisJigsawBranchFailurePolicy.TERMINATE_BRANCH),
                0, 0, 0).assemble(new RNG(17L));

        assertEquals(StructureAssemblyStatus.FAILED_UNCAPPED, strict.status());
        assertEquals(StructureAssemblyStatus.COMPLETE, terminating.status());
        assertEquals(2, terminating.pieces().size());
        assertSame(startPiece, terminating.pieces().getFirst().getPiece());
        assertSame(siblingPiece, terminating.pieces().get(1).getPiece());
    }

    @Test
    public void requiredFallbackOverridesBranchTerminationPolicy() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "target", "start", "door"));
        IrisJigsawPiece capPiece = piece("cap-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", "unused"));
        capPiece.setRules(new IrisJigsawPieceRules().setTerminal(true));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("target", pool("caps"));
        fixture.pool("caps", pool("", "cap-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("cap-piece", capPiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("cap-object", new IrisObject(64, 1, 1));
        IrisStructure structure = structure("start", 2)
                .setMaxSizeChunks(1)
                .setBranchFailurePolicy(IrisJigsawBranchFailurePolicy.TERMINATE_BRANCH);

        StructureAssemblyResult structureRequired = fixture.assembler(
                structure.setRequireCaps(true), 0, 0, 0).assemble(new RNG(19L));
        structure.setRequireCaps(false);
        fixture.pool("target", pool("caps").setMandatoryFallback(true));
        StructureAssemblyResult poolRequired = fixture.assembler(
                structure, 0, 0, 0).assemble(new RNG(19L));

        assertEquals(StructureAssemblyStatus.FAILED_UNCAPPED, structureRequired.status());
        assertEquals(StructureAssemblyStatus.FAILED_UNCAPPED, poolRequired.status());
    }

    @Test
    public void explicitEmptyAndEmptyPrimaryPoolsCutOffDirectFallback() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "target", "start", "door"));
        IrisJigsawPiece fallbackPiece = piece("fallback-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""));
        IrisJigsawPool explicitEmpty = pool("fallback");
        explicitEmpty.getPieces().add(new IrisJigsawPieceEntry().setEmpty(true).setWeight(1));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("target", explicitEmpty);
        fixture.pool("fallback", pool("", "fallback-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("fallback-piece", fallbackPiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("fallback-object", new IrisObject(1, 1, 1));
        IrisStructure structure = structure("start", 2)
                .setBranchFailurePolicy(IrisJigsawBranchFailurePolicy.TERMINATE_BRANCH);

        StructureAssemblyResult explicit = fixture.assembler(
                structure, 0, 0, 0).assemble(firstChoiceRng());
        fixture.pool("target", pool("fallback"));
        StructureAssemblyResult zeroEntry = fixture.assembler(
                structure, 0, 0, 0).assemble(firstChoiceRng());

        assertEquals(StructureAssemblyStatus.COMPLETE, explicit.status());
        assertEquals(1, explicit.pieces().size());
        assertEquals(StructureAssemblyStatus.COMPLETE, zeroEntry.status());
        assertEquals(1, zeroEntry.pieces().size());
    }

    @Test
    public void fallbackAtMaximumDepthDoesNotExpandAgain() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "branch", "start", "door"));
        IrisJigsawPiece branchPiece = piece("branch-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""),
                connector(IrisDirection.EAST_POSITIVE_X, "terminal", "branch", "door"));
        IrisJigsawPiece primaryTerminal = piece("primary-terminal-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""));
        IrisJigsawPiece fallbackTerminal = piece("fallback-terminal-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""),
                connector(IrisDirection.EAST_POSITIVE_X, "terminal", "terminal", "door"));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("branch", pool("", "branch-piece"));
        fixture.pool("terminal", pool("terminal-fallback", "primary-terminal-piece"));
        fixture.pool("terminal-fallback", pool("", "fallback-terminal-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("branch-piece", branchPiece);
        fixture.piece("primary-terminal-piece", primaryTerminal);
        fixture.piece("fallback-terminal-piece", fallbackTerminal);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("branch-object", new IrisObject(1, 1, 1));
        fixture.object("primary-terminal-object", new IrisObject(1, 1, 1));
        fixture.object("fallback-terminal-object", new IrisObject(1, 1, 1));
        IrisStructure structure = structure("start", 1);
        structure.setMaxSizeChunks(1);

        List<PlacedStructurePiece> placed = completedPieces(
                fixture.assembler(structure, 0, 0, 0), new RNG(41L));

        assertEquals(3, placed.size());
        assertSame(branchPiece, placed.get(1).getPiece());
        assertSame(fallbackTerminal, placed.get(2).getPiece());
    }

    @Test
    public void fallbackOfFallbackIsNotSelected() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "branch", "start", "door"));
        IrisJigsawPiece incompatiblePiece = piece("incompatible-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "wrong", ""));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("branch", pool("terminators", "incompatible-piece"));
        fixture.pool("terminators", pool("empty", "incompatible-piece"));
        fixture.pool("empty", pool(""));
        fixture.piece("start-piece", startPiece);
        fixture.piece("incompatible-piece", incompatiblePiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("incompatible-object", new IrisObject(1, 1, 1));

        assertEquals(StructureAssemblyStatus.FAILED_UNCAPPED,
                fixture.assembler(structure("start", 2), 0, 0, 0)
                        .assemble(new RNG(31L)).status());
    }

    @Test
    public void emptyPoolChoiceTerminatesTheBranchWithoutPlacingAir() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece startPiece = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "terminal", "start", "door"));
        fixture.pool("start", pool("", "start-piece"));
        IrisJigsawPool terminal = new IrisJigsawPool();
        terminal.getPieces().add(new IrisJigsawPieceEntry().setEmpty(true).setWeight(1));
        fixture.pool("terminal", terminal);
        fixture.piece("start-piece", startPiece);
        fixture.object("start-object", new IrisObject(1, 1, 1));

        List<PlacedStructurePiece> placed = completedPieces(
                fixture.assembler(structure("start", 2), 0, 0, 0), new RNG(7L));

        assertEquals(1, placed.size());
        assertSame(startPiece, placed.getFirst().getPiece());
    }

    @Test
    public void emptyStartChoiceProducesAnIntentionalEmptyAssembly() {
        Fixture fixture = new Fixture();
        IrisJigsawPool start = new IrisJigsawPool();
        start.getPieces().add(new IrisJigsawPieceEntry().setEmpty(true).setWeight(1));
        fixture.pool("start", start);

        StructureAssemblyResult result = fixture.assembler(structure("start", 1), 0, 0, 0)
                .assemble(new RNG(9L));

        assertEquals(StructureAssemblyStatus.INTENTIONAL_EMPTY, result.status());
        assertTrue(result.pieces().isEmpty());
    }

    @Test
    public void requiredCapsResolveThroughACompatibleTerminalFallback() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece start = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "branch", "start", "door"));
        IrisJigsawPiece incompatible = piece("incompatible-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "wrong", ""));
        IrisJigsawPiece cap = piece("cap-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", ""));
        cap.setRules(new IrisJigsawPieceRules().setTerminal(true));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("branch", pool("caps", "incompatible-piece"));
        fixture.pool("caps", pool("", "cap-piece"));
        fixture.piece("start-piece", start);
        fixture.piece("incompatible-piece", incompatible);
        fixture.piece("cap-piece", cap);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("incompatible-object", new IrisObject(1, 1, 1));
        fixture.object("cap-object", new IrisObject(1, 1, 1));
        IrisStructure structure = structure("start", 2).setRequireCaps(true);

        StructureAssemblyResult result = fixture.assembler(structure, 0, 0, 0)
                .assemble(new RNG(71L));

        assertEquals(StructureAssemblyStatus.COMPLETE, result.status());
        assertEquals(2, result.pieces().size());
        assertSame(cap, result.pieces().get(1).getPiece());
    }

    @Test
    public void startChanceCanIntentionallyProduceNoStructure() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece start = piece("start-object", false);
        IrisJigsawPool startPool = pool("", "start-piece");
        startPool.getPieces().getFirst().setChance(0D);
        fixture.pool("start", startPool);
        fixture.piece("start-piece", start);
        fixture.object("start-object", new IrisObject(1, 1, 1));

        StructureAssemblyResult result = fixture.assembler(structure("start", 1), 0, 0, 0)
                .assemble(new RNG(73L));

        assertEquals(StructureAssemblyStatus.INTENTIONAL_EMPTY, result.status());
        assertTrue(result.pieces().isEmpty());
    }
}
