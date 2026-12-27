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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.testsupport.MockPackData;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

public class PieceDoorTest {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};
    private static final int[][] SIZES = {{5, 4, 7}, {4, 5, 6}, {6, 3, 5}, {5, 4, 4}};

    @Before
    public void bindBlocks() {
        new GameLikeBlocks().bind();
    }

    @After
    public void unbindBlocks() {
        IrisPlatforms.unbind();
    }

    @Test
    public void aDoorTurnsWithTheBlocksItIsMadeOf() {
        for (int[] size : SIZES) {
            for (IrisObjectDoor written : List.of(
                    door(DoorSide.SOUTH, 1, 1, size[2] - 1, 2, 2), door(DoorSide.NORTH, 2, 0, 0, 2, 3),
                    door(DoorSide.EAST, size[0] - 1, 1, 1, 3, 2), door(DoorSide.WEST, 0, 1, 2, 1, 2), door(DoorSide.SOUTH, 2, 1, size[2] - 2, 1, 2))) {
                IrisObject object = objectWithOnly(size, written);
                for (BlockFace front : SIDES) {
                    PieceSize room = new PieceSize(size[0], size[2], size[1], 0);
                    PlannedPiece piece = new PlannedPiece("hut", 100, 71, -40, front, ProceduralInputs.NONE, 1, room.footprint(100, -40, front));
                    PieceDoor turned = PieceDoor.of(written, room).turned(front);

                    assertEquals(front + " " + written, blocks(object, piece), blocks(turned, piece));
                    assertEquals(written.getSide().face().turned(front.quartersFrom(BlockFace.SOUTH)), turned.side());
                    assertEquals(written.getWidth(), turned.width());
                }
            }
        }
    }

    @Test
    public void aDoorLiesBehindTheWallOnItsOwnSide() {
        PieceSize room = new PieceSize(5, 8, 4, 0);
        PieceDoor flush = PieceDoor.of(door(DoorSide.EAST, 4, 1, 2, 1, 2), room);
        PieceDoor recessed = PieceDoor.of(door(DoorSide.SOUTH, 2, 1, 5, 1, 2), room);
        for (BlockFace front : SIDES) {
            LayoutBounds plot = room.footprint(0, 0, front);
            assertEquals(front.toString(), 0, flush.turned(front).recess(plot));
            assertEquals(front.toString(), 2, recessed.turned(front).recess(plot));
        }
    }

    @Test
    public void doorsMatchByKindAndSize() {
        PieceSize room = new PieceSize(9, 9, 5, 0);
        PieceDoor plain = PieceDoor.of(door(DoorSide.SOUTH, 3, 1, 8, 3, 3), room);
        assertTrue(plain.matches(PieceDoor.of(door(DoorSide.WEST, 0, 2, 1, 3, 3), room)));
        assertFalse(plain.matches(PieceDoor.of(door(DoorSide.WEST, 0, 1, 1, 2, 3), room)));
        assertFalse(plain.matches(PieceDoor.of(door(DoorSide.WEST, 0, 1, 1, 3, 2), room)));
        assertFalse(plain.matches(PieceDoor.of(door(DoorSide.WEST, 0, 1, 1, 3, 3).setKind("sewer"), room)));
    }

    @Test
    public void theFrontDoorIsTheOneInFrontAtGroundLevel() {
        PieceSize room = new PieceSize(11, 9, 9, 0);
        PieceDoor back = PieceDoor.of(door(DoorSide.NORTH, 5, 1, 0, 1, 2), room);
        PieceDoor balcony = PieceDoor.of(door(DoorSide.SOUTH, 5, 5, 8, 1, 2), room);
        PieceDoor corner = PieceDoor.of(door(DoorSide.SOUTH, 0, 1, 8, 1, 2), room);
        PieceDoor beside = PieceDoor.of(door(DoorSide.SOUTH, 3, 1, 8, 1, 2), room);

        assertEquals(beside, PieceDoor.front(List.of(back, balcony, corner, beside), 1));
        assertEquals(balcony, PieceDoor.front(List.of(back, balcony), 1));
        assertNull(PieceDoor.front(List.of(back), 1));
    }

    @Test
    public void aPathEndsAtTheFrontDoorOfASavedObject() {
        int[] size = {7, 4, 6};
        // Two blocks to the right of the middle, seen from inside, behind a porch one block deep.
        IrisObjectDoor front = door(DoorSide.SOUTH, 5, 1, 4, 1, 2);
        for (BlockFace side : SIDES) {
            IrisObject hut = objectWithOnly(size, front);
            IrisData data = MockPackData.create();
            when(data.load(IrisObject.class, "hut", false)).thenReturn(hut);
            SamplePieces pieces = new SamplePieces().with("hut", 7, 6, 4).doors("hut", front);
            LayoutDraft draft = new LayoutDraft(new LayoutContext(data, 100, 70, -40, 32, 1, false, ProceduralInputs.NONE, SampleLand.flat(), pieces));
            GroundSurface gravel = GroundSurface.paved(new IrisMaterialPalette());
            draft.pad(pieces.size("hut").footprint(100, -40, side), 70, GroundSurface.BARE, 4);
            PlannedPiece piece = draft.place("hut", pieces.size("hut"), 100, 70, -40, side, ProceduralInputs.NONE, 1);
            draft.approach(piece, piece.columnX(9, 0), piece.columnZ(9, 0), 1, gravel, gravel, 3);

            GroundWorks ground = PieceBaker.bake(new SiteObjects(data), "camp", draft.finish()).ground();

            PieceDoor door = PieceDoor.of(front, pieces.size("hut")).turned(side);
            for (int out = 1; out <= 2; out++) {
                int x = piece.x() + door.middleX() + side.stepX() * out;
                int z = piece.z() + door.middleZ() + side.stepZ() * out;
                assertEquals(side + " " + out, gravel, ground.at(x, z).surface());
            }
            assertEquals(gravel, ground.at(piece.columnX(1, 0), piece.columnZ(1, 0)).surface());
        }
    }

    static IrisObjectDoor door(DoorSide side, int x, int y, int z, int width, int height) {
        return new IrisObjectDoor().setSide(side).setPosition(new IrisPosition(x, y, z)).setWidth(width).setHeight(height);
    }

    /** An object of the size whose only blocks are the ones the door names. */
    private static IrisObject objectWithOnly(int[] size, IrisObjectDoor door) {
        IrisObject object = new IrisObject(size[0], size[1], size[2]);
        boolean isAlongX = door.getSide().face().stepX() == 0;
        for (int along = 0; along < door.getWidth(); along++) {
            for (int up = 0; up < door.getHeight(); up++) {
                object.getBlocks().put(new IrisBlockVector(door.getPosition().getX() + (isAlongX ? along : 0) - size[0] / 2,
                        door.getPosition().getY() + up - size[1] / 2,
                        door.getPosition().getZ() + (isAlongX ? 0 : along) - size[2] / 2), B.getState("minecraft:oak_door"));
            }
        }
        return object;
    }

    private static Set<List<Integer>> blocks(IrisObject object, PlannedPiece piece) {
        PlacedStructurePiece stands = PieceBaker.place(object, piece);
        Set<List<Integer>> blocks = new HashSet<>();
        for (IrisBlockVector block : object.getBlocks().keys()) {
            IrisBlockVector turned = stands.getRotation().rotate(block.clone());
            blocks.add(List.of(stands.getX() + turned.getBlockX(), stands.getY() + turned.getBlockY(), stands.getZ() + turned.getBlockZ()));
        }
        return blocks;
    }

    private static Set<List<Integer>> blocks(PieceDoor door, PlannedPiece piece) {
        Set<List<Integer>> blocks = new HashSet<>();
        for (int x = door.columns().minX(); x <= door.columns().maxX(); x++) {
            for (int z = door.columns().minZ(); z <= door.columns().maxZ(); z++) {
                for (int up = 0; up < door.height(); up++) {
                    blocks.add(List.of(piece.x() + x, piece.y() + door.y() + up, piece.z() + z));
                }
            }
        }
        return blocks;
    }
}
