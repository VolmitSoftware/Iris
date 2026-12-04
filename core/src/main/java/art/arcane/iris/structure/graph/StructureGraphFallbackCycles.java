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

package art.arcane.iris.structure.graph;

import art.arcane.iris.structure.jigsaw.IrisJigsawPool;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reports chains of direct pool fallbacks that loop back on themselves. */
final class StructureGraphFallbackCycles {
    private static final int UNVISITED = 0;
    private static final int ON_PATH = 1;
    private static final int FINISHED = 2;

    private StructureGraphFallbackCycles() {
    }

    static void report(Map<String, IrisJigsawPool> pools, StructureGraphDiagnosticLog diagnostics) {
        Map<String, Integer> states = new HashMap<>();
        for (String poolKey : pools.keySet()) {
            reportCycleFrom(poolKey, pools, states, diagnostics);
        }
    }

    private static void reportCycleFrom(String startPool, Map<String, IrisJigsawPool> pools,
                                        Map<String, Integer> states, StructureGraphDiagnosticLog diagnostics) {
        if (states.getOrDefault(startPool, UNVISITED) == FINISHED) {
            return;
        }
        List<String> path = new ArrayList<>();
        Map<String, Integer> pathIndexes = new HashMap<>();
        String poolKey = startPool;
        while (!poolKey.isEmpty() && pools.containsKey(poolKey)
                && states.getOrDefault(poolKey, UNVISITED) != FINISHED) {
            Integer cycleStart = pathIndexes.get(poolKey);
            if (cycleStart != null) {
                List<String> cycle = new ArrayList<>(path.subList(cycleStart, path.size()));
                cycle.add(poolKey);
                String cyclePath = String.join(" -> ", cycle);
                diagnostics.add(StructureGraphDiagnostic.Code.FALLBACK_CYCLE,
                        "Jigsaw pool fallback cycle detected: " + cyclePath + ".",
                        "fallback-cycle:" + cyclePath);
                break;
            }
            pathIndexes.put(poolKey, path.size());
            path.add(poolKey);
            states.put(poolKey, ON_PATH);
            IrisJigsawPool pool = pools.get(poolKey);
            poolKey = pool == null ? "" : JigsawPoolSelection.directFallbackKey(pool);
        }
        for (String visitedPool : path) {
            states.put(visitedPool, FINISHED);
        }
    }
}
