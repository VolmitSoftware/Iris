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

package art.arcane.iris.studio.bridge;

import com.google.gson.Gson;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertTrue;

public class StudioEventsTest {
    private static final long WAIT_SECONDS = 5L;

    @Test
    public void aStudioThatStopsReadingIsDroppedWithoutHoldingUpTheOthers() throws Exception {
        StudioEvents events = new StudioEvents(new StudioWorld("events", () -> null), new Gson());
        StalledStream stalled = new StalledStream();
        ByteArrayOutputStream reading = new ByteArrayOutputStream();
        events.listen(stalled);
        events.listen(reading);

        for (int poll = 0; poll <= StudioEvents.LARGEST_BACKLOG + 1; poll++) {
            events.hotloaded();
            events.poll();
        }

        assertTrue("the stalled studio was not dropped", stalled.closed.await(WAIT_SECONDS, TimeUnit.SECONDS));
        events.closeAll();
        assertTrue(reading.toString(StandardCharsets.UTF_8).contains("event: world"));
    }

    /** A studio that stopped reading: its first write never returns until the stream is closed. */
    private static final class StalledStream extends OutputStream {
        private final CountDownLatch closed = new CountDownLatch(1);

        @Override
        public void write(int value) throws java.io.IOException {
            write(new byte[]{(byte) value}, 0, 1);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) {
            try {
                closed.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void close() {
            closed.countDown();
        }
    }
}
