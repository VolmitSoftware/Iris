package art.arcane.iris.structure.object;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.testsupport.KeyedBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ObjectPlacementBakeTest {
    @Test
    public void spinsResolvingToTheSameKernelShareOneBake() {
        IrisObject object = object();
        IrisObjectRotation rotation = new IrisObjectRotation();

        ObjectPlacementBake first = ObjectPlacementBake.of(object, new SpinKernel(rotation, 0, 10, 0), false, null);
        ObjectPlacementBake second = ObjectPlacementBake.of(object, new SpinKernel(rotation, 3, 80, 9), false, null);
        ObjectPlacementBake turned = ObjectPlacementBake.of(object, new SpinKernel(rotation, 0, 100, 0), false, null);

        assertSame(first, second);
        assertNotSame(first, turned);
        assertEquals(3, first.count());
    }

    @Test
    public void bakedOffsetsMatchTheKernelTransformInCursorOrder() {
        IrisObject object = object();
        IrisObjectRotation rotation = IrisObjectRotation.of(0D, 90D, 0D);
        SpinKernel spin = new SpinKernel(rotation, 0, 0, 0);
        IrisBlockVector translate = new IrisBlockVector(1.5D, -2D, 0.25D);

        ObjectPlacementBake bake = ObjectPlacementBake.of(object, spin, true, translate);
        double[] exact = bake.exact(object, spin);

        int index = 0;
        for (IrisBlockVector source : object.getBlocks().keys()) {
            IrisBlockVector expected = source.clone();
            spin.rotate(expected);
            expected.setY(-expected.getBlockY());
            expected.add(translate);
            assertEquals((int) Math.round(expected.getX()), bake.offsetX(index));
            assertEquals((int) Math.round(expected.getY()), bake.offsetY(index));
            assertEquals((int) Math.round(expected.getZ()), bake.offsetZ(index));
            assertEquals(expected.getBlockY(), bake.layerY(index));
            assertEquals(expected.getX(), exact[index * 3], 0D);
            assertEquals(expected.getY(), exact[index * 3 + 1], 0D);
            assertEquals(expected.getZ(), exact[index * 3 + 2], 0D);
            index++;
        }
        assertEquals(bake.count(), index);
    }

    @Test
    public void editedObjectsRebake() {
        IrisObject object = object();
        SpinKernel spin = new SpinKernel(new IrisObjectRotation(), 0, 0, 0);
        ObjectPlacementBake before = ObjectPlacementBake.of(object, spin, false, null);

        object.getBlocks().put(new IrisBlockVector(1, 1, 1), new KeyedBlockState("minecraft:dirt"));
        ObjectPlacementBake after = ObjectPlacementBake.of(object, spin, false, null);

        assertNotSame(before, after);
        assertEquals(4, after.count());
        assertSame(after, ObjectPlacementBake.of(object, spin, false, null));
    }

    @Test
    public void highVariantPlacementsKeepCachedVariantsAndNeverRebuildTheLayout() {
        IrisObject object = object();
        IrisObjectRotation pine = new IrisObjectRotation();
        pine.setEnabled(true);
        pine.setXAxis(new IrisAxisRotationClamp(true, false, -9D, 9D, 1D));
        pine.setYAxis(new IrisAxisRotationClamp(true, false, 0D, 270D, 90D));
        pine.setZAxis(new IrisAxisRotationClamp(true, false, -9D, 9D, 1D));
        IrisBlockVector translate = new IrisBlockVector(0D, -6D, 0D);
        Random random = new Random(1444L);
        ObjectPlacementBake first = ObjectPlacementBake.of(object, new SpinKernel(pine, 0, 0, 0), false, translate);
        Map<ObjectPlacementBake.Key, ObjectPlacementBake> settled = null;
        Set<ObjectPlacementBake.Key> distinct = new HashSet<>();
        for (int placement = 0; placement < 4000; placement++) {
            SpinKernel spin = new SpinKernel(pine, random.nextInt(360), random.nextInt(360), random.nextInt(360));
            ObjectPlacementBake bake = ObjectPlacementBake.of(object, spin, false, translate);
            distinct.add(ObjectPlacementBake.Key.of(spin, false, translate));
            assertSame(first.palette(), bake.palette());
            assertTrue(object.placementBakes.size() <= 32);
            if (spin.axisAligned) {
                assertTransformed(object, spin, false, translate, bake);
            } else {
                assertResampled(object, spin, translate, bake);
            }
            if (placement == 2000) {
                settled = new HashMap<>(object.placementBakes);
            }
        }
        assertTrue(distinct.size() > 40);
        assertEquals(32, settled.size());
        assertEquals(settled.keySet(), object.placementBakes.keySet());
        for (Map.Entry<ObjectPlacementBake.Key, ObjectPlacementBake> entry : settled.entrySet()) {
            assertSame(entry.getValue(), object.placementBakes.get(entry.getKey()));
        }
    }

    @Test
    public void diagonalYawTurnsFillEverySolidInteriorCellExactlyOnce() {
        IrisObject disc = leafDisc(6, 3);
        IrisObject box = leafBox(4, 3);
        IrisObjectRotation diagonal = yawRotation(45D);
        for (int degrees : new int[]{45, 135}) {
            SpinKernel spin = new SpinKernel(diagonal, 0, degrees, 0);
            assertSolidCoverage(ObjectPlacementBake.of(disc, spin, false, null), degrees, 6, 3,
                    (x, z) -> x * x + z * z <= 25D);
            assertSolidCoverage(ObjectPlacementBake.of(box, spin, false, null), degrees, 6, 3,
                    (x, z) -> Math.abs(x) <= 3.75D && Math.abs(z) <= 3.75D);
        }
    }

    @Test
    public void diagonalYawTurnsKeepEveryThinTrunkColumn() {
        IrisObject object = new IrisObject(7, 6, 7);
        KeyedBlockState log = new KeyedBlockState("minecraft:oak_log[axis=y]");
        int[][] columns = {{2, 0}, {0, 2}, {-2, 0}, {3, 1}};
        for (int[] column : columns) {
            for (int y = 0; y < 6; y++) {
                object.getBlocks().put(new IrisBlockVector(column[0], y, column[1]), log);
            }
        }
        IrisObjectRotation diagonal = yawRotation(45D);
        for (int degrees : new int[]{45, 135, 225, 315}) {
            SpinKernel spin = new SpinKernel(diagonal, 0, degrees, 0);
            ObjectPlacementBake bake = ObjectPlacementBake.of(object, spin, false, null);
            Set<Long> covered = new HashSet<>();
            Set<Long> sampled = new HashSet<>();
            for (int index = 0; index < bake.count(); index++) {
                assertTrue(covered.add(cell(bake.offsetX(index), bake.offsetY(index), bake.offsetZ(index))));
                IrisBlockVector inverse = new IrisBlockVector(bake.offsetX(index), bake.offsetY(index), bake.offsetZ(index));
                spin.inverseRotate(inverse);
                sampled.add(cell((int) Math.round(inverse.getX()), (int) Math.round(inverse.getY()), (int) Math.round(inverse.getZ())));
            }
            for (IrisBlockVector source : object.getBlocks().keys()) {
                IrisBlockVector forward = source.clone();
                spin.rotate(forward);
                boolean represented = sampled.contains(cell(source.getBlockX(), source.getBlockY(), source.getBlockZ()))
                        || covered.contains(cell((int) Math.round(forward.getX()), (int) Math.round(forward.getY()),
                        (int) Math.round(forward.getZ())));
                assertTrue(degrees + " degrees dropped trunk block " + source, represented);
            }
        }
    }

    @Test
    public void quarterTurnsKeepTheForwardTransform() {
        IrisObject object = leafDisc(6, 3);
        object.getBlocks().put(new IrisBlockVector(7, 1, -2), new KeyedBlockState("minecraft:oak_log[axis=x]"));
        IrisBlockVector translate = new IrisBlockVector(1.5D, -2D, 0.25D);
        IrisObjectRotation[] rotations = {new IrisObjectRotation(), yawRotation(45D)};
        for (IrisObjectRotation rotation : rotations) {
            for (int degrees = 0; degrees < 360; degrees += 90) {
                SpinKernel spin = new SpinKernel(rotation, 0, degrees, 0);
                assertTransformed(object, spin, false, null, ObjectPlacementBake.of(object, spin, false, null));
                assertTransformed(object, spin, true, translate, ObjectPlacementBake.of(object, spin, true, translate));
            }
        }
        for (int degrees = 90; degrees < 360; degrees += 90) {
            SpinKernel spin = new SpinKernel(IrisObjectRotation.of(0D, degrees, 0D), 0, 0, 0);
            assertTransformed(object, spin, false, null, ObjectPlacementBake.of(object, spin, false, null));
        }
    }

    @Test
    public void clearedCellsTurnAroundXThenZThenY() {
        IrisObject object = clearing(new IrisBlockVector(1, 2, 3), new IrisBlockVector(-4, 5, -6));

        assertCells(new int[]{2, -3, -1, 5, 6, 4}, ObjectPlacementBake.of(object, kernel(90D, 90D, 0D), false, null).cleared());
        assertCells(new int[]{2, 1, -3, 5, -4, 6}, ObjectPlacementBake.of(object, kernel(90D, 90D, 90D), false, null).cleared());
    }

    @Test
    public void halfBlockOffsetsRoundCellsAndFloorLayers() {
        IrisObject object = clearing(new IrisBlockVector(1, 2, 3), new IrisBlockVector(-1, -2, -3));
        IrisBlockVector half = new IrisBlockVector(0.5D, 0.5D, -0.5D);
        ObjectPlacementBake standing = ObjectPlacementBake.of(object, kernel(0D, 0D, 0D), false, half);

        assertCells(new int[]{2, 3, 3, 0, -1, -3}, standing.cleared());
        assertCells(new int[]{2, -1, 3, 0, 3, -3}, ObjectPlacementBake.of(object, kernel(0D, 0D, 0D), true, half).cleared());
        assertEquals(-1, standing.offsetY(0));
        assertEquals(-2, standing.layerY(0));
        assertArrayEquals(new double[]{0.5D, -1.5D, -0.5D}, standing.exact(object, kernel(0D, 0D, 0D)), 0D);
    }

    @Test
    public void anyAngleClearsAndHoldsWhatTheExporterReads() {
        IrisObject object = new IrisObject(7, 3, 7);
        IrisBlockVector chest = new IrisBlockVector(2, 0, 1);
        List<IrisBlockVector> cleared = new ArrayList<>();
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                object.getBlocks().put(new IrisBlockVector(x, -1, z), new KeyedBlockState("minecraft:stone"));
                for (int y = 0; y <= 1; y++) {
                    IrisBlockVector cell = new IrisBlockVector(x, y, z);
                    if (Math.max(Math.abs(x), Math.abs(z)) == 3 || cell.equals(chest)) {
                        object.getBlocks().put(cell, new KeyedBlockState("minecraft:oak_planks"));
                    } else {
                        cleared.add(cell);
                    }
                }
            }
        }
        ObjectFixture fixture = new ObjectFixture(List.of("minecraft:chests/simple_dungeon"), null, "keeper", List.of());
        object.setDetails(ObjectDetails.baked(null, Map.of(chest, fixture), cleared, List.of(), false));
        List<IrisBlockVector> blocks = new ArrayList<>();
        object.getBlocks().keys().forEach(blocks::add);
        Map<Integer, PlacementContents.Source> held = Map.of(blocks.indexOf(chest), new PlacementContents.Source(chest, null, fixture));

        for (double[] angle : new double[][]{{0D, 45D, 0D}, {0D, 30D, 0D}, {20D, 45D, 0D}, {0D, 60D, 15D}}) {
            PlacementContents exported = PlacementContents.resampled(object.getDetails(), held, resampler(blocks), resampler(cleared),
                    angle[0], angle[1], angle[2]).contents();
            ObjectPlacementBake bake = ObjectPlacementBake.of(object, kernel(angle[0], angle[1], angle[2]), false, null);

            assertTrue(exported.cleared().length > 0);
            assertCells(exported.cleared(), bake.cleared());
            assertEquals(exported.fixtures(), bake.fixtures());
        }
    }

    @Test
    public void laterChangesToTheObjectDoNotReachAFinishedBake() {
        IrisBlockVector cell = new IrisBlockVector(1, 0, 0);
        IrisObject object = clearing();
        object.setDetails(new ObjectDetails(null, Map.of(), List.of(cell), List.of(), false));
        ObjectPlacementBake quarter = ObjectPlacementBake.of(object, kernel(0D, 90D, 0D), false, null);
        ObjectPlacementBake half = ObjectPlacementBake.of(object, kernel(0D, 180D, 0D), false, null);

        cell.setX(40D);
        assertSame(quarter, ObjectPlacementBake.of(object, kernel(0D, 90D, 0D), false, null));
        assertCells(new int[]{0, 0, -1}, quarter.cleared());
        assertCells(new int[]{-1, 0, 0}, half.cleared());

        object.getBlocks().put(new IrisBlockVector(3, 0, 0), new KeyedBlockState("minecraft:dirt"));
        object.setDetails(new ObjectDetails(null, Map.of(), List.of(new IrisBlockVector(2, 0, 0)), List.of(), false));
        ObjectPlacementBake changed = ObjectPlacementBake.of(object, kernel(0D, 90D, 0D), false, null);
        assertNotSame(quarter, changed);
        assertCells(new int[]{0, 0, -2}, changed.cleared());
        assertCells(new int[]{0, 0, -1}, quarter.cleared());
        assertEquals(1, quarter.count());
        assertEquals(2, changed.count());
    }

    @Test
    public void longObjectsKeepEveryOffset() {
        Map<Integer, Class<?>> storageBySpan = Map.of(255, byte[].class, 256, char[].class, 65_535, char[].class, 65_536, int[].class);
        storageBySpan.forEach((span, storage) -> {
            int start = -span / 2;
            IrisBlockVector first = new IrisBlockVector(start, 0, 0);
            IrisBlockVector last = new IrisBlockVector(start + span, 1, -2);
            IrisObject object = new IrisObject(span + 1, 2, 3);
            object.getBlocks().put(first, new KeyedBlockState("minecraft:stone"));
            object.getBlocks().put(last, new KeyedBlockState("minecraft:stone"));
            object.setDetails(ObjectDetails.baked(null, Map.of(), List.of(first, last), List.of(), false));
            ObjectPlacementBake bake = ObjectPlacementBake.of(object, kernel(0D, 90D, 0D), false, null);

            int[] expected = {0, 0, -start, -2, 1, -start - span};
            assertCells(expected, bake.cleared());
            assertEquals(storage, PackedOffsetsTest.storage(bake.cleared()));
            for (int index = 0; index < 2; index++) {
                assertEquals(expected[index * 3], bake.offsetX(index));
                assertEquals(expected[index * 3 + 1], bake.offsetY(index));
                assertEquals(expected[index * 3 + 2], bake.offsetZ(index));
            }
        });
    }

    @Test
    public void equalAttachmentsShareOneInstanceInTheOrderOfTheirSupports() {
        IrisObject object = new IrisObject(3, 3, 3);
        Map<IrisBlockVector, IrisBlockVector> supports = new LinkedHashMap<>();
        for (int x = 1; x >= 0; x--) {
            IrisBlockVector stone = new IrisBlockVector(x, 0, 0);
            IrisBlockVector flower = new IrisBlockVector(x, 1, 0);
            object.getBlocks().put(stone, new KeyedBlockState("minecraft:stone"));
            object.getBlocks().put(flower, new KeyedBlockState("minecraft:poppy"));
            supports.put(flower, stone);
        }
        object.setAttachmentSupports(supports);
        Map<Integer, ObjectPlacementBake.Attachment> attachments = ObjectPlacementBake.of(object, kernel(0D, 90D, 0D), false, null).attachments();

        assertEquals(List.of(3, 1), List.copyOf(attachments.keySet()));
        assertEquals(new ObjectPlacementBake.Attachment(0, -1, 0, false), attachments.get(1));
        assertSame(attachments.get(1), attachments.get(3));
    }

    /** One block at 0, -2, 0 and the cells to empty. */
    private static IrisObject clearing(IrisBlockVector... cells) {
        IrisObject object = new IrisObject(5, 5, 5);
        object.getBlocks().put(new IrisBlockVector(0, -2, 0), new KeyedBlockState("minecraft:stone"));
        object.setDetails(ObjectDetails.baked(null, Map.of(), List.of(cells), List.of(), false));
        return object;
    }

    private static SpinKernel kernel(double x, double y, double z) {
        return new SpinKernel(IrisObjectRotation.of(x, y, z), 0, 0, 0);
    }

    private static RotationResampler resampler(List<IrisBlockVector> cells) {
        return RotationResampler.of("test", cells.stream().mapToInt(IrisBlockVector::getBlockX).toArray(),
                cells.stream().mapToInt(IrisBlockVector::getBlockY).toArray(),
                cells.stream().mapToInt(IrisBlockVector::getBlockZ).toArray());
    }

    private static void assertCells(int[] expected, PackedOffsets actual) {
        int[] cells = new int[actual.count() * 3];
        for (int cell = 0; cell < actual.count(); cell++) {
            cells[cell * 3] = actual.x(cell);
            cells[cell * 3 + 1] = actual.y(cell);
            cells[cell * 3 + 2] = actual.z(cell);
        }
        assertArrayEquals(expected, cells);
    }

    private static void assertResampled(IrisObject object, SpinKernel spin, IrisBlockVector translate, ObjectPlacementBake bake) {
        double[] exact = bake.exact(object, spin);
        Set<Long> forward = new HashSet<>();
        for (IrisBlockVector source : object.getBlocks().keys()) {
            IrisBlockVector moved = source.clone();
            spin.rotate(moved);
            moved.add(translate);
            forward.add(cell((int) Math.round(moved.getX()), (int) Math.round(moved.getY()), (int) Math.round(moved.getZ())));
        }
        Set<Long> covered = new HashSet<>();
        Set<Long> sampled = new HashSet<>();
        for (int index = 0; index < bake.count(); index++) {
            long target = cell(bake.offsetX(index), bake.offsetY(index), bake.offsetZ(index));
            assertTrue(covered.add(target));
            IrisBlockVector inverse = new IrisBlockVector(bake.offsetX(index), bake.offsetY(index), bake.offsetZ(index));
            inverse.subtract(translate);
            spin.inverseRotate(inverse);
            IrisBlockVector nearest = new IrisBlockVector((int) Math.round(inverse.getX()), (int) Math.round(inverse.getY()),
                    (int) Math.round(inverse.getZ()));
            NativeBlockState state = bake.palette()[bake.paletteIndex(index)];
            NativeBlockState nearestState = object.getBlocks().get(nearest);
            if (nearestState != null) {
                assertSame(nearestState, state);
                sampled.add(cell(nearest.getBlockX(), nearest.getBlockY(), nearest.getBlockZ()));
            } else {
                assertTrue(forward.contains(target));
            }
            assertEquals(bake.offsetY(index), bake.layerY(index));
            assertEquals(bake.offsetX(index), exact[index * 3], 0D);
            assertEquals(bake.offsetY(index), exact[index * 3 + 1], 0D);
            assertEquals(bake.offsetZ(index), exact[index * 3 + 2], 0D);
        }
        for (IrisBlockVector source : object.getBlocks().keys()) {
            IrisBlockVector moved = source.clone();
            spin.rotate(moved);
            moved.add(translate);
            assertTrue(sampled.contains(cell(source.getBlockX(), source.getBlockY(), source.getBlockZ()))
                    || covered.contains(cell((int) Math.round(moved.getX()), (int) Math.round(moved.getY()),
                    (int) Math.round(moved.getZ()))));
        }
    }

    private static void assertSolidCoverage(ObjectPlacementBake bake, int degrees, int radius, int height, Interior interior) {
        Map<Long, Integer> covered = new HashMap<>();
        for (int index = 0; index < bake.count(); index++) {
            covered.merge(cell(bake.offsetX(index), bake.offsetY(index), bake.offsetZ(index)), 1, Integer::sum);
        }
        double cos = Math.cos(Math.toRadians(degrees));
        double sin = Math.sin(Math.toRadians(degrees));
        int reach = radius * 2;
        for (int y = 0; y < height; y++) {
            for (int x = -reach; x <= reach; x++) {
                for (int z = -reach; z <= reach; z++) {
                    int writes = covered.getOrDefault(cell(x, y, z), 0);
                    assertTrue(degrees + " degrees wrote cell " + x + "," + y + "," + z + " " + writes + " times", writes <= 1);
                    if (interior.contains(cos * x - sin * z, sin * x + cos * z)) {
                        assertEquals(degrees + " degrees left a hole at " + x + "," + y + "," + z, 1, writes);
                    }
                }
            }
        }
    }

    private static long cell(int x, int y, int z) {
        return (((long) x & 0x1FFFFFL) << 42) | (((long) y & 0x1FFFFFL) << 21) | ((long) z & 0x1FFFFFL);
    }

    private static IrisObjectRotation yawRotation(double interval) {
        IrisObjectRotation rotation = new IrisObjectRotation();
        rotation.setYAxis(new IrisAxisRotationClamp(true, false, 0D, 0D, interval));
        return rotation;
    }

    private static IrisObject leafDisc(int radius, int height) {
        IrisObject object = new IrisObject(radius * 2 + 1, height, radius * 2 + 1);
        KeyedBlockState leaves = new KeyedBlockState("minecraft:oak_leaves[distance=1,persistent=true]");
        for (int y = 0; y < height; y++) {
            for (int x = -radius; x <= radius; x++) {
                for (int z = -radius; z <= radius; z++) {
                    if (x * x + z * z <= radius * radius) {
                        object.getBlocks().put(new IrisBlockVector(x, y, z), leaves);
                    }
                }
            }
        }
        return object;
    }

    private static IrisObject leafBox(int half, int height) {
        IrisObject object = new IrisObject(half * 2 + 1, height, half * 2 + 1);
        KeyedBlockState leaves = new KeyedBlockState("minecraft:oak_leaves[distance=1,persistent=true]");
        for (int y = 0; y < height; y++) {
            for (int x = -half; x <= half; x++) {
                for (int z = -half; z <= half; z++) {
                    object.getBlocks().put(new IrisBlockVector(x, y, z), leaves);
                }
            }
        }
        return object;
    }

    private interface Interior {
        boolean contains(double x, double z);
    }

    private static void assertTransformed(IrisObject object, SpinKernel spin, boolean ceilingHang, IrisBlockVector translate,
                                          ObjectPlacementBake bake) {
        double[] exact = bake.exact(object, spin);
        int index = 0;
        for (IrisBlockVector source : object.getBlocks().keys()) {
            IrisBlockVector expected = source.clone();
            spin.rotate(expected);
            if (ceilingHang) {
                expected.setY(-expected.getBlockY());
            }
            if (translate != null) {
                expected.add(translate);
            }
            assertEquals((int) Math.round(expected.getX()), bake.offsetX(index));
            assertEquals((int) Math.round(expected.getY()), bake.offsetY(index));
            assertEquals((int) Math.round(expected.getZ()), bake.offsetZ(index));
            assertEquals(expected.getBlockY(), bake.layerY(index));
            assertEquals(expected.getX(), exact[index * 3], 0D);
            assertEquals(expected.getY(), exact[index * 3 + 1], 0D);
            assertEquals(expected.getZ(), exact[index * 3 + 2], 0D);
            index++;
        }
        assertEquals(bake.count(), index);
    }

    private static IrisObject object() {
        IrisObject object = new IrisObject(5, 5, 5);
        KeyedBlockState stone = new KeyedBlockState("minecraft:stone");
        object.getBlocks().put(new IrisBlockVector(-2, 0, 1), stone);
        object.getBlocks().put(new IrisBlockVector(0, -1, 2), stone);
        object.getBlocks().put(new IrisBlockVector(2, 2, -2), new KeyedBlockState("minecraft:oak_log[axis=y]"));
        return object;
    }
}
