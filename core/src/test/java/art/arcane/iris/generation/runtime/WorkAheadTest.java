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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.context.IrisContext;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class WorkAheadTest {
    @Test
    public void everyAnswerIsThereWhenItReturns() {
        for (int count : new int[]{2, 3, 200}) {
            Set<Integer> found = ConcurrentHashMap.newKeySet();
            List<Runnable> answers = new ArrayList<>();
            IntStream.range(0, count).forEach(answer -> answers.add(() -> found.add(answer)));

            WorkAhead.find(mock(Engine.class), answers);

            assertEquals(count, found.size());
        }
    }

    @Test
    public void speculativeWorkersShareTheMachineAcrossRegions() {
        assertEquals(1, WorkAhead.regionWorkers(1));
        assertEquals(4, WorkAhead.regionWorkers(4));
        assertEquals(8, WorkAhead.regionWorkers(16));
        assertEquals(8, WorkAhead.regionWorkers(32));
        assertEquals(32, WorkAhead.regionWorkers(256));
    }

    @Test
    public void speculativeWorkersClaimEachAnswerOnceEvenAfterFailures() {
        AtomicIntegerArray calls = new AtomicIntegerArray(8192);
        List<Runnable> answers = new ArrayList<>();
        IntStream.range(0, calls.length()).forEach(index -> answers.add(() -> {
            calls.incrementAndGet(index);
            if (index % 17 == 0) {
                throw new IllegalStateException("answer " + index);
            }
        }));

        WorkAhead.findAll(mock(Engine.class), answers, true);

        for (int index = 0; index < calls.length(); index++) {
            assertEquals(1, calls.get(index));
        }
    }

    @Test
    public void oneThatFailsHoldsUpNoOther() {
        Set<Integer> found = ConcurrentHashMap.newKeySet();
        List<Runnable> answers = new ArrayList<>();
        IntStream.range(0, 20).forEach(answer -> answers.add(() -> {
            if (answer % 3 == 0) {
                throw new IllegalStateException("answer " + answer);
            }
            found.add(answer);
        }));

        WorkAhead.find(mock(Engine.class), answers);

        assertEquals(13, found.size());
    }

    @Test
    public void oneThatIsCancelledHoldsUpNoOther() {
        Set<Integer> found = ConcurrentHashMap.newKeySet();
        List<Runnable> answers = new ArrayList<>();
        IntStream.range(0, 20).forEach(answer -> answers.add(() -> {
            if (answer == 19) {
                throw new CancellationException("answer " + answer);
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(5L));
            found.add(answer);
        }));

        WorkAhead.find(mock(Engine.class), answers);

        assertEquals(19, found.size());
    }

    @Test
    public void theyAreFoundInTheSessionOfTheCaller() {
        Engine engine = mock(Engine.class);
        Set<Long> sessions = ConcurrentHashMap.newKeySet();
        List<Runnable> answers = new ArrayList<>();
        IntStream.range(0, 20).forEach(answer -> answers.add(() -> {
            assertSame(engine, IrisContext.require().getEngine());
            sessions.add(IrisContext.require().getGenerationSessionId());
        }));

        try (IrisContext.Scope contextScope = IrisContext.open(engine, 7L, null)) {
            WorkAhead.find(engine, answers);
        }

        assertEquals(Set.of(7L), sessions);
    }

    @Test
    public void theServerThreadWaitsForNothing() {
        Engine engine = mock(Engine.class);
        IrisComplex complex = mock(IrisComplex.class);
        when(engine.getComplex()).thenReturn(complex);
        when(complex.isPlatformMainThread()).thenReturn(true);
        Set<Integer> found = ConcurrentHashMap.newKeySet();

        WorkAhead.find(engine, List.of(() -> found.add(1), () -> found.add(2)));

        assertEquals(Set.of(), found);
    }
}
