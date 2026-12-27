package art.arcane.iris.structure.placement;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class SharedAnswersTest {
    private final SharedAnswers<String, Integer> answers = new SharedAnswers<>(Caffeine.newBuilder().build(), answer -> answer > 0);

    @Test
    public void threadsThatAskTogetherShareOneAnswer() throws Exception {
        AtomicInteger found = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<Integer>> asked = new ArrayList<>();
            asked.add(pool.submit(() -> answers.get("town", true, () -> {
                started.countDown();
                await(go);
                return found.incrementAndGet();
            })));
            await(started);
            for (int thread = 0; thread < 3; thread++) {
                asked.add(pool.submit(() -> answers.get("town", true, found::incrementAndGet)));
            }
            assertEquals("a thread that must not wait finds its own", 1, answers.get("town", false, found::incrementAndGet).intValue());
            go.countDown();
            for (Future<Integer> answer : asked) {
                assertEquals(1, Math.min(1, answer.get(30, TimeUnit.SECONDS)));
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(2, found.get());
    }

    @Test
    public void aFailureIsNeitherKeptNorShared() {
        assertThrows(IllegalStateException.class, () -> answers.get("town", true, () -> {
            throw new IllegalStateException("closed");
        }));

        assertEquals(7, answers.get("town", true, () -> 7).intValue());
    }

    @Test
    public void anAnswerThatIsNotFinalIsNotKept() {
        assertEquals(-1, answers.get("town", true, () -> -1).intValue());
        assertEquals(7, answers.get("town", true, () -> 7).intValue());
        assertEquals(7, answers.get("town", true, () -> 8).intValue());
    }

    @Test
    public void whatIsKeptIsAHitAndWhatIsFoundAMiss() {
        answers.get("town", true, () -> 7);
        answers.get("town", true, () -> 8);
        answers.get("town", false, () -> 8);
        answers.get("fort", false, () -> 9);

        assertEquals(2, answers.meter().hits());
        assertEquals(2, answers.meter().misses());
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }
}
