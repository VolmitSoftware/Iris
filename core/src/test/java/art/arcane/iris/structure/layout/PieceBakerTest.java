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
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.testsupport.MockPackData;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class PieceBakerTest {
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    @Before
    public void bindBlocks() {
        new GameLikeBlocks().bind();
    }

    @After
    public void unbindBlocks() {
        IrisPlatforms.unbind();
    }

    @Test
    public void aPieceCoversExactlyThePlotItWasPlannedOn() {
        for (int[] size : new int[][]{{3, 4, 5}, {4, 3, 6}, {4, 2, 3}, {1, 1, 2}}) {
            for (BlockFace front : SIDES) {
                IrisObject object = solid(size[0], size[1], size[2]);
                LayoutBounds plot = new PieceSize(size[0], size[2], size[1], 0).footprint(100, -40, front);

                PlacedStructurePiece piece = PieceBaker.place(object, planned(front, plot));

                assertEquals(front + " " + List.of(size[0], size[2]), plot,
                        new LayoutBounds(piece.getMinX(), piece.getMinZ(), piece.getMaxX(), piece.getMaxZ()));
                assertEquals("the lowest layer stands on the ground", 71, piece.getMinY());
                assertEquals(71 + size[1] - 1, piece.getMaxY());
                for (IrisBlockVector block : object.getBlocks().keys()) {
                    IrisBlockVector turned = piece.getRotation().rotate(block.clone());
                    int x = piece.getX() + turned.getBlockX();
                    int z = piece.getZ() + turned.getBlockZ();
                    assertEquals(front + " block " + x + "," + z, true, plot.contains(x, z));
                }
            }
        }
    }

    @Test
    public void theSouthSideTurnsToTheFront() {
        IrisObject object = solid(3, 1, 3);
        for (BlockFace front : SIDES) {
            IrisBlockVector south = PieceBaker.facing(front).rotate(new IrisBlockVector(0, 0, 1));

            assertEquals(front.stepX(), south.getBlockX());
            assertEquals(front.stepZ(), south.getBlockZ());
        }
    }

    @Test
    public void aMissingObjectIsSkippedAndTheRestStands() {
        IrisData data = MockPackData.create();
        IrisObject hut = solid(3, 3, 3);
        when(data.load(IrisObject.class, "hut", false)).thenReturn(hut);
        LayoutBounds plot = new PieceSize(3, 3, 3, 0).footprint(100, -40, BlockFace.EAST);
        PlannedPiece stands = planned(BlockFace.EAST, plot);
        PlannedPiece gone = new PlannedPiece("gone", 110, 71, -40, BlockFace.EAST, ProceduralInputs.NONE, 1, plot);
        LayoutPlan plan = new LayoutPlan(List.of(gone, stands), new GroundWorks(), List.of(), List.of(), plot, 71, 80, new IrisPosition(100, 70, -40), new IrisPosition(100, 70, -40), null);

        List<PlacedStructurePiece> pieces = PieceBaker.bake(new SiteObjects(data), "camp", plan).pieces();

        assertEquals(1, pieces.size());
        assertEquals(hut, pieces.getFirst().getObject());
    }

    @Test
    public void onlyAnObjectThatAgeDidNotWearAwayIsReported() {
        IrisData data = MockPackData.create();
        ObjectResourceLoader objects = mock(ObjectResourceLoader.class);
        ProceduralObjectCatalog recipes = mock(ProceduralObjectCatalog.class);
        when(data.getObjectLoader()).thenReturn(objects);
        when(objects.procedural()).thenReturn(recipes);
        when(recipes.object(anyString(), any(ProceduralInputs.class), anyLong())).thenReturn(Optional.empty());
        when(recipes.variants("procedural/pen")).thenReturn(Optional.of(mock(ProceduralVariants.class)));
        when(recipes.variants("procedural/gone")).thenReturn(Optional.empty());
        LayoutBounds plot = new PieceSize(3, 3, 3, 0).footprint(100, -40, BlockFace.EAST);
        ProceduralInputs old = new ProceduralInputs(Map.of(), null, OptionalDouble.of(0.8));
        List<PlannedPiece> planned = List.of(new PlannedPiece("procedural/pen", 100, 71, -40, BlockFace.EAST, old, 1, plot),
                new PlannedPiece("procedural/pen", 100, 71, -40, BlockFace.EAST, ProceduralInputs.NONE, 1, plot),
                new PlannedPiece("procedural/gone", 100, 71, -40, BlockFace.EAST, old, 1, plot));
        try (MockedStatic<GenerationFailures> failures = mockStatic(GenerationFailures.class)) {
            assertEquals(0, PieceBaker.bake(new SiteObjects(data), "town", new LayoutPlan(planned, new GroundWorks(), List.of(), List.of(), plot, 71, 80, new IrisPosition(100, 70, -40), new IrisPosition(100, 70, -40), null)).pieces().size());

            failures.verify(() -> GenerationFailures.skipStructureObject("town", "procedural/pen", "it has no blocks", 6, -3));
            failures.verify(() -> GenerationFailures.skipStructureObject("town", "procedural/gone", "it has no blocks", 6, -3));
        }
    }

    @Test
    public void anObjectLargerThanItsPlanIsSkipped() {
        IrisData data = MockPackData.create();
        IrisObject hut = solid(9, 3, 9);
        when(data.load(IrisObject.class, "hut", false)).thenReturn(hut);
        LayoutBounds plot = new PieceSize(3, 3, 3, 0).footprint(100, -40, BlockFace.EAST);

        assertEquals(0, PieceBaker.bake(new SiteObjects(data), "camp", new LayoutPlan(List.of(planned(BlockFace.EAST, plot)), new GroundWorks(), List.of(), List.of(), plot, 71, 80, new IrisPosition(100, 70, -40), new IrisPosition(100, 70, -40), null)).pieces().size());
    }

    @Test
    public void aPathGoesUpToTheEntranceWhereverTheObjectHasIt() {
        for (BlockFace front : SIDES) {
            IrisObject hut = solid(7, 4, 5);
            // Faces south: two to the right of the middle, in a recess one block deep.
            hut.setDetails(new ObjectDetails(new IrisBlockVector(0, -2, 0), Map.of(), List.of(),
                    List.of(new ObjectAnchor(ObjectAnchor.ENTRANCE, new IrisBlockVector(-2, -2, 1), BlockFace.SOUTH)), false));
            IrisData data = MockPackData.create();
            when(data.load(IrisObject.class, "hut", false)).thenReturn(hut);
            LayoutContext context = new LayoutContext(data, 100, 70, -40, 32, 1, false, ProceduralInputs.NONE, SampleLand.flat(), new SamplePieces());
            LayoutDraft draft = new LayoutDraft(context);
            GroundSurface gravel = GroundSurface.paved(new IrisMaterialPalette());
            PieceSize size = new PieceSize(7, 5, 4, 0);
            draft.pad(size.footprint(100, -40, front), 70, GroundSurface.BARE, 4);
            PlannedPiece piece = draft.place("hut", size, 100, 71, -40, front, ProceduralInputs.NONE, 1);
            draft.approach(piece, piece.columnX(9, 0), piece.columnZ(9, 0), 1, gravel, gravel, 3);
            LayoutPlan plan = draft.finish();

            GroundWorks ground = PieceBaker.bake(new SiteObjects(data), "camp", plan).ground();

            for (int[] step : new int[][]{{9, 0}, {2, 0}, {1, 0}, {1, 1}, {1, 2}, {0, 2}, {-1, 2}}) {
                assertEquals(front + " " + step[0] + "," + step[1], gravel, ground.at(piece.columnX(step[0], step[1]), piece.columnZ(step[0], step[1])).surface());
            }
            assertEquals(GroundSurface.BARE, ground.at(piece.columnX(-1, 0), piece.columnZ(-1, 0)).surface());
            assertEquals("the plan itself stays as it was", GroundSurface.BARE, plan.ground().at(piece.columnX(0, 2), piece.columnZ(0, 2)).surface());
        }
    }

    @Test
    public void grassGrowsUpToABuildingButNotInItsDoorway() {
        for (BlockFace front : SIDES) {
            IrisObject hut = solid(3, 4, 3);
            hut.setDetails(new ObjectDetails(new IrisBlockVector(0, -2, 0), Map.of(), List.of(),
                    List.of(new ObjectAnchor(ObjectAnchor.ENTRANCE, new IrisBlockVector(0, -2, 1), BlockFace.SOUTH)), false));
            IrisData data = MockPackData.create();
            when(data.load(IrisObject.class, "hut", false)).thenReturn(hut);
            LayoutDraft draft = new LayoutDraft(new LayoutContext(data, 100, 70, -40, 32, 1, false, ProceduralInputs.NONE, SampleLand.flat(), new SamplePieces()));
            PieceSize size = new PieceSize(9, 9, 4, 0);
            draft.pad(size.footprint(100, -40, front), 70, GroundSurface.BARE, 4);
            PlannedPiece piece = draft.place("hut", size, 100, 71, -40, front, ProceduralInputs.NONE, 1);
            LayoutPlan plan = draft.finish();
            int middleX = piece.columnX(-4, 0);
            int middleZ = piece.columnZ(-4, 0);

            GroundWorks ground = PieceBaker.bake(new SiteObjects(data), "camp", plan).ground();

            for (int x = piece.plot().minX(); x <= piece.plot().maxX(); x++) {
                for (int z = piece.plot().minZ(); z <= piece.plot().maxZ(); z++) {
                    boolean isHut = Math.abs(x - middleX) <= 1 && Math.abs(z - middleZ) <= 1;
                    boolean isDoorway = piece.sideways(x, z) == 0 && piece.ahead(x, z) >= -2 && piece.ahead(x, z) <= -1;
                    assertEquals(front + " " + piece.ahead(x, z) + "," + piece.sideways(x, z), isHut || isDoorway ? GroundSurface.BARE : GroundSurface.NATURAL, ground.at(x, z).surface());
                }
            }
        }
    }

    /** The ground is only level where an object stands, and its middle may stand nowhere. */
    @Test
    public void nothingGrowsUnderAnObjectWhoseMiddleColumnLiesHigher() {
        IrisObject posts = new IrisObject(9, 2, 1);
        for (int layer = 0; layer < 2; layer++) {
            posts.getBlocks().put(new IrisBlockVector(-4, layer - 1, 0), B.getState("minecraft:stone"));
            posts.getBlocks().put(new IrisBlockVector(4, layer - 1, 0), B.getState("minecraft:stone"));
        }
        IrisData data = MockPackData.create();
        when(data.load(IrisObject.class, "posts", false)).thenReturn(posts);
        LayoutDraft draft = new LayoutDraft(new LayoutContext(data, 100, 70, -40, 32, 1, false, ProceduralInputs.NONE, SampleLand.flat(), new SamplePieces()));
        draft.pad(new LayoutBounds(95, -41, 97, -39), 70, GroundSurface.BARE, 2);
        draft.pad(new LayoutBounds(100, -40, 100, -40), 74, GroundSurface.NATURAL, 2);
        draft.place("posts", new PieceSize(9, 1, 2, 0), 100, 71, -40, BlockFace.SOUTH, ProceduralInputs.NONE, 1);

        GroundWorks ground = PieceBaker.bake(new SiteObjects(data), "camp", draft.finish()).ground();

        assertEquals(GroundSurface.BARE, ground.at(96, -40).surface());
        assertEquals(GroundSurface.NATURAL, ground.at(97, -40).surface());
    }

    @Test
    public void whereNothingIsLeftOfAnObjectGrassGrows() {
        IrisData data = MockPackData.create();
        LayoutDraft draft = new LayoutDraft(new LayoutContext(data, 100, 70, -40, 32, 1, false, ProceduralInputs.NONE, SampleLand.flat(), new SamplePieces()));
        PieceSize size = new PieceSize(9, 9, 4, 0);
        draft.pad(size.footprint(100, -40, BlockFace.SOUTH), 70, GroundSurface.BARE, 4);
        PlannedPiece gone = draft.place("gone", size, 100, 71, -40, BlockFace.SOUTH, ProceduralInputs.NONE, 1);

        GroundWorks ground = PieceBaker.bake(new SiteObjects(data), "camp", draft.finish()).ground();

        for (int x = gone.plot().minX(); x <= gone.plot().maxX(); x++) {
            for (int z = gone.plot().minZ(); z <= gone.plot().maxZ(); z++) {
                assertEquals(GroundSurface.NATURAL, ground.at(x, z).surface());
            }
        }
    }

    /** A plot has the size of a few variants of a recipe, and the one that was baked for the site can be wider. */
    @Test
    public void anObjectWiderThanItsPlotStands() {
        IrisData data = MockPackData.create();
        IrisObject cairn = solid(7, 3, 5);
        when(data.load(IrisObject.class, "cairn", false)).thenReturn(cairn);
        for (BlockFace front : SIDES) {
            LayoutContext context = new LayoutContext(data, 100, 70, -40, 32, 1, false, ProceduralInputs.NONE, SampleLand.flat(), new SamplePieces());
            LayoutDraft draft = new LayoutDraft(context);
            PlannedPiece piece = draft.place("cairn", new PieceSize(5, 5, 3, 0), 100, 71, -40, front, ProceduralInputs.NONE, 1);
            context.objects().of(piece);

            LayoutPlan plan = draft.finish();

            assertEquals(front + "", 1, PieceBaker.bake(context.objects(), "cairn", plan).pieces().size());
            assertEquals(front + "", 7 * 5, plan.bounds().width() * plan.bounds().depth());
        }
    }

    private static PlannedPiece planned(BlockFace front, LayoutBounds plot) {
        return new PlannedPiece("hut", 100, 71, -40, front, ProceduralInputs.NONE, 1, plot);
    }

    private static IrisObject solid(int width, int height, int depth) {
        IrisObject object = new IrisObject(width, height, depth);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                for (int z = 0; z < depth; z++) {
                    object.getBlocks().put(new IrisBlockVector(x - width / 2, y - height / 2, z - depth / 2), B.getState("minecraft:stone"));
                }
            }
        }
        return object;
    }
}
