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
package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.part.PartNoise;
import art.arcane.iris.structure.layout.DungeonLink.Step;

import java.util.ArrayList;
import java.util.List;

/** Lets the straight stretches of a corridor stray to both sides, one block at a time. */
final class Wandering {
    private static final double FARTHEST = 5D;
    private static final double BENDS = 5D;

    private Wandering() {
    }

    /** @param wander how far it strays, from 0 to 1 */
    static List<Step> of(List<Step> steps, double wander, long seed) {
        List<Step> strayed = new ArrayList<>(steps.size());
        int first = 0;
        for (int index = 1; index <= steps.size(); index++) {
            boolean goesOn = index < steps.size() && steps.get(index).ahead() == steps.get(first).ahead() && steps.get(index).stair() == steps.get(first).stair();
            if (goesOn) {
                continue;
            }
            strayed.addAll(stretch(steps.subList(first, index), wander, seed + first));
            first = index;
        }
        return strayed;
    }

    private static List<Step> stretch(List<Step> steps, double wander, long seed) {
        if (steps.getFirst().stair()) {
            return steps;
        }
        BlockFace right = steps.getFirst().ahead().turned(1);
        List<Step> strayed = new ArrayList<>(steps.size());
        int aside = 0;
        for (int index = 0; index < steps.size(); index++) {
            Step step = steps.get(index);
            double wanted = 2 * (PartNoise.patches(index, 0, 0, BENDS, seed) - 0.5D) * FARTHEST * wander;
            int farthest = Math.min(index, steps.size() - 1 - index) / 2;
            int next = Math.clamp(Math.round(wanted), -farthest, farthest);
            aside += Integer.signum(next - aside);
            strayed.add(new Step(step.x() + aside * right.stepX(), step.z() + aside * right.stepZ(), step.floor(), step.ahead(), false));
        }
        return strayed;
    }
}
