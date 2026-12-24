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

import art.arcane.volmlib.util.math.RNG;
import java.util.ArrayList;
import java.util.List;

/** Draws what the next room is: one of the generated kinds or an object of the pack, by weight, zone and limits. */
final class RoomDraw {
    private final List<Kind> kinds = new ArrayList<>();
    private final PieceDraw objects;

    RoomDraw(List<IrisDungeonRoom> designs, PieceDraw objects) {
        this.objects = objects;
        for (IrisDungeonRoom design : designs) {
            kinds.add(new Kind(design));
        }
    }

    /**
     * @param zone   where the room is, from the entrance (0) to the end room (1)
     * @param branch whether it leads nowhere; what is always walled up is drawn for those alone, unless there is nothing else
     */
    Choice draw(RNG rng, double zone, boolean branch) {
        Choice choice = draw(rng, zone, branch, true);
        choice = choice == null ? draw(rng, zone, branch, false) : choice;
        return choice == null && !branch ? draw(rng, zone, true) : choice;
    }

    private Choice draw(RNG rng, double zone, boolean branch, boolean missing) {
        int total = objects.weight(zone, missing);
        for (Kind kind : kinds) {
            total += kind.weight(zone, branch, missing);
        }
        if (total == 0) {
            return null;
        }
        int drawn = rng.nextInt(total);
        for (Kind kind : kinds) {
            drawn -= kind.weight(zone, branch, missing);
            if (drawn < 0) {
                return new Choice(kind.design, null);
            }
        }
        return new Choice(null, objects.draw(rng, zone));
    }

    /** Counts a room toward its limits, once it is dug. */
    void place(Choice choice) {
        if (choice.object() != null) {
            objects.place(choice.object());
            return;
        }
        for (Kind kind : kinds) {
            if (kind.design == choice.design()) {
                kind.placed++;
            }
        }
    }

    /** Exactly one of the two is set. */
    record Choice(IrisDungeonRoom design, PieceDraw.Option object) {
    }

    private static final class Kind {
        private final IrisDungeonRoom design;
        private int placed;

        private Kind(IrisDungeonRoom design) {
            this.design = design;
        }

        private int weight(double zone, boolean branch, boolean missing) {
            boolean open = missing ? placed < design.getMin() : design.getMax() <= 0 || placed < design.getMax();
            return open && (branch || design.getSecret() < 1) && PieceDraw.isInZone(design.getZone(), zone) ? Math.max(1, design.getWeight()) : 0;
        }
    }
}
