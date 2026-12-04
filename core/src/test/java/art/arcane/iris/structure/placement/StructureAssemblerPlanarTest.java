package art.arcane.iris.structure.placement;

import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.jigsaw.IrisJigsawConnector;
import art.arcane.iris.structure.jigsaw.IrisJigsawMode;
import art.arcane.iris.structure.jigsaw.IrisJigsawPiece;
import art.arcane.iris.structure.jigsaw.IrisJigsawPieceRules;
import art.arcane.iris.structure.jigsaw.JigsawJoint;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class StructureAssemblerPlanarTest extends StructureAssemblerSupport {
    @Test
    public void planarCanonicalSocketsPlaceEveryNeighborOnTheExactCellGrid() {
        Fixture fixture = new Fixture();
        IrisJigsawConnector northSource = connector(
                IrisDirection.NORTH_NEGATIVE_Z, "north", "start", "door")
                .setPosition(new IrisPosition(8, 4, 0));
        IrisJigsawConnector eastSource = connector(
                IrisDirection.EAST_POSITIVE_X, "east", "start", "door")
                .setPosition(new IrisPosition(15, 4, 8));
        IrisJigsawConnector southSource = connector(
                IrisDirection.SOUTH_POSITIVE_Z, "south", "start", "door")
                .setPosition(new IrisPosition(8, 4, 15));
        IrisJigsawConnector westSource = connector(
                IrisDirection.WEST_NEGATIVE_X, "west", "start", "door")
                .setPosition(new IrisPosition(0, 4, 8));
        IrisJigsawPiece startPiece = piece(
                "start-object", false, northSource, eastSource, southSource, westSource);
        IrisJigsawPiece northPiece = piece("north-object", false,
                connector(IrisDirection.SOUTH_POSITIVE_Z, "", "door", "")
                        .setPosition(new IrisPosition(8, 4, 15)));
        IrisJigsawPiece eastPiece = piece("east-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "", "door", "")
                        .setPosition(new IrisPosition(0, 4, 8)));
        IrisJigsawPiece southPiece = piece("south-object", false,
                connector(IrisDirection.NORTH_NEGATIVE_Z, "", "door", "")
                        .setPosition(new IrisPosition(8, 4, 0)));
        IrisJigsawPiece westPiece = piece("west-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "", "door", "")
                        .setPosition(new IrisPosition(15, 4, 8)));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("north", pool("", "north-piece"));
        fixture.pool("east", pool("", "east-piece"));
        fixture.pool("south", pool("", "south-piece"));
        fixture.pool("west", pool("", "west-piece"));
        fixture.piece("start-piece", startPiece);
        fixture.piece("north-piece", northPiece);
        fixture.piece("east-piece", eastPiece);
        fixture.piece("south-piece", southPiece);
        fixture.piece("west-piece", westPiece);
        fixture.object("start-object", new IrisObject(16, 8, 16));
        fixture.object("north-object", new IrisObject(16, 8, 16));
        fixture.object("east-object", new IrisObject(16, 8, 16));
        fixture.object("south-object", new IrisObject(16, 8, 16));
        fixture.object("west-object", new IrisObject(16, 8, 16));
        IrisStructure structure = structure("start", 1)
                .setMode(IrisJigsawMode.PLANAR_JIGSAW)
                .setCellSize(new IrisPosition(16, 8, 16));

        List<PlacedStructurePiece> placed = completedPieces(
                fixture.assembler(structure, 32, 64, -48), new RNG(127L));
        PlacedStructurePiece start = requirePlacedPiece(placed, startPiece);
        PlacedStructurePiece north = requirePlacedPiece(placed, northPiece);
        PlacedStructurePiece east = requirePlacedPiece(placed, eastPiece);
        PlacedStructurePiece south = requirePlacedPiece(placed, southPiece);
        PlacedStructurePiece west = requirePlacedPiece(placed, westPiece);

        assertEquals(5, placed.size());
        assertEquals(32, north.getX());
        assertEquals(64, north.getY());
        assertEquals(-64, north.getZ());
        assertEquals(48, east.getX());
        assertEquals(64, east.getY());
        assertEquals(-48, east.getZ());
        assertEquals(32, south.getX());
        assertEquals(64, south.getY());
        assertEquals(-32, south.getZ());
        assertEquals(16, west.getX());
        assertEquals(64, west.getY());
        assertEquals(-48, west.getZ());
        assertEquals(north.getMaxZ() + 1, start.getMinZ());
        assertEquals(start.getMaxX() + 1, east.getMinX());
        assertEquals(start.getMaxZ() + 1, south.getMinZ());
        assertEquals(west.getMaxX() + 1, start.getMinX());
    }

    @Test
    public void planarJunctionPlacesAPieceOpenTowardEveryOccupiedNeighbor() {
        Fixture fixture = planarJunctionFixture("straight-piece", "corner-piece");
        IrisJigsawPiece corner = planarPiece(true,
                IrisDirection.NORTH_NEGATIVE_Z, IrisDirection.EAST_POSITIVE_X);
        fixture.piece("straight-piece", planarPiece(true,
                IrisDirection.NORTH_NEGATIVE_Z, IrisDirection.SOUTH_POSITIVE_Z));
        fixture.piece("corner-piece", corner);
        StructureAssembler assembler = fixture.assembler(planarJunctionStructure(), 0, 64, 0);

        for (long seed = 0; seed < 32; seed++) {
            List<PlacedStructurePiece> placed = completedPieces(assembler, new RNG(seed));
            PlacedStructurePiece junction = placed.get(3);

            assertEquals(4, placed.size());
            assertSame("seed " + seed, corner, junction.getPiece());
            assertEquals("seed " + seed,
                    Set.of(IrisDirection.WEST_NEGATIVE_X, IrisDirection.SOUTH_POSITIVE_Z),
                    worldFacings(junction));
        }
    }

    @Test
    public void planarJunctionWithoutAFittingPieceKeepsTheAttachmentOnlyPlacementInsteadOfFailing() {
        Fixture fixture = planarJunctionFixture("straight-piece");
        IrisJigsawPiece straight = planarPiece(true,
                IrisDirection.NORTH_NEGATIVE_Z, IrisDirection.SOUTH_POSITIVE_Z);
        fixture.piece("straight-piece", straight);
        StructureAssembler assembler = fixture.assembler(planarJunctionStructure(), 0, 64, 0);

        for (long seed = 0; seed < 8; seed++) {
            List<PlacedStructurePiece> placed = completedPieces(assembler, new RNG(seed));

            assertEquals(4, placed.size());
            assertSame(straight, placed.get(3).getPiece());
            assertEquals(Set.of(IrisDirection.WEST_NEGATIVE_X, IrisDirection.EAST_POSITIVE_X),
                    worldFacings(placed.get(3)));
        }
    }

    @Test
    public void planarEvenRectangleQuarterTurnsKeepBoundsAndSocketsOnOneGrid() {
        for (int quarterTurn = 0; quarterTurn < 4; quarterTurn++) {
            Fixture fixture = new Fixture();
            IrisJigsawConnector source = connector(
                    IrisDirection.NORTH_NEGATIVE_Z, "target", "start", "door")
                    .setPosition(new IrisPosition(2, 1, 0))
                    .setJoint(JigsawJoint.ALIGNED);
            IrisJigsawConnector target = connector(
                    IrisDirection.SOUTH_POSITIVE_Z, "", "door", "unused")
                    .setPosition(new IrisPosition(2, 1, 5))
                    .setJoint(JigsawJoint.ALIGNED);
            IrisJigsawPiece startPiece = piece("start-object", true, source);
            IrisJigsawPiece targetPiece = piece("target-object", true, target);
            fixture.pool("start", pool("", "start-piece"));
            fixture.pool("target", pool("", "target-piece"));
            fixture.piece("start-piece", startPiece);
            fixture.piece("target-piece", targetPiece);
            fixture.object("start-object", new IrisObject(4, 2, 6));
            fixture.object("target-object", new IrisObject(4, 2, 6));
            IrisStructure structure = structure("start", 1)
                    .setMode(IrisJigsawMode.PLANAR_JIGSAW)
                    .setCellSize(new IrisPosition(4, 2, 6));

            List<PlacedStructurePiece> pieces = completedPieces(
                    fixture.assembler(structure, 10, 20, 30), rotationIndex(quarterTurn));
            PlacedStructurePiece start = requirePlacedPiece(pieces, startPiece);
            PlacedStructurePiece neighbor = requirePlacedPiece(pieces, targetPiece);

            switch (quarterTurn) {
                case 0 -> {
                    assertBounds(start, 8, 19, 27, 11, 20, 32);
                    assertEquals(start.getMinZ(), neighbor.getMaxZ() + 1);
                    assertEquals(10, start.getX());
                    assertEquals(30, start.getZ());
                }
                case 1 -> {
                    assertBounds(start, 7, 19, 28, 12, 20, 31);
                    assertEquals(start.getMinX(), neighbor.getMaxX() + 1);
                    assertEquals(10, start.getX());
                    assertEquals(29, start.getZ());
                }
                case 2 -> {
                    assertBounds(start, 8, 19, 27, 11, 20, 32);
                    assertEquals(start.getMaxZ() + 1, neighbor.getMinZ());
                    assertEquals(9, start.getX());
                    assertEquals(29, start.getZ());
                }
                case 3 -> {
                    assertBounds(start, 7, 19, 28, 12, 20, 31);
                    assertEquals(start.getMaxX() + 1, neighbor.getMinX());
                    assertEquals(9, start.getX());
                    assertEquals(30, start.getZ());
                }
                default -> throw new AssertionError("Unexpected planar quarter turn");
            }
        }
    }

    @Test
    public void compatibleOpenConnectorsCloseAgainstAnAlreadyPlacedNeighbor() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece start = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "east", "start-east", "door"),
                connector(IrisDirection.SOUTH_POSITIVE_Z, "south", "start-south", "door"));
        IrisJigsawPiece east = piece("east-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "terminal", "door", "unused"),
                connector(IrisDirection.SOUTH_POSITIVE_Z, "diagonal", "east-south", "door"));
        IrisJigsawPiece south = piece("south-object", false,
                connector(IrisDirection.NORTH_NEGATIVE_Z, "terminal", "door", "unused"),
                connector(IrisDirection.EAST_POSITIVE_X, "diagonal", "south-east", "door"));
        IrisJigsawPiece diagonal = piece("diagonal-object", false,
                connector(IrisDirection.NORTH_NEGATIVE_Z, "loop", "door", "unused"),
                connector(IrisDirection.WEST_NEGATIVE_X, "loop", "door", "unused"));
        IrisJigsawPiece cap = piece("cap-object", true,
                connector(IrisDirection.WEST_NEGATIVE_X, "terminal", "door", "unused"),
                connector(IrisDirection.WEST_NEGATIVE_X, "terminal", "unused", "unused"));
        cap.setRules(new IrisJigsawPieceRules().setTerminal(true));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("east", pool("caps", "east-piece"));
        fixture.pool("south", pool("caps", "south-piece"));
        fixture.pool("diagonal", pool("caps", "diagonal-piece"));
        fixture.pool("loop", pool("caps"));
        fixture.pool("caps", pool("", "cap-piece"));
        fixture.piece("start-piece", start);
        fixture.piece("east-piece", east);
        fixture.piece("south-piece", south);
        fixture.piece("diagonal-piece", diagonal);
        fixture.piece("cap-piece", cap);
        fixture.object("start-object", new IrisObject(1, 1, 1));
        fixture.object("east-object", new IrisObject(1, 1, 1));
        fixture.object("south-object", new IrisObject(1, 1, 1));
        fixture.object("diagonal-object", new IrisObject(1, 1, 1));
        fixture.object("cap-object", new IrisObject(1, 1, 1));
        IrisStructure structure = structure("start", 2).setRequireCaps(true);

        List<PlacedStructurePiece> placed = completedPieces(
                fixture.assembler(structure, 0, 0, 0), firstChoiceRng());

        assertEquals(4, placed.size());
        assertFalse(placed.stream().anyMatch(piece -> piece.getPiece() == cap));
    }

    @Test
    public void planarRequiredCapsRejectASecondOpenReservationForTheSameEmptyCell() {
        Fixture fixture = new Fixture();
        IrisJigsawPiece start = piece("start-object", false,
                connector(IrisDirection.EAST_POSITIVE_X, "east", "start-east", "door")
                        .setPosition(new IrisPosition(2, 0, 1)),
                connector(IrisDirection.SOUTH_POSITIVE_Z, "south", "start-south", "door")
                        .setPosition(new IrisPosition(1, 0, 2)));
        IrisJigsawPiece east = piece("east-object", false,
                connector(IrisDirection.WEST_NEGATIVE_X, "terminal", "door", "unused")
                        .setPosition(new IrisPosition(0, 0, 1)),
                connector(IrisDirection.SOUTH_POSITIVE_Z, "grow", "east-south", "door")
                        .setPosition(new IrisPosition(1, 0, 2)));
        IrisJigsawPiece conflicting = piece("conflicting-object", false,
                connector(IrisDirection.NORTH_NEGATIVE_Z, "terminal", "door", "unused")
                        .setPosition(new IrisPosition(1, 0, 0)),
                connector(IrisDirection.EAST_POSITIVE_X, "grow", "south-east", "door")
                        .setPosition(new IrisPosition(2, 0, 1)));
        IrisJigsawPiece compatible = piece("compatible-object", false,
                connector(IrisDirection.NORTH_NEGATIVE_Z, "terminal", "door", "unused")
                        .setPosition(new IrisPosition(1, 0, 0)));
        IrisJigsawPiece cap = piece("cap-object", true,
                connector(IrisDirection.NORTH_NEGATIVE_Z, "terminal", "door", "unused")
                        .setPosition(new IrisPosition(1, 0, 0)));
        cap.setRules(new IrisJigsawPieceRules().setTerminal(true));
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("east", pool("caps", "east-piece"));
        fixture.pool("south", pool("caps", "conflicting-piece", "compatible-piece"));
        fixture.pool("grow", pool("caps"));
        fixture.pool("caps", pool("", "cap-piece"));
        fixture.piece("start-piece", start);
        fixture.piece("east-piece", east);
        fixture.piece("conflicting-piece", conflicting);
        fixture.piece("compatible-piece", compatible);
        fixture.piece("cap-piece", cap);
        fixture.object("start-object", new IrisObject(3, 1, 3));
        fixture.object("east-object", new IrisObject(3, 1, 3));
        fixture.object("conflicting-object", new IrisObject(3, 1, 3));
        fixture.object("compatible-object", new IrisObject(3, 1, 3));
        fixture.object("cap-object", new IrisObject(3, 1, 3));
        IrisStructure structure = structure("start", 2)
                .setMode(IrisJigsawMode.PLANAR_JIGSAW)
                .setCellSize(new IrisPosition(3, 1, 3))
                .setRequireCaps(true);

        List<PlacedStructurePiece> placed = completedPieces(
                fixture.assembler(structure, 0, 0, 0), firstChoiceRng());

        assertEquals(4, placed.size());
        assertFalse(placed.stream().anyMatch(piece -> piece.getPiece() == conflicting));
        assertTrue(placed.stream().anyMatch(piece -> piece.getPiece() == compatible));
        assertTrue(placed.stream().anyMatch(piece -> piece.getPiece() == cap));
    }

    private static Fixture planarJunctionFixture(String... junctionPieces) {
        Fixture fixture = new Fixture();
        fixture.pool("start", pool("", "start-piece"));
        fixture.pool("north", pool("", "north-elbow"));
        fixture.pool("east", pool("", "east-elbow"));
        fixture.pool("junction", pool("", junctionPieces));
        fixture.piece("start-piece", piece("cell-object", false,
                planarConnector(IrisDirection.NORTH_NEGATIVE_Z, "north"),
                planarConnector(IrisDirection.EAST_POSITIVE_X, "east")));
        fixture.piece("north-elbow", piece("cell-object", false,
                planarConnector(IrisDirection.SOUTH_POSITIVE_Z, ""),
                planarConnector(IrisDirection.EAST_POSITIVE_X, "junction")));
        fixture.piece("east-elbow", piece("cell-object", false,
                planarConnector(IrisDirection.WEST_NEGATIVE_X, ""),
                planarConnector(IrisDirection.NORTH_NEGATIVE_Z, "")));
        fixture.object("cell-object", new IrisObject(3, 1, 3));
        return fixture;
    }

    private static IrisJigsawPiece planarPiece(boolean rotatable, IrisDirection... directions) {
        IrisJigsawPiece piece = new IrisJigsawPiece().setObject("cell-object").setRotatable(rotatable);
        for (IrisDirection direction : directions) {
            piece.getConnectors().add(planarConnector(direction, ""));
        }
        return piece;
    }

    private static IrisJigsawConnector planarConnector(IrisDirection direction, String pool) {
        return connector(direction, pool, "door", "door")
                .setPosition(IrisJigsawConnector.canonicalPlanarPosition(new IrisPosition(3, 1, 3), direction))
                .setJoint(JigsawJoint.ALIGNED);
    }

    private static IrisStructure planarJunctionStructure() {
        return structure("start", 3)
                .setMode(IrisJigsawMode.PLANAR_JIGSAW)
                .setCellSize(new IrisPosition(3, 1, 3));
    }

    private static Set<IrisDirection> worldFacings(PlacedStructurePiece piece) {
        Set<IrisDirection> facings = EnumSet.noneOf(IrisDirection.class);
        for (IrisJigsawConnector connector : piece.getPiece().getConnectors()) {
            facings.add(piece.getRotation().rotate(connector.getDirection()));
        }
        return facings;
    }
}
