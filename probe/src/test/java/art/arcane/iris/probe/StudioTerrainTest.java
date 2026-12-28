package art.arcane.iris.probe;

import art.arcane.iris.generation.chunk.SectionBuffer;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.hydrology.engine.HydrologyPregeneration;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.mantle.ChunkArea;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineTarget;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.InOrder;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public final class StudioTerrainTest {
    private static final int HEIGHT = 48;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final NativeBlockState stone = StubPlatform.blockStateForTest("minecraft:stone");
    private final NativeBlockState log = StubPlatform.blockStateForTest("minecraft:oak_log");
    private final NativeBlockState air = StubPlatform.blockStateForTest("minecraft:air");
    private final LinkedBlockingQueue<Boolean> parts = new LinkedBlockingQueue<>();

    private StudioJob job() {
        return new StudioJob(new StudioJob.View(folder.getRoot().toPath()), message -> {
        }, () -> parts.add(true));
    }

    @Test
    public void regionStartsOnHalfARegionFile() {
        assertEquals(-16, StudioRegion.corner(-16, 32));
        assertEquals(-16, StudioRegion.corner(-1, 32));
        assertEquals(64, StudioRegion.corner(79, 32));
        assertEquals(-8, StudioRegion.corner(-1, 8));
        assertEquals(4, StudioRegion.corner(7, 4));
    }

    @Test
    public void riversReachEveryRegionFileOfTheSquare() throws Exception {
        World world = new World();
        StudioJob job = job();
        CompletableFuture<Void> done = CompletableFuture.runAsync(() -> run(() -> new StudioTerrain(-16, 16, job)
                .generate(world.engine, new StudioPools(), square -> {
                })));
        assertNotNull(parts.poll(10, TimeUnit.SECONDS));
        job.stop();
        assertThrows(ExecutionException.class, () -> done.get(10, TimeUnit.SECONDS));
        verify(world.rivers).bound(-1, 0, 0, 1);
    }

    @Test
    public void columnsWriteTheSameChunkAgain() {
        Random random = new Random(7);
        SectionBuffer blocks = new SectionBuffer(HEIGHT);
        for (int column = 0; column < 255; column++) {
            for (int y = 0; y < HEIGHT; y++) {
                NativeBlockState[] states = {null, air, stone, log};
                blocks.setRaw(column >> 4, y, column & 15, y / 9 % 2 == 0 ? states[random.nextInt(4)] : null);
            }
        }
        StudioColumns columns = StudioColumns.of(blocks);
        SectionBuffer again = new SectionBuffer(HEIGHT);
        columns.restore(again);
        StudioRegion.Tile named = columns.named();

        int run = -1;
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                assertEquals(blocks.highestStoredY(x, z), again.highestStoredY(x, z));
                for (int y = 0; y < HEIGHT; y++) {
                    assertSame(blocks.getStoredRaw(x, y, z), again.getStoredRaw(x, y, z));
                    NativeBlockState state = blocks.getStoredRaw(x, y, z);
                    if (run + 1 < named.runs().length && (named.runs()[run + 1] & 65535) == y) {
                        run++;
                    }
                    assertEquals(state == null ? "minecraft:air" : state.key(), named.names()[named.runs()[run] >>> 16]);
                }
            }
        }
        assertEquals(named.runs().length - 1, run);
        assertEquals(Set.copyOf(List.of(named.names())).size(), named.names().length);
    }

    @Test
    public void aSquareReadsBackWhatItWrote() throws IOException {
        StudioRegion.Tile[] tiles = new StudioRegion.Tile[64];
        for (int i = 0; i < tiles.length; i++) {
            SectionBuffer blocks = new SectionBuffer(HEIGHT);
            blocks.fillColumnRun(i % 16, 3, 0, i % 40, i % 2 == 0 ? stone : log);
            tiles[i] = StudioColumns.of(blocks).named();
        }
        byte[] bytes = StudioRegion.encode(8, -16, -64, HEIGHT, 8, tiles);

        StudioRegion.Square square = StudioRegion.decode(bytes);

        assertEquals(List.of(8, -16, -64, HEIGHT, 8), List.of(square.cx(), square.cz(), square.minHeight(), square.height(), square.size()));
        assertArrayEquals(bytes, StudioRegion.encode(8, -16, -64, HEIGHT, 8, square.tiles()));
    }

    @Test
    public void theLandOfAllChunksComesBeforeWhatStandsOnIt() throws Exception {
        World world = new World();
        StudioJob job = job();
        StudioTerrain terrain = new StudioTerrain(32, -32, job);
        List<StudioRegion.Square> kept = Collections.synchronizedList(new ArrayList<>());
        CompletableFuture<Void> done = CompletableFuture.runAsync(() -> run(() -> terrain.generate(world.engine, new StudioPools(), kept::add)));
        Set<Integer> land = new HashSet<>();
        Set<Integer> complete = new HashSet<>();
        while (complete.size() < 1024) {
            while (parts.poll(20, TimeUnit.MILLISECONDS) == null && !done.isDone()) {
                Thread.onSpinWait();
            }
            Part part = part();
            for (int i = 0; i < part.places.length; i++) {
                int place = part.places[i] & 1023;
                boolean finished = (part.places[i] & StudioTerrain.COMPLETE) != 0;
                assertTrue(finished ? complete.add(place) : land.add(place) && !complete.contains(place));
                assertEquals(finished ? "minecraft:oak_log" : "minecraft:air", part.above(i));
            }
            job.read();
        }
        done.get(10, TimeUnit.SECONDS);

        assertEquals(16, kept.size());
        assertEquals(1024, kept.stream().mapToInt(square -> square.tiles().length).sum());
        assertEquals(1024, world.lands.size());
        assertTrue(world.landsBeforeContent >= 1024 - Runtime.getRuntime().availableProcessors());
        List<String> first = world.order.subList(0, 256);
        long centre = IntStream.range(0, 64).filter(i -> first.contains(44 + i / 8 + "," + (i % 8 - 20))).count();
        // Each worker may still hold one of them.
        assertTrue(centre >= 64 - Runtime.getRuntime().availableProcessors());
        assertTrue(world.order.indexOf("32,-32") > 896);
        InOrder order = inOrder(world.rivers);
        order.verify(world.rivers).bound(1, -1, 1, -1);
        order.verify(world.rivers).demand(1, -1, 1);
        order.verify(world.rivers).demand(1, -1, 2);
        order.verify(world.rivers).close();
    }

    @Test
    public void keptGroupsShowAtOnceAndAreNotGeneratedAgain() throws Exception {
        World world = new World();
        StudioJob job = job();
        StudioTerrain terrain = new StudioTerrain(32, -32, job);
        StudioRegion.Tile[] tiles = new StudioRegion.Tile[64];
        SectionBuffer blocks = new SectionBuffer(HEIGHT);
        blocks.fillColumnRun(0, 0, 0, 4, stone);
        Arrays.fill(tiles, StudioColumns.of(blocks).named());
        assertFalse(terrain.started());
        terrain.put(new StudioRegion.Square(40, -8, -64, HEIGHT, 8, tiles));

        assertTrue(terrain.started() && terrain.missing());
        terrain.preview();
        assertEquals(64, part().places.length);
        assertTrue(Arrays.stream(part().places).allMatch(place -> place >= StudioTerrain.COMPLETE + 8 * 32 + 24));

        List<StudioRegion.Square> kept = Collections.synchronizedList(new ArrayList<>());
        CompletableFuture<Void> done = CompletableFuture.runAsync(() -> run(() -> terrain.generate(world.engine, new StudioPools(), kept::add)));
        while (!done.isDone()) {
            job.read();
            Thread.sleep(1);
        }
        done.get();
        assertEquals(960, world.lands.size());
        assertEquals(15, kept.size());
        assertFalse(terrain.missing());
    }

    @Test
    public void contentFillsTheTimeUntilTheRimHasItsRivers() throws Exception {
        World world = new World();
        CompletableFuture<Void> far = new CompletableFuture<>();
        when(world.rivers.demand(1, -1, 2)).thenReturn(far);
        StudioJob job = job();
        CompletableFuture<Void> done = CompletableFuture.runAsync(() -> run(() -> new StudioTerrain(32, -32, job)
                .generate(world.engine, new StudioPools(), square -> {
                })));
        int finished = 0;
        // The last few chunks inside the rim may stay behind for the next part.
        for (boolean first = true; finished <= 884; first = false) {
            if (!first) {
                job.read();
            }
            assertNotNull(parts.poll(10, TimeUnit.SECONDS));
            finished += (int) Arrays.stream(part().places).filter(place -> place >= StudioTerrain.COMPLETE).count();
        }
        assertTrue(finished <= 900);
        assertTrue(world.lands.stream().noneMatch(chunk -> chunk.startsWith("32,") || chunk.endsWith(",-1")));
        far.complete(null);
        job.read();
        while (!done.isDone()) {
            if (parts.poll(20, TimeUnit.MILLISECONDS) != null) {
                job.read();
            }
        }
        done.get();
        assertEquals(1024, world.lands.size());
        verify(world.engine).prepareStructures(eq(new ChunkArea(32, -32, 63, -1)), any());
    }

    @Test
    public void aStopEndsTheWaitForRiversAndWithdrawsThem() throws Exception {
        World world = new World();
        CountDownLatch waiting = new CountDownLatch(1);
        when(world.rivers.demand(0, 0, 1)).thenAnswer(invocation -> {
            waiting.countDown();
            return new CompletableFuture<Void>();
        });
        StudioJob job = job();
        CompletableFuture<Void> done = CompletableFuture.runAsync(() -> run(() -> new StudioTerrain(0, 0, job)
                .generate(world.engine, new StudioPools(), square -> {
                })));
        assertTrue(waiting.await(10, TimeUnit.SECONDS));
        job.stop();

        ExecutionException stopped = assertThrows(ExecutionException.class, () -> done.get(10, TimeUnit.SECONDS));
        assertTrue(stopped.getCause() instanceof CancellationException);
        verify(world.rivers).close();
        verify(world.engine, never()).generateLand(anyInt(), anyInt(), any(), any(), any());
    }

    @Test
    public void aStopEndsTheChunksBetweenTwoSteps() throws Exception {
        World world = new World();
        StudioJob job = job();
        CompletableFuture<Void> done = CompletableFuture.runAsync(() -> run(() -> new StudioTerrain(0, 0, job)
                .generate(world.engine, new StudioPools(), square -> {
                })));
        assertTrue(parts.poll(10, TimeUnit.SECONDS));
        world.halt = true;
        job.stop();

        assertThrows(ExecutionException.class, () -> done.get(10, TimeUnit.SECONDS));
        assertTrue(world.late.size() <= Runtime.getRuntime().availableProcessors());
    }

    @Test
    public void aRefusedPackEndsTheRegionWhileTheViewStillReads() throws Exception {
        World world = new World();
        StudioJob job = job();
        CompletableFuture<Void> done = CompletableFuture.runAsync(() -> run(() -> new StudioTerrain(0, 0, job)
                .generate(world.engine, new StudioPools(), square -> {
                })));
        assertNotNull(parts.poll(10, TimeUnit.SECONDS));
        job.refuse(new IllegalStateException("broken pack"));

        ExecutionException refused = assertThrows(ExecutionException.class, () -> done.get(10, TimeUnit.SECONDS));
        assertTrue(refused.getCause() instanceof CancellationException);
    }

    @Test
    public void aFailedChunkEndsTheRegionWithItsReason() throws Exception {
        World world = new World();
        IllegalStateException broken = new IllegalStateException("broken object");
        doAnswer(invocation -> {
            throw broken;
        }).when(world.engine).generateContent(any(), any(), any());
        StudioJob job = job();
        CompletableFuture<Void> done = CompletableFuture.runAsync(() -> run(() -> new StudioTerrain(0, 0, job)
                .generate(world.engine, new StudioPools(), square -> {
                })));
        while (!done.isDone()) {
            job.read();
            Thread.sleep(1);
        }
        ExecutionException failed = assertThrows(ExecutionException.class, done::get);
        Throwable reason = failed;
        while (reason.getCause() != null) {
            reason = reason.getCause();
        }
        assertSame(broken, reason);
    }

    private interface Step {
        void run() throws Exception;
    }

    private static void run(Step step) {
        try {
            step.run();
        } catch (RuntimeException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    private Part part() throws IOException {
        Path file = folder.getRoot().toPath().resolve(StudioJob.RESULT);
        ByteBuffer in = ByteBuffer.wrap(Files.readAllBytes(file));
        assertEquals(StudioTerrain.MAGIC, in.getInt());
        in.getInt();
        in.getInt();
        in.getInt();
        assertEquals(HEIGHT, in.getShort());
        int[] places = new int[in.getShort()];
        int[] lengths = new int[places.length];
        String[] names = new String[in.getInt()];
        for (int i = 0; i < names.length; i++) {
            byte[] name = new byte[in.getShort()];
            in.get(name);
            names[i] = new String(name, StandardCharsets.UTF_8);
        }
        int total = 0;
        for (int i = 0; i < places.length; i++) {
            places[i] = in.getInt();
            lengths[i] = in.getInt();
            total += lengths[i];
        }
        assertEquals(total * 4, in.remaining());
        int[] runs = new int[total];
        in.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(runs);
        return new Part(places, lengths, names, runs);
    }

    private record Part(int[] places, int[] lengths, String[] names, int[] runs) {
        /** The block over the ground in the first column of a chunk. */
        private String above(int chunk) {
            int start = Arrays.stream(lengths, 0, chunk).sum();
            return names[runs[start + 1] >>> 16];
        }
    }

    /** Stone in every column, with a log on top as its content. */
    private final class World {
        private final Engine engine = mock(Engine.class);
        private final HydrologyPregeneration rivers = mock(HydrologyPregeneration.class);
        private final Set<String> lands = Collections.synchronizedSet(new HashSet<>());
        private final List<String> order = Collections.synchronizedList(new ArrayList<>());
        private final List<String> late = Collections.synchronizedList(new ArrayList<>());
        private volatile int landsBeforeContent = Integer.MAX_VALUE;
        private volatile boolean halt;

        private World() throws Exception {
            IrisComplex complex = mock(IrisComplex.class);
            HydrologyRuntime water = mock(HydrologyRuntime.class);
            EngineTarget target = mock(EngineTarget.class);
            when(engine.getComplex()).thenReturn(complex);
            when(complex.getHydrologyRuntime()).thenReturn(water);
            when(water.openPregeneration()).thenReturn(rivers);
            when(rivers.demand(anyInt(), anyInt(), anyInt())).thenReturn(CompletableFuture.completedFuture(null));
            when(engine.getTarget()).thenReturn(target);
            when(target.getHeight()).thenReturn(HEIGHT);
            when(engine.getMinHeight()).thenReturn(-64);
            IrisDimension dimension = mock(IrisDimension.class);
            when(engine.getDimension()).thenReturn(dimension);
            ChunkContext context = mock(ChunkContext.class);
            doAnswer(invocation -> {
                String chunk = (int) invocation.getArgument(0) / 16 + "," + Math.floorDiv((int) invocation.getArgument(1), 16);
                if (halt) {
                    late.add(chunk);
                }
                order.add(chunk);
                assertTrue(lands.add(chunk));
                SectionBuffer blocks = invocation.getArgument(2);
                for (int column = 0; column < 256; column++) {
                    blocks.fillColumnRun(column >> 4, column & 15, 0, 9, stone);
                }
                return context;
            }).when(engine).generateLand(anyInt(), anyInt(), any(), any(), any());
            doAnswer(invocation -> {
                if (halt) {
                    late.add("content");
                }
                landsBeforeContent = Math.min(landsBeforeContent, lands.size());
                SectionBuffer blocks = invocation.getArgument(1);
                assertSame(stone, blocks.getStoredRaw(3, 9, 4));
                blocks.setRaw(0, 10, 0, log);
                return null;
            }).when(engine).generateContent(any(), any(), any());
        }
    }
}
