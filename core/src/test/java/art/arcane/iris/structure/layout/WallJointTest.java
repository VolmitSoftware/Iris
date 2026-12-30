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
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.PieceBaker.BakedSite;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

/** Objects that fill only the middle of the plots they have on a wall. */
public class WallJointTest {
    private static final int RADIUS = 80;
    private static final int WAY = 2;
    private static final String TOWER = "roundtower";
    private static final String GATEHOUSE = "gatehouse";
    /** Objects that fill their plots. */
    private static final SamplePieces WHOLE = new SamplePieces().with(TOWER, 11, 11, 17).with(GATEHOUSE, 17, 9, 13);
    private static final WallGate GATE = new WallGate(-12, -30, BlockFace.NORTH);
    private static final List<WallCorner> CORNERS = List.of(new WallCorner(-34, -30), new WallCorner(34, -30), new WallCorner(48, -4), new WallCorner(34, 30),
            new WallCorner(-34, 30));

    @Before
    public void bindBlocks() {
        new GameLikeBlocks().bind();
    }

    @After
    public void unbindBlocks() {
        IrisPlatforms.unbind();
    }

    @Test
    public void theWallRunsIntoItsTowersAndGates() {
        for (WallKind kind : WallKind.values()) {
            for (long seed = 0; seed < 8; seed++) {
                assertEquals(kind + " " + seed, List.of(), new Walled(kind, seed, tower()).gaps());
            }
        }
    }

    @Test
    public void theWallRunsOnWhereNothingIsLeftOfATower() {
        for (WallKind kind : WallKind.values()) {
            assertEquals(kind + "", List.of(), new Walled(kind, 3, null).gaps());
        }
    }

    @Test
    public void theWayThroughAGateStaysOpen() {
        for (long seed = 0; seed < 8; seed++) {
            Walled walled = new Walled(WallKind.STONE, seed, tower());
            GroundWorks ground = walled.bake().ground();

            PlannedPiece gate = walled.pieces().stream().filter(piece -> piece.key().equals(GATEHOUSE)).findFirst().orElseThrow();
            for (int ahead = -4; ahead <= 4; ahead++) {
                for (int sideways = -WAY; sideways <= WAY; sideways++) {
                    assertTrue(seed + " blocked at " + ahead + "," + sideways, ground.raised(gate.columnX(ahead, sideways), gate.columnZ(ahead, sideways)).isEmpty());
                }
            }
        }
    }

    @Test
    public void noMasonryIsLedAroundATower() {
        for (long seed = 0; seed < 8; seed += 2) {
            Walled walled = new Walled(WallKind.STONE, seed, tower());
            int columns = walled.columns();

            assertTrue(walled.wall.closeEnds((x, z) -> x == GATE.x() && z <= 0));

            assertEquals(seed + "", columns, walled.columns());
        }
    }

    /** The wall comes from the south, where the tower has its doors, and turns west, so that the land in the east lies before it. */
    @Test
    public void doorsBehindTheWallAndBeforeItAreWalledUp() {
        IrisObject tower = new IrisObject(11, 7, 11);
        fill(tower, new LayoutBounds(-3, -3, 3, -3), 0, 6);
        fill(tower, new LayoutBounds(-3, 3, 3, 3), 0, 6);
        fill(tower, new LayoutBounds(-3, -2, -3, 2), 0, 6);
        fill(tower, new LayoutBounds(3, -2, 3, 2), 0, 6);
        NativeBlockState door = solid("minecraft:oak_door");
        for (int x : new int[]{-2, 0, 2}) {
            for (int y = -3; y <= -2; y++) {
                tower.getBlocks().put(new IrisBlockVector(x, y, 3), door);
            }
        }
        IrisBlockVector doorstep = new IrisBlockVector(0, -3, 4);
        IrisBlockVector room = new IrisBlockVector(0, -3, 0);
        tower.setDetails(new ObjectDetails(new IrisBlockVector(0, -3, 0), Map.of(), List.of(doorstep, room), List.of(), false));
        LayoutBounds plot = new LayoutBounds(-5, -5, 5, 5);
        PlannedPiece piece = new PlannedPiece(TOWER, 0, 71, 0, BlockFace.SOUTH, new ProceduralInputs(Map.of(WallPlanner.RAMPART, 6D), null, OptionalDouble.empty()), 1, plot);
        GroundWorks masonry = new GroundWorks();
        GroundWorks ground = new GroundWorks();
        ground.set(0, 0, new GroundColumn(70, GroundColumn.Kind.GROUND, GroundSurface.BARE, 0));
        for (int x = -1; x <= 1; x++) {
            for (int z = 0; z <= 6; z++) {
                (plot.contains(x, z) ? masonry : ground).raise(x, z, new GroundRun(71, 76, new IrisMaterialPalette(), BlockShape.FULL, 0));
            }
        }
        LongOpenHashSet outside = new LongOpenHashSet();
        for (int x = 1; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                outside.add(GroundWorks.key(x, z));
            }
        }

        PlacedStructurePiece joined = new WallJoint(piece, masonry, outside, false).close(ground, PieceBaker.place(tower, piece));

        IrisObject object = joined.getObject();
        assertSame("the one into the yard stays", door, object.getBlocks().get(new IrisBlockVector(-2, -3, 3)));
        for (int y = -3; y <= -2; y++) {
            assertEquals("minecraft:stone", object.getBlocks().get(new IrisBlockVector(0, y, 3)).key());
            assertEquals("minecraft:stone", object.getBlocks().get(new IrisBlockVector(2, y, 3)).key());
        }
        assertEquals(List.of(room), object.getDetails().cleared());
        assertTrue(ground.raised(0, 4).getFirst().covers(71));
        assertTrue("no wall in the room", ground.raised(0, 0).isEmpty());
        assertSame("the pack's object stays as it is", door, tower.getBlocks().get(new IrisBlockVector(2, -3, 3)));
    }

    @Test
    public void theRoadGoesOnThroughAGate() {
        GroundSurface gravel = GroundSurface.paved(new IrisMaterialPalette());
        Walled walled = new Walled(WallKind.STONE, 0, tower(), gravel, WHOLE);
        GroundWorks ground = walled.bake().ground();

        PlannedPiece gate = walled.pieces().stream().filter(piece -> piece.key().equals(GATEHOUSE)).findFirst().orElseThrow();
        for (int ahead = -8; ahead <= 8; ahead++) {
            assertEquals(ahead + "", gravel.top(), ground.at(gate.columnX(ahead, 0), gate.columnZ(ahead, 0)).surface().top());
        }
    }

    /** The roof reaches a block over every edge of the plot. */
    @Test
    public void onlyTheFootOfATowerIsLevelled() {
        IrisObject tower = tower();
        SamplePieces eaves = new SamplePieces().with(TOWER, tower).with(TOWER, 9, 9, 17).with(GATEHOUSE, 17, 9, 13);
        int sloping = 0;
        for (long seed = 1; seed < 16; seed += 2) {
            Walled walled = new Walled(WallKind.STONE, seed, tower, null, eaves);
            GroundWorks ground = walled.bake().ground();
            for (PlannedPiece piece : walled.pieces().stream().filter(placed -> placed.key().equals(TOWER)).toList()) {
                for (int x = piece.plot().minX(); x <= piece.plot().maxX(); x++) {
                    for (int z = piece.plot().minZ(); z <= piece.plot().maxZ(); z++) {
                        boolean foot = Math.abs(x - piece.x()) <= 2 && Math.abs(z - piece.z()) <= 2;
                        int y = ground.at(x, z).y();
                        assertTrue(seed + " " + piece + " " + x + "," + y + "," + z, !foot || y == piece.y() - 1);
                        sloping += y == piece.y() - 1 ? 0 : 1;
                    }
                }
            }
        }
        assertTrue("every plot is level", sloping > 0);
    }

    /** A wall with objects for its towers and its gate; flat land for even seeds. */
    private static final class Walled {
        private final IrisData data = MockPackData.create();
        private final WallKind kind;
        private final LayoutDraft draft;
        private final WallPlanner wall;
        private final WallLine line;

        private Walled(WallKind kind, long seed, IrisObject tower) {
            this(kind, seed, tower, null, WHOLE);
        }

        /** @param road the surface of a road straight through the gate; null for none */
        private Walled(WallKind kind, long seed, IrisObject tower, GroundSurface road, SamplePieces pieces) {
            this.kind = kind;
            when(data.load(IrisObject.class, TOWER, false)).thenReturn(tower);
            IrisObject gatehouse = gatehouse();
            when(data.load(IrisObject.class, GATEHOUSE, false)).thenReturn(gatehouse);
            IrisLayoutWall settings = new IrisLayoutWall().setKind(kind);
            settings.getTowers().getObjects().add(new IrisLayoutPiece().setPlace(new KList<>(TOWER)));
            settings.getGates().getObjects().add(new IrisLayoutPiece().setPlace(new KList<>(GATEHOUSE)));
            SampleLand land = seed % 2 == 0 ? SampleLand.flat() : SampleLand.hills(seed);
            LayoutContext context = new LayoutContext(data, 0, land.ground(0, 0) + 1, 0, RADIUS, seed, false, ProceduralInputs.NONE, land, pieces);
            draft = new LayoutDraft(context);
            wall = new WallPlanner(context, draft, settings, CORNERS, List.of(GATE), (x, z) -> false);
            line = new WallTrace(context, settings, CORNERS, wall.gates(), (x, z) -> false, new LongOpenHashSet(), WallPlaces.Lead.SQUARE).line();
            for (int ahead = -20; road != null && ahead <= 20; ahead++) {
                draft.pave(GATE.x(), GATE.z() + ahead, road);
            }
            wall.raise();
        }

        private List<PlannedPiece> pieces() {
            return draft.finish().pieces();
        }

        private BakedSite bake() {
            return PieceBaker.bake(new SiteObjects(data), "castle", draft.finish());
        }

        private int columns() {
            int[] count = {0};
            draft.finish().ground().forEachRaised((key, runs) -> count[0]++);
            return count[0];
        }

        /** Where somebody fits through on the line of the wall, in the plots of its objects. */
        private List<String> gaps() {
            BakedSite site = bake();
            LongOpenHashSet solid = new LongOpenHashSet();
            for (PlacedStructurePiece piece : site.pieces()) {
                for (IrisBlockVector block : piece.getObject().getBlocks().keys()) {
                    IrisBlockVector turned = piece.getRotation().rotate(block.clone());
                    solid.add(Masonry.key(piece.getX() + turned.getBlockX(), piece.getY() + turned.getBlockY(), piece.getZ() + turned.getBlockZ()));
                }
            }
            List<String> gaps = new ArrayList<>();
            for (PlannedPiece piece : pieces()) {
                for (int step = 0; step < line.length(); step++) {
                    int x = line.x(step);
                    int z = line.z(step);
                    if (piece.plot().contains(x, z) && (piece.key().equals(TOWER) || Math.abs(piece.sideways(x, z)) > WAY)) {
                        int ground = site.ground().at(x, z).y();
                        IntStream.rangeClosed(ground + 1, ground + 4).filter(y -> !isClosed(x, y, z, solid, site.ground()))
                                .forEach(y -> gaps.add(piece.key() + " " + x + "," + y + "," + z));
                    }
                }
            }
            return gaps;
        }

        /** Stakes stand in the row before the line, masonry right on it. */
        private boolean isClosed(int x, int y, int z, LongOpenHashSet solid, GroundWorks ground) {
            int beside = kind == WallKind.PALISADE ? 1 : 0;
            for (int columnX = x - beside; columnX <= x + beside; columnX++) {
                for (int columnZ = z - beside; columnZ <= z + beside; columnZ++) {
                    if (solid.contains(Masonry.key(columnX, y, columnZ)) || ground.raised(columnX, columnZ).stream().anyMatch(run -> run.covers(y))) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    /** Five by five under a roof of eleven by eleven. */
    private static IrisObject tower() {
        IrisObject object = new IrisObject(11, 17, 11);
        fill(object, new LayoutBounds(-2, -2, 2, 2), 0, 13);
        fill(object, new LayoutBounds(-5, -5, 5, 5), 14, 16);
        return object;
    }

    /** Three columns short of its plot on either side. */
    private static IrisObject gatehouse() {
        IrisObject object = new IrisObject(17, 13, 9);
        fill(object, new LayoutBounds(-5, -2, -WAY - 1, 2), 0, 12);
        fill(object, new LayoutBounds(WAY + 1, -2, 5, 2), 0, 12);
        fill(object, new LayoutBounds(-WAY, -2, WAY, 2), 6, 6);
        fill(object, new LayoutBounds(-8, -4, 8, 4), 12, 12);
        return object;
    }

    private static void fill(IrisObject object, LayoutBounds columns, int from, int to) {
        for (int x = columns.minX(); x <= columns.maxX(); x++) {
            for (int z = columns.minZ(); z <= columns.maxZ(); z++) {
                for (int y = from; y <= to; y++) {
                    object.getBlocks().put(new IrisBlockVector(x, y - object.getH() / 2, z), solid("minecraft:stone"));
                }
            }
        }
    }

    private static NativeBlockState solid(String key) {
        NativeBlockState state = B.getState(key);
        return (NativeBlockState) Proxy.newProxyInstance(WallJointTest.class.getClassLoader(), new Class<?>[]{NativeBlockState.class},
                (proxy, method, given) -> method.getName().equals("isSolid") ? Boolean.TRUE : method.invoke(state, given));
    }
}
