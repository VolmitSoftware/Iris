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
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.layout.PieceCatalog.PieceSize;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.testsupport.PlainBlocks;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class PackPieceCatalogTest {
    @Test(timeout = 10000)
    public void overlappingPlansShareOneMeasurementAndSkipRedundantWorkAhead() throws Exception {
        IrisData data = mock(IrisData.class);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(data.load(IrisObject.class, "hall", false)).thenAnswer(call -> {
            started.countDown();
            release.await();
            return object(7);
        });
        PackPieceCatalog catalog = new PackPieceCatalog(data);
        IrisStructure structure = new IrisStructure().setLayout(new IrisStructureLayout()
                .setSite(new IrisSiteLayout().setCenter(pieces("hall"))));
        Runnable ahead = catalog.unmeasured(structure).getFirst();
        try (var workers = Executors.newFixedThreadPool(3)) {
            var first = workers.submit(() -> catalog.size("hall"));
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                assertTrue(catalog.unmeasured(structure).isEmpty());
                workers.submit(ahead).get(3, TimeUnit.SECONDS);
                var second = workers.submit(() -> catalog.size("hall"));
                release.countDown();
                assertSame(first.get(), second.get());
                verify(data, times(1)).load(IrisObject.class, "hall", false);
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    public void failedMeasurementsCanRetryAndAbsentPiecesAreRemembered() {
        IrisData data = mock(IrisData.class);
        when(data.load(IrisObject.class, "missing", false)).thenThrow(new IllegalArgumentException("bad pack")).thenReturn(null);
        PackPieceCatalog catalog = new PackPieceCatalog(data);
        assertThrows(IllegalArgumentException.class, () -> catalog.size("missing"));
        assertNull(catalog.size("missing"));
        assertNull(catalog.size("missing"));
        verify(data, times(2)).load(IrisObject.class, "missing", false);
    }

    @Test
    public void aStructureIsMeasuredAheadOnceForEachObjectItMayPlace() {
        IrisData data = mock(IrisData.class);
        when(data.load(eq(IrisObject.class), anyString(), eq(false))).thenAnswer(invocation -> object(invocation.getArgument(1).equals("hall") ? 9 : 3));
        IrisStructure structure = new IrisStructure().setLayout(new IrisStructureLayout().setSite(new IrisSiteLayout()
                .setCenter(pieces("hall")).setObjects(pieces("tent", "well", "tent", "missing"))));
        PackPieceCatalog catalog = new PackPieceCatalog(data);
        assertEquals(3, catalog.size("well").width());

        List<Runnable> ahead = catalog.unmeasured(structure);
        ahead.forEach(Runnable::run);

        assertEquals(3, ahead.size());
        assertEquals(new PieceSize(9, 9, 9, 0), catalog.size("hall"));
        assertEquals(List.of(), catalog.unmeasured(structure));
        verify(data, times(1)).load(IrisObject.class, "hall", false);
        verify(data, times(1)).load(IrisObject.class, "tent", false);
    }

    @Test
    public void anObjectIsOutlinedByItsBlocksAndNotByItsSize() {
        IrisData data = mock(IrisData.class);
        when(data.load(IrisObject.class, "post", false)).thenReturn(object(31));
        PackPieceCatalog catalog = new PackPieceCatalog(data);
        LayoutBounds plot = catalog.size("post").footprint(0, 0, BlockFace.SOUTH);

        PieceOutline post = catalog.outline(new PlannedPiece("post", 0, 1 - 15, 0, BlockFace.SOUTH, ProceduralInputs.NONE, 1, plot), new SiteObjects(data));
        PieceOutline gone = catalog.outline(new PlannedPiece("gone", 0, 1, 0, BlockFace.SOUTH, ProceduralInputs.NONE, 1, plot), new SiteObjects(data));

        assertEquals(21, post.level().size());
        assertEquals(0, gone.level().size());
    }

    /** A house is the same one where the plan asks for its outline and where the site is built. */
    @Test
    public void anObjectIsBakedOnceForAPlanAndItsSite() {
        IrisData data = mock(IrisData.class);
        when(data.load(IrisObject.class, "post", false)).thenAnswer(invocation -> object(5));
        SiteObjects objects = new SiteObjects(data);
        PlannedPiece piece = new PlannedPiece("post", 0, 1, 0, BlockFace.SOUTH, ProceduralInputs.NONE, 1, new LayoutBounds(-2, -2, 2, 2));

        new PackPieceCatalog(data).outline(piece, objects);
        PlannedPiece moved = new PlannedPiece("post", 40, 71, 8, BlockFace.WEST, ProceduralInputs.NONE, 1, new LayoutBounds(38, 6, 42, 10));

        assertSame(objects.of(piece), objects.of(moved));
        assertNotSame("another seed may look another way", objects.of(piece), objects.of(new PlannedPiece("post", 0, 1, 0, BlockFace.SOUTH, ProceduralInputs.NONE, 2, piece.plot())));
    }

    /** The path ends right before the front of the plot, and goes on from there to a door that lies farther back. */
    @Test
    @SuppressWarnings("unchecked")
    public void theWayToTheDoorOfASavedObjectIsLevel() {
        IrisObject hut = new IrisObject(21, 3, 21);
        for (int x = 8; x <= 12; x++) {
            for (int z = 0; z <= 4; z++) {
                hut.getBlocks().put(IrisObjectDoors.center(new IrisPosition(x, 0, z), 21, 3, 21), PlainBlocks.of("minecraft:stone"));
            }
        }
        ResourceLoader<IrisObjectDoors> doors = mock(ResourceLoader.class);
        when(doors.load("hut", false)).thenReturn(new IrisObjectDoors().setDoors(new KList<>(new IrisObjectDoor().setPosition(new IrisPosition(10, 0, 4)))));
        IrisData data = mock(IrisData.class);
        when(data.load(IrisObject.class, "hut", false)).thenReturn(hut);
        when(data.getDoorsLoader()).thenReturn(doors);
        PackPieceCatalog catalog = new PackPieceCatalog(data);

        for (BlockFace front : List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST)) {
            PlannedPiece piece = new PlannedPiece("hut", 100, 1, -40, front, ProceduralInputs.NONE, 1, catalog.size("hut").footprint(100, -40, front));
            PieceOutline outline = catalog.outline(piece, new SiteObjects(data));
            for (int ahead = -15; ahead <= 0; ahead++) {
                assertTrue(front + " " + ahead, outline.level().contains(GroundWorks.key(piece.columnX(ahead, 0), piece.columnZ(ahead, 0))));
            }
            assertFalse(front.name(), outline.level().contains(GroundWorks.key(piece.columnX(0, 8), piece.columnZ(0, 8))));
        }
    }

    private static KList<IrisLayoutPiece> pieces(String... keys) {
        return new KList<>(List.of(new IrisLayoutPiece().setPlace(new KList<>(List.of(keys)))));
    }

    private static IrisObject object(int size) {
        IrisObject object = new IrisObject(size, size, size);
        object.getBlocks().put(new IrisBlockVector(0, 0, 0), PlainBlocks.of("minecraft:stone"));
        return object;
    }
}
