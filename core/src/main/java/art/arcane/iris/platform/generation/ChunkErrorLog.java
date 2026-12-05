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

package art.arcane.iris.platform.generation;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.world.task.Scheduling;
import art.arcane.volmlib.util.math.M;

import java.io.File;
import java.io.PrintWriter;
import java.util.Date;

/** Writes the first failure of each chunk to the debug folder while debug logging is on. */
final class ChunkErrorLog {
    private ChunkErrorLog() {
    }

    static void record(int x, int z, Throwable e) {
        if (!IrisSettings.get().getGeneral().isDebug()) {
            return;
        }
        File f = IrisPlatforms.get().dataFile("debug", "chunk-errors", "chunk." + x + "." + z + ".txt");

        if (!f.exists()) {
            Scheduling.attempt(() -> {
                PrintWriter pw = new PrintWriter(f);
                pw.println("Thread: " + Thread.currentThread().getName());
                pw.println("First: " + new Date(M.ms()));
                e.printStackTrace(pw);
                pw.close();
            });
        }

        IrisLogging.debug("Chunk " + x + "," + z + " Exception Logged: " + e.getClass().getSimpleName() + ": " + LegacyChatColor.RESET + "" + LegacyChatColor.LIGHT_PURPLE + e.getMessage());
    }
}
