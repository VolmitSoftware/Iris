package art.arcane.iris.structure.placement;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

public class StartLooksTest {
    private final List<Integer> looked = Collections.synchronizedList(new ArrayList<>());
    private volatile int nearest = Integer.MAX_VALUE;

    @Test
    public void everyStartThatSeemsToStandIsLookedAtOnceTheFirstIsRefused() {
        search(Set.of(), Set.of(1, 2, 3, 4, 5, 6), 1, 2, 3, 4, 5, 6);

        assertEquals("the first alone, as it mostly ends the search", Integer.valueOf(1), looked.getFirst());
        assertEquals(List.of(1, 2, 3, 4, 5, 6), looked.stream().sorted().toList());
    }

    @Test(timeout = 60_000)
    public void looksAreTakenSideBySideOnceAStartIsRefused() {
        CountDownLatch third = new CountDownLatch(1);
        List<Integer> seen = Collections.synchronizedList(new ArrayList<>());
        StartLooks<int[]> looks = new StartLooks<>(chunk -> true, chunk -> true, chunk -> {
            if (chunk[0] == 2) {
                await(third);
            }
            seen.add(chunk[0]);
            if (chunk[0] == 3) {
                third.countDown();
            }
            return false;
        });
        for (int start = 1; start <= 6; start++) {
            looks.add(new int[]{start, 0});
        }
        looks.finish();

        assertEquals(List.of(1, 3, 2), seen.subList(0, 3));
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException stopped) {
            throw new IllegalStateException(stopped);
        }
    }

    @Test
    public void aStartThatIsRuledOutIsNotLookedAtWhenAnotherStands() {
        search(Set.of(5), Set.of(3, 5), 1, 2, 3, 4, 5, 6);

        assertEquals(List.of(3, 5), looked.stream().sorted().toList());
        assertEquals(5, nearest);
    }

    @Test
    public void startsThatAreRuledOutAreLookedAtWhenNothingElseStands() {
        search(Set.of(2, 4), Set.of(3), 1, 2, 3, 4);

        assertEquals("the rest is farther than the one that stands", List.of(3, 1, 2), looked);
        assertEquals(2, nearest);
    }

    @Test
    public void nothingFartherThanTheOneThatStandsIsLookedAt() {
        search(Set.of(1), Set.of(1, 2, 3, 4, 5, 6), 1, 2, 3, 4, 5, 6);

        assertEquals(List.of(1), looked);
    }

    @Test
    public void moreGuessesAreMadeAheadWithEveryStartThatIsRefused() {
        List<Integer> guessedBeforeTheLook = Collections.synchronizedList(new ArrayList<>());
        Set<Integer> guessed = Collections.synchronizedSet(new HashSet<>());
        StartLooks<int[]> looks = new StartLooks<>(chunk -> true, chunk -> {
            guessed.add(chunk[0]);
            return chunk[0] == 1;
        }, chunk -> {
            guessedBeforeTheLook.addAll(guessed);
            return false;
        });
        for (int start = 1; start <= 8; start++) {
            looks.add(new int[]{start, 0});
        }

        assertEquals("the first start mostly ends the search", List.of(1), guessedBeforeTheLook);
        looks.finish();
        assertEquals(8, guessed.size());
    }

    @Test
    public void guessesAreMadeOnThreadsThatEndWithTheGuess() throws InterruptedException {
        Set<Thread> guessing = Collections.synchronizedSet(new HashSet<>());
        StartLooks<int[]> looks = new StartLooks<>(chunk -> true, chunk -> guessing.add(Thread.currentThread()), chunk -> false);
        for (int start = 0; start < 8; start++) {
            looks.add(new int[]{start, 0});
        }
        looks.finish();

        assertEquals(8, guessing.size());
        assertFalse(guessing.contains(Thread.currentThread()));
        for (Thread thread : guessing) {
            thread.join(10_000L);
            assertFalse(thread.isAlive());
        }
    }

    @Test
    public void aGuessThatFailsFailsTheSearch() {
        IllegalStateException broken = new IllegalStateException("no plan");
        StartLooks<int[]> looks = new StartLooks<>(chunk -> true, chunk -> {
            throw broken;
        }, chunk -> false);
        looks.add(new int[]{1, 0});

        assertSame(broken, assertThrows(IllegalStateException.class, looks::finish));
    }

    private void search(Set<Integer> standing, Set<Integer> likely, int... starts) {
        StartLooks<int[]> looks = new StartLooks<>(chunk -> chunk[0] < nearest, chunk -> likely.contains(chunk[0]), chunk -> {
            looked.add(chunk[0]);
            if (!standing.contains(chunk[0])) {
                return false;
            }
            nearest = chunk[0];
            return true;
        });
        for (int start : starts) {
            looks.add(new int[]{start, 0});
        }
        looks.finish();
    }
}
