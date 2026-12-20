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
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.RuntimeUiMessages;
import java.util.Map;
import java.util.function.Consumer;
import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.math.M;

/**
 * Derives human readable timing reports and the rolling generation rate for an {@link IrisEngine}.
 * Purely a reader of the engine's metric accumulators; it never mutates generation state.
 */
final class EngineMetricsReport {
    private final IrisEngine engine;

    EngineMetricsReport(IrisEngine engine) {
        this.engine = engine;
    }

    void printMetrics(Consumer<String> output) {
        EngineWorldManager manager = engine.getWorldManager();
        printMetrics(output, engine.getWorld().name(), manager == null ? 0 : manager.getChunkCount(),
                engine.getWallClock().getAverage(), engine.getMetrics().pull());
    }

    static void printMetrics(Consumer<String> output, String world, int chunks, double elapsed, Map<String, Double> timings) {
        output.accept(IrisLanguage.text(RuntimeUiMessages.REPORT_WORLD, MessageArgument.untrusted("world", world),
                MessageArgument.untrusted("chunks", chunks)));
        output.accept(IrisLanguage.text(BukkitRuntimeMessages.IRIS_ENGINE_TOTAL,
                MessageArgument.untrusted("value", Form.duration(Double.isFinite(elapsed) ? Math.max(0, elapsed) : 0, 0))));
        var samples = timings.entrySet().stream()
                .filter(entry -> entry.getValue() != null && Double.isFinite(entry.getValue()) && entry.getValue() > 0)
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .toList();
        double total = samples.stream().mapToDouble(Map.Entry::getValue).sum();
        if (total <= 0) {
            return;
        }
        output.accept(IrisLanguage.text(BukkitRuntimeMessages.IRIS_ENGINE_DETAILS));
        for (var metric : samples) {
            output.accept(IrisLanguage.text(RuntimeUiMessages.REPORT_METRIC,
                    MessageArgument.untrusted("name", metric.getKey()),
                    MessageArgument.untrusted("value", Form.pc(metric.getValue() / total, 0))));
        }
    }

    double getGeneratedPerSecond() {
        if (engine.getPerSecondLatch().flip()) {
            double g = engine.getGenerated() - engine.getGeneratedLast().get();
            engine.getGeneratedLast().set(engine.getGenerated());

            if (g == 0) {
                return 0;
            }

            long dur = M.ms() - engine.getLastGPS().get();
            engine.getLastGPS().set(M.ms());
            engine.getPerSecond().set(g / ((double) (dur) / 1000D));
        }

        return engine.getPerSecond().get();
    }
}
