/*
 * Iris is a World Generator for Minecraft Bukkit Servers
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
package art.arcane.iris.world.pregen;

/**
 * Marks the pregeneration a benchmark starts on its own thread, so the pregenerator created there reports its rates
 * to that benchmark.
 */
public final class PregenBenchmarkSession {
    private static final ThreadLocal<PregenBenchmark> ACTIVE = new ThreadLocal<>();

    private PregenBenchmarkSession() {
    }

    public static PregenBenchmark active() {
        return ACTIVE.get();
    }

    public static void run(PregenBenchmark benchmark, Runnable pregeneration) {
        ACTIVE.set(benchmark);
        try {
            pregeneration.run();
        } finally {
            ACTIVE.remove();
        }
    }
}
