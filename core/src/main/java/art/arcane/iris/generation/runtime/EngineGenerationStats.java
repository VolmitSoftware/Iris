/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

import art.arcane.iris.localization.BukkitRuntimeMessages;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.volmlib.util.atomics.AtomicRollingSequence;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.math.M;
import art.arcane.volmlib.util.scheduling.ChronoLatch;
import com.google.common.util.concurrent.AtomicDouble;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Generation counters of one {@link IrisEngine}: chunks generated, block updates per second, stage timings, and the
 * rolling generation rate and timing report derived from them. Purely observational; it never steers generation.
 */
final class EngineGenerationStats {
    private static final int TIMING_SAMPLES = 32;
    private static final long RATE_WINDOW_MILLIS = 1000L;
    private static final double MILLIS_PER_SECOND = 1000D;

    private final EngineMetrics metrics = new EngineMetrics(TIMING_SAMPLES);
    private final AtomicInteger generated = new AtomicInteger(0);
    private final AtomicInteger generatedAtLastRate = new AtomicInteger(0);
    private final AtomicDouble generatedPerSecond = new AtomicDouble(0);
    private final AtomicLong lastRateMillis = new AtomicLong(M.ms());
    private final ChronoLatch rateLatch = new ChronoLatch(RATE_WINDOW_MILLIS, false);
    private final AtomicInteger blockUpdates = new AtomicInteger(0);
    private final AtomicInteger blockUpdatesLastWindow = new AtomicInteger(0);
    private final ChronoLatch blockUpdateLatch = new ChronoLatch(RATE_WINDOW_MILLIS, false);
    private final AtomicRollingSequence wallClock = new AtomicRollingSequence(TIMING_SAMPLES);

    EngineMetrics metrics() {
        return metrics;
    }

    int generated() {
        return generated.get();
    }

    /** Records one generated chunk and returns how many chunks this engine has generated so far. */
    int recordGeneratedChunk(double millis) {
        metrics.getTotal().put(millis);
        return generated.incrementAndGet();
    }

    void recordBlockUpdate() {
        blockUpdates.incrementAndGet();
    }

    void rollBlockUpdateWindow() {
        if (blockUpdateLatch.flip()) {
            blockUpdatesLastWindow.set(blockUpdates.get());
            blockUpdates.set(0);
        }
    }

    int blockUpdatesPerSecond() {
        return blockUpdatesLastWindow.get();
    }

    double generatedPerSecond() {
        if (rateLatch.flip()) {
            double chunks = generated() - generatedAtLastRate.get();
            generatedAtLastRate.set(generated());

            if (chunks == 0) {
                return 0;
            }

            long elapsedMillis = M.ms() - lastRateMillis.get();
            lastRateMillis.set(M.ms());
            generatedPerSecond.set(chunks / ((double) elapsedMillis / MILLIS_PER_SECOND));
        }

        return generatedPerSecond.get();
    }

    void printReport(String engineName, Consumer<String> output) {
        KMap<String, Double> totals = new KMap<>();
        KMap<String, Double> weights = new KMap<>();
        double masterWallClock = wallClock.getAverage();
        KMap<String, Double> timings = metrics.pull();
        double totalWeight = 0;
        double wallClock = metrics.getTotal().getAverage();

        for (double j : timings.values()) {
            totalWeight += j;
        }

        for (String metric : timings.k()) {
            weights.put(metric, (wallClock / totalWeight) * timings.get(metric));
        }

        totals.put(engineName, wallClock);

        double mtotals = 0;

        for (double i : totals.values()) {
            mtotals += i;
        }

        for (String i : totals.k()) {
            totals.put(i, (masterWallClock / mtotals) * totals.get(i));
        }

        double v = 0;

        for (double i : weights.values()) {
            v += i;
        }

        for (String i : weights.k()) {
            weights.put(i, weights.get(i) / v);
        }

        output.accept(IrisLanguage.text(BukkitRuntimeMessages.IRIS_ENGINE_TOTAL, MessageArgument.untrusted("value", String.valueOf(Form.duration(masterWallClock, 0)))));

        for (String i : totals.k()) {
            output.accept(IrisLanguage.text(BukkitRuntimeMessages.IRIS_ENGINE_ENGINE, MessageArgument.untrusted("i", String.valueOf(i)), MessageArgument.untrusted("value", String.valueOf(Form.duration(totals.get(i), 0)))));
        }

        output.accept(IrisLanguage.text(BukkitRuntimeMessages.IRIS_ENGINE_DETAILS));

        for (String metric : weights.sortKNumber().reverse()) {
            output.accept(timingLine(metric, weights.get(metric)));
        }
    }

    private static String timingLine(String metric, double share) {
        return IrisLanguage.text(BukkitRuntimeMessages.IRIS_ENGINE_MESSAGE,
                MessageArgument.untrusted("befb", LegacyChatColor.AQUA + metric + LegacyChatColor.GRAY),
                MessageArgument.untrusted("num", ""),
                MessageArgument.untrusted("afb", ""),
                MessageArgument.untrusted("value", Form.pc(share, 0)));
    }
}
