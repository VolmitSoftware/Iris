package art.arcane.iris.probe;

import art.arcane.iris.generation.noise.NoiseStyle;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class StudioServerTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final BlockingQueue<String> answers = new LinkedBlockingQueue<>();
    private final List<FakeWorld> worlds = new ArrayList<>();
    private StudioServer server;

    private void start() throws IOException {
        folder.newFolder("home");
        server = new StudioServer(new StudioFolder(folder.getRoot().toPath()), (place, dimension, seed) -> {
            FakeWorld world = new FakeWorld(dimension, seed);
            worlds.add(world);
            return world;
        }, answers::add);
    }

    private void open(String name, long seed) throws IOException {
        server.accept("open " + name + " " + Base64.getUrlEncoder().encodeToString("my world".getBytes(StandardCharsets.UTF_8)) + " " + seed);
    }

    private String next() throws InterruptedException {
        return answers.poll(10, TimeUnit.SECONDS);
    }

    private String result(String view) throws IOException {
        return Files.readString(folder.getRoot().toPath().resolve(view).resolve(StudioJob.RESULT));
    }

    @Test
    public void allViewsShareOneWorld() throws Exception {
        start();
        open("w1", 42);
        assertEquals("STUDIO_LOADED w1", next());
        server.accept("run v1 say one");
        assertEquals("STUDIO_READY v1", next());
        server.accept("run v2 say two");
        assertEquals("STUDIO_READY v2", next());
        server.accept("run v2 same");
        assertEquals("STUDIO_UNCHANGED v2", next());

        assertEquals("one", result("v1"));
        assertEquals("two", result("v2"));
        assertEquals(1, worlds.size());
        assertEquals("my world", worlds.getFirst().dimension);
        assertEquals(42, worlds.getFirst().seed);
    }

    @Test
    public void aStopEndsOneRequestAndTheNextStartsAtOnce() throws Exception {
        start();
        open("w1", 1);
        assertEquals("STUDIO_LOADED w1", next());
        server.accept("run v1 hold late");
        assertTrue(worlds.getFirst().holding.await(10, TimeUnit.SECONDS));
        server.accept("stop v1");
        assertEquals("STUDIO_STOPPED v1", next());
        server.accept("run v1 say new");
        assertEquals("STUDIO_READY v1", next());

        worlds.getFirst().release.countDown();
        assertTrue(worlds.getFirst().ended.await(10, TimeUnit.SECONDS));
        assertEquals("new", result("v1"));
        server.accept("stop v1");
        server.accept("run v1 say last");
        assertEquals("STUDIO_READY v1", next());
    }

    @Test
    public void aPartWaitsUntilTheOneBeforeIsRead() throws Exception {
        start();
        open("w1", 1);
        assertEquals("STUDIO_LOADED w1", next());
        server.accept("run v1 parts");
        assertEquals("STUDIO_PART v1", next());
        assertEquals("1", result("v1"));
        assertNull(answers.poll(100, TimeUnit.MILLISECONDS));
        server.accept("more v1");
        assertEquals("STUDIO_PART v1", next());
        assertEquals("2", result("v1"));
        server.accept("more v1");
        assertEquals("STUDIO_READY v1", next());
        assertEquals("3", result("v1"));

        server.accept("more v1");
        server.accept("run v1 parts");
        assertEquals("STUDIO_PART v1", next());
        server.accept("stop v1");
        assertEquals("STUDIO_STOPPED v1", next());
        assertTrue(worlds.getFirst().ended.await(10, TimeUnit.SECONDS));
        assertEquals("1", result("v1"));
    }

    @Test
    public void aNewWorldStopsTheOldOneFirst() throws Exception {
        start();
        open("w1", 1);
        assertEquals("STUDIO_LOADED w1", next());
        server.accept("run v1 hold late");
        assertTrue(worlds.getFirst().holding.await(10, TimeUnit.SECONDS));
        worlds.getFirst().release.countDown();
        open("w2", 2);
        assertEquals("STUDIO_STOPPED v1", next());
        assertEquals("STUDIO_LOADED w2", next());
        assertTrue(worlds.getFirst().closed);
        server.accept("run v1 say second");
        assertEquals("STUDIO_READY v1", next());
        assertEquals(2, worlds.size());
        assertFalse(worlds.getLast().closed);
    }

    @Test
    public void aFailureNamesItsReasonAndKeepsTheProcess() throws Exception {
        start();
        open("w1", 1);
        assertEquals("STUDIO_LOADED w1", next());
        server.accept("run v1 break");
        assertFailure("STUDIO_FAILED v1", next(), "no such view");
        server.accept("run v1 say fine");
        assertEquals("STUDIO_READY v1", next());

        server.accept("run v1 region");
        assertFailure("STUDIO_FAILED v1", next(), "no such view");
        assertFailure("STUDIO_FAILED w1", next(), "no such view");
        open("w2", 1);
        assertEquals("STUDIO_LOADED w2", next());
    }

    @Test
    public void anEditThatLeavesTheBlocksKeepsTheWorld() throws Exception {
        start();
        open("w1", 1);
        assertEquals("STUDIO_LOADED w1", next());
        server.accept("run v1 hold late");
        assertTrue(worlds.getFirst().holding.await(10, TimeUnit.SECONDS));
        open("w2", 1);
        assertEquals("STUDIO_STOPPED v1", next());
        assertEquals("STUDIO_LOADED w2", next());
        server.accept("run v1 say second");
        assertEquals("STUDIO_READY v1", next());
        worlds.getFirst().release.countDown();

        assertEquals(1, worlds.size());
        assertFalse(worlds.getFirst().closed);
    }

    @Test
    public void aWorldThatFailedIsNotKept() throws Exception {
        start();
        open("w1", 1);
        assertEquals("STUDIO_LOADED w1", next());
        server.accept("run v1 region");
        assertFailure("STUDIO_FAILED v1", next(), "no such view");
        assertFailure("STUDIO_FAILED w1", next(), "no such view");
        open("w2", 1);
        assertEquals("STUDIO_LOADED w2", next());
        assertEquals(2, worlds.size());
        assertTrue(worlds.getFirst().closed);
    }

    @Test
    public void aRefusedPackFailsTheRequestAndKeepsTheWorld() throws Exception {
        start();
        open("w1", 1);
        assertEquals("STUDIO_LOADED w1", next());
        server.accept("run v1 refused");
        assertFailure("STUDIO_FAILED v1", next(), "pack error: loot/a.json");
        open("w2", 1);
        assertEquals("STUDIO_LOADED w2", next());
        assertEquals(1, worlds.size());
    }

    @Test
    public void aWorldGetsReadyAheadOfItsViews() throws Exception {
        start();
        server.accept("warm");
        open("w1", 1);
        server.accept("warm");
        assertEquals("STUDIO_LOADED w1", next());
        assertTrue(worlds.getFirst().warm.await(10, TimeUnit.SECONDS));
    }

    @Test
    public void aWorldThatDoesNotOpenIsReported() throws Exception {
        start();
        open("w1", FakeWorld.BROKEN);
        assertFailure("STUDIO_FAILED w1", next(), "pack error");
        open("w2", 1);
        assertEquals("STUDIO_LOADED w2", next());
    }

    @Test
    public void aClosedServerAnswersThatNoWorldIsOpen() throws Exception {
        start();
        open("w1", 1);
        assertEquals("STUDIO_LOADED w1", next());
        server.accept("close");
        server.accept("run v1 say late");
        assertFailure("STUDIO_FAILED v1", next(), "No world is open");
        open("w2", 1);
        assertEquals("STUDIO_LOADED w2", next());
        assertTrue(worlds.getFirst().closed);
    }

    @Test
    public void mapsNeedNoWorld() throws Exception {
        start();
        ByteBuffer styles = maps(9, 1);
        assertEquals(0, styles.get());
        assertEquals(NoiseStyle.values().length, styles.getInt());
        assertEquals(NoiseStyle.values()[0].name(), text(styles));

        ByteBuffer problem = maps(-2, 8, "biomes/gone.json");
        assertEquals(1, problem.get());
        assertEquals(List.of("biomes/gone.json", "", "The pack has no file biomes/gone.json"), List.of(text(problem), text(problem), text(problem)));

        ByteBuffer unknown = maps(9, 77);
        assertEquals(1, unknown.get());
        assertEquals(List.of("", "", "Unknown operation 77"), List.of(text(unknown), text(unknown), text(unknown)));
    }

    /** The answer behind the number of the pack. */
    private ByteBuffer maps(int pack, int operation, String... texts) throws Exception {
        ByteBuffer request = ByteBuffer.allocate(1000).order(ByteOrder.LITTLE_ENDIAN).putInt(pack).put((byte) operation);
        for (String text : texts) {
            byte[] encoded = text.getBytes(StandardCharsets.UTF_8);
            request.putInt(encoded.length).put(encoded);
        }
        server.accept("maps " + Base64.getEncoder().encodeToString(Arrays.copyOf(request.array(), request.position())));
        String[] answer = next().split(" ");
        assertEquals(List.of("STUDIO_MAPS", 2), List.of(answer[0], answer.length));
        ByteBuffer read = ByteBuffer.wrap(Base64.getDecoder().decode(answer[1])).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(pack, read.getInt());
        return read;
    }

    private static String text(ByteBuffer in) {
        byte[] encoded = new byte[in.getInt()];
        in.get(encoded);
        return new String(encoded, StandardCharsets.UTF_8);
    }

    private static void assertFailure(String start, String line, String reason) {
        assertTrue(line, line.startsWith(start + " "));
        String trace = new String(Base64.getDecoder().decode(line.substring(start.length() + 1)), StandardCharsets.UTF_8);
        assertTrue(trace, trace.contains(reason));
    }

    private static final class FakeWorld implements StudioServer.World {
        private static final long BROKEN = -1;
        private final String dimension;
        private final long seed;
        private final CountDownLatch holding = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final CountDownLatch ended = new CountDownLatch(1);
        private final CountDownLatch warm = new CountDownLatch(1);
        private volatile boolean closed;

        private FakeWorld(String dimension, long seed) {
            this.dimension = dimension;
            this.seed = seed;
        }

        @Override
        public void open(Runnable loaded, Consumer<String> progress) {
            if (seed == BROKEN) {
                throw new IllegalStateException("pack error: biomes/a.json");
            }
            loaded.run();
        }

        @Override
        public boolean serve(String[] request, StudioJob job) throws Exception {
            switch (request[0]) {
                case "say" -> job.publish(out -> out.write(request[1].getBytes(StandardCharsets.UTF_8)));
                case "parts" -> {
                    try {
                        for (int part = 1; part <= 3; part++) {
                            job.awaitRead();
                            int number = part;
                            job.publish(out -> out.write('0' + number));
                            if (part < 3) {
                                job.part();
                            }
                        }
                    } catch (CancellationException stopped) {
                        ended.countDown();
                        throw stopped;
                    }
                }
                case "same" -> {
                    return false;
                }
                case "hold" -> {
                    holding.countDown();
                    release.await();
                    try {
                        job.publish(out -> out.write(request[1].getBytes(StandardCharsets.UTF_8)));
                    } catch (CancellationException stopped) {
                        ended.countDown();
                        throw stopped;
                    }
                }
                case "refused" -> {
                    job.refuse(new IllegalStateException("pack error: loot/a.json"));
                    job.check();
                }
                default -> throw new IllegalArgumentException("no such view");
            }
            return true;
        }

        @Override
        public boolean reopen(Path folder, String dimension, long seed, Runnable loaded, Consumer<String> progress) {
            if (seed != this.seed) {
                return false;
            }
            loaded.run();
            return true;
        }

        @Override
        public void warm() {
            warm.countDown();
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
