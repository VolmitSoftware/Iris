/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.testsupport.PlainBlocks;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PieceOutlineTest {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    /** Two huts at opposite corners of an otherwise empty box, and a beam high over the land. */
    static IrisObject farHuts() {
        IrisObject object = new IrisObject(61, 9, 61);
        fill(object, -28, 0, -28, -24, 3, -24);
        fill(object, 22, 0, 20, 26, 3, 24);
        fill(object, -23, 8, -26, 28, 8, -26);
        return object;
    }

    private static void fill(IrisObject object, int minX, int minLayer, int minZ, int maxX, int maxLayer, int maxZ) {
        for (int x = minX; x <= maxX; x++) {
            for (int layer = minLayer; layer <= maxLayer; layer++) {
                for (int z = minZ; z <= maxZ; z++) {
                    object.getBlocks().put(new IrisBlockVector(x, layer - object.getH() / 2, z), PlainBlocks.of("minecraft:stone"));
                }
            }
        }
    }

    @Test
    public void onlyWhatStandsOnTheGroundNeedsItLevel() {
        for (BlockFace front : SIDES) {
            PlannedPiece piece = piece(farHuts(), front, 0);
            PlacedStructurePiece stands = PieceBaker.place(farHuts(), piece);
            LongOpenHashSet standing = new LongOpenHashSet();
            LongOpenHashSet hanging = new LongOpenHashSet();
            stands.forEachBlock((x, y, z) -> (y <= 4 ? standing : hanging).add(GroundWorks.key(x, z)));

            PieceOutline outline = PieceOutline.of(stands, piece.plot());

            assertEquals(front.name(), standing, outline.covered());
            assertTrue(front.name(), outline.level().containsAll(standing));
            outline.level().forEach((long column) -> assertTrue(front + " far from both huts", distance(column, standing) <= 2));
            assertTrue(front + " " + outline.level().size(), outline.level().size() < 2 * 9 * 9);
            assertFalse(front + " under the beam", outline.passing().isEmpty());
            outline.passing().forEach((column, range) -> {
                assertTrue(front.name(), hanging.contains(column));
                assertEquals("a beam in the ninth layer", 8, range.highest());
            });
        }
    }

    @Test
    public void whatLiesDeepLeavesTheLandOverItAlone() {
        IrisObject vault = new IrisObject(21, 9, 21);
        fill(vault, -10, 0, -10, 10, 2, 10);
        fill(vault, 0, 3, 0, 0, 8, 0);
        PlannedPiece piece = piece(vault, BlockFace.SOUTH, 8);

        PieceOutline outline = PieceOutline.of(PieceBaker.place(vault, piece), piece.plot());

        assertEquals("the shaft and a few columns around it", 21, outline.level().size());
        assertEquals("the vault ends five layers down", -4, outline.passing().get(GroundWorks.key(-10, 10)).lowest());
    }

    @Test
    public void theWayToTheEntranceIsLevel() {
        for (BlockFace front : SIDES) {
            IrisObject hut = new IrisObject(3, 4, 3);
            fill(hut, -1, 0, -1, 1, 3, 1);
            hut.setDetails(new ObjectDetails(new IrisBlockVector(0, -2, 0), Map.of(), List.of(),
                    List.of(new ObjectAnchor(ObjectAnchor.ENTRANCE, new IrisBlockVector(0, -2, 1), BlockFace.SOUTH)), false));
            LayoutBounds plot = new PieceSize(21, 21, 4, 0).footprint(0, 0, front);
            PlannedPiece piece = new PlannedPiece("hut", 0, 1, 0, front, ProceduralInputs.NONE, 1, plot);

            PieceOutline outline = PieceOutline.of(PieceBaker.place(hut, piece), plot);

            for (int ahead = -8; ahead <= 0; ahead++) {
                long column = GroundWorks.key(piece.columnX(ahead, 0), piece.columnZ(ahead, 0));
                assertTrue(front + " " + ahead, outline.level().contains(column));
                assertEquals(front + " grass before the doorway at " + ahead, ahead <= -7, outline.covered().contains(column));
            }
            assertFalse(front.name(), outline.level().contains(GroundWorks.key(piece.columnX(-18, 0), piece.columnZ(-18, 0))));
        }
    }

    /** Around what stands there the land may slope up to it. */
    @Test
    public void aFootingLeavesOutTheMarginButNotTheWayIn() {
        IrisObject hut = new IrisObject(5, 4, 5);
        fill(hut, -2, 0, -2, 2, 3, 2);
        hut.setDetails(new ObjectDetails(new IrisBlockVector(0, -2, 0), Map.of(), List.of(),
                List.of(new ObjectAnchor(ObjectAnchor.ENTRANCE, new IrisBlockVector(0, -2, 2), BlockFace.SOUTH)), false));
        LayoutBounds plot = new PieceSize(15, 15, 4, 0).footprint(0, 0, BlockFace.SOUTH);
        PieceOutline outline = PieceOutline.of(PieceBaker.place(hut, new PlannedPiece("hut", 0, 1, 0, BlockFace.SOUTH, ProceduralInputs.NONE, 1, plot)), plot);

        LongLinkedOpenHashSet footing = outline.footing();

        assertTrue(footing.containsAll(outline.covered()));
        assertTrue("beside the wall", outline.level().contains(GroundWorks.key(4, 0)));
        assertFalse("beside the wall", footing.contains(GroundWorks.key(4, 0)));
        for (int z = 3; z <= 7; z++) {
            assertTrue("before the door at " + z, footing.contains(GroundWorks.key(0, z)));
        }
    }

    @Test
    public void aCourtyardBelongsToTheFooting() {
        IrisObject ring = new IrisObject(5, 3, 5);
        fill(ring, -2, 0, -2, 2, 2, -2);
        fill(ring, -2, 0, 2, 2, 2, 2);
        fill(ring, -2, 0, -2, -2, 2, 2);
        fill(ring, 2, 0, -2, 2, 2, 2);
        PlannedPiece piece = piece(ring, BlockFace.SOUTH, 0);

        LongLinkedOpenHashSet footing = PieceOutline.of(PieceBaker.place(ring, piece), piece.plot().grown(4)).footing();

        assertTrue("inside", footing.contains(GroundWorks.key(0, 0)));
        assertFalse("outside", footing.contains(GroundWorks.key(4, 0)));
    }

    private static PlannedPiece piece(IrisObject object, BlockFace front, int sink) {
        LayoutBounds plot = new PieceSize(object.getW(), object.getD(), object.getH(), 0).footprint(0, 0, front);
        return new PlannedPiece("piece", 0, 1 - sink, 0, front, ProceduralInputs.NONE, 1, plot);
    }

    private static int distance(long column, LongOpenHashSet others) {
        return others.longStream().mapToInt(other -> Math.max(Math.abs(GroundWorks.x(other) - GroundWorks.x(column)),
                Math.abs(GroundWorks.z(other) - GroundWorks.z(column)))).min().orElse(Integer.MAX_VALUE);
    }
}
