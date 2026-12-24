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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationSessionManager;
import art.arcane.iris.generation.runtime.GenerationTransitionGate;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.testsupport.MantleChunks;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter.SavedChunkMantle;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class RecordedMantlesTest {
    private final Mantle<Matter> current = new MantleChunks(64).mantle();
    private final Mantle<Matter> older = new MantleChunks(64).mantle();
    private final EngineMantle engineMantle = mock(EngineMantle.class);
    private final GenerationTransitionGate gate = new GenerationTransitionGate(true);

    @Test
    public void aChunkOfAnOlderPackIsReadWhereItWasRecorded() throws IOException {
        List<SavedChunkMantle> opened = new ArrayList<>();
        try (RecordedMantles mantles = new RecordedMantles(updatedWorld(opened))) {
            assertSame(current.getChunk(0, 0), read(mantles, 0));
            assertSame(older.getChunk(1, 0), read(mantles, 1));
            assertSame(older.getChunk(2, 0), read(mantles, 2));

            assertFalse(mantles.isOlder(0, 0));
            assertTrue(mantles.isOlder(1, 0));
            verify(opened.get(0), never()).close();
            verify(opened.get(1), never()).close();
            verify(opened.get(2)).close();
        }
        for (SavedChunkMantle saved : opened) {
            verify(saved).close();
        }
    }

    @Test(timeout = 30_000L)
    public void aPackUpdateThatWaitsForItDoesNotHoldItUp() throws Exception {
        CompletableFuture<Void> updated;
        try (RecordedMantles mantles = new RecordedMantles(updatedWorld(new ArrayList<>()))) {
            read(mantles, 0);
            updated = CompletableFuture.runAsync(() -> gate.beginTransition(20_000L).close());
            while (gate.tryEnter().map(entered -> {
                entered.close();
                return true;
            }).orElse(false)) {
                Thread.onSpinWait();
            }
            read(mantles, 1);
            assertFalse(updated.isDone());
        }
        updated.get(20, TimeUnit.SECONDS);
    }

    @Test
    public void oneThatCanNotBeClosedLeavesNoneOpen() throws IOException {
        List<SavedChunkMantle> opened = new ArrayList<>();
        RecordedMantles mantles = new RecordedMantles(updatedWorld(opened));
        read(mantles, 0);
        read(mantles, 1);
        doThrow(new IllegalStateException("disk")).when(opened.get(0)).close();
        doThrow(new IllegalStateException("disk")).when(opened.get(1)).close();

        assertThrows(IllegalStateException.class, mantles::close);

        verify(opened.get(0)).close();
        verify(opened.get(1)).close();
        gate.beginTransition(1L).close();
    }

    /** Chunk 0 was generated with the current pack, 1 and 2 with one before it. */
    private IrisEngine updatedWorld(List<SavedChunkMantle> opened) throws IOException {
        GenerationHistoryRuntimeRouter history = mock(GenerationHistoryRuntimeRouter.class);
        GenerationSessionManager sessions = mock(GenerationSessionManager.class);
        when(sessions.transitionGate()).thenReturn(gate);
        IrisEngine engine = mock(IrisEngine.class);
        when(engine.getGenerationSessions()).thenReturn(sessions);
        when(engine.getGenerationHistoryRuntimeRouter()).thenReturn(Optional.of(history));
        when(engine.getMantle()).thenReturn(engineMantle);
        when(engineMantle.getMantle()).thenReturn(current);
        for (int chunkX = 0; chunkX < 3; chunkX++) {
            SavedChunkMantle saved = mock(SavedChunkMantle.class);
            when(saved.mantle()).thenReturn(chunkX == 0 ? current : older);
            when(history.openSavedChunkMantle(chunkX, 0)).thenAnswer(call -> {
                gate.enter().close();
                return saved;
            });
            opened.add(saved);
        }
        return engine;
    }

    @Test
    public void aWorldWithoutHistoryHasOneRecord() {
        Engine engine = mock(Engine.class);
        when(engine.getMantle()).thenReturn(engineMantle);
        when(engineMantle.getMantle()).thenReturn(current);
        try (RecordedMantles mantles = new RecordedMantles(engine)) {
            assertSame(current.getChunk(1, 0), read(mantles, 1));
        }
    }

    private static MantleChunk<Matter> read(RecordedMantles mantles, int chunkX) {
        List<MantleChunk<Matter>> read = new ArrayList<>();
        mantles.inChunk(chunkX, 0, read::add);
        assertEquals(1, read.size());
        return read.getFirst();
    }
}
