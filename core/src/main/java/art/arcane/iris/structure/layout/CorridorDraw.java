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

import art.arcane.iris.pack.PackLimits;
import art.arcane.volmlib.util.math.RNG;

import java.util.Comparator;
import java.util.List;

/** Draws how the next corridor is built. One kind of a fixed size takes no random number. */
final class CorridorDraw {
    private final List<IrisDungeonCorridor> designs;

    CorridorDraw(List<IrisDungeonCorridor> designs) {
        this.designs = designs.isEmpty() ? List.of(new IrisDungeonCorridor()) : List.copyOf(designs);
    }

    /** @param zone where the corridor is, from the entrance (0) to the end room (1) */
    CorridorKind draw(RNG rng, double zone) {
        IrisDungeonCorridor design = design(rng);
        return CorridorKind.of(design, width(design.getWidth().sample(rng, zone)), height(design.getHeight().sample(rng, zone)));
    }

    private IrisDungeonCorridor design(RNG rng) {
        if (designs.size() == 1) {
            return designs.getFirst();
        }
        int drawn = rng.nextInt(designs.stream().mapToInt(design -> Math.max(1, design.getWeight())).sum());
        for (IrisDungeonCorridor design : designs) {
            drawn -= Math.max(1, design.getWeight());
            if (drawn < 0) {
                return design;
            }
        }
        return designs.getLast();
    }

    /** As wide and as rough as any corridor gets, for what has to suit all of them. */
    Spread widest() {
        List<Spread> spreads = designs.stream().map(design -> CorridorKind.of(design, width(design.getWidth().highest()), 0).spread()).toList();
        Spread widest = spreads.stream().max(Comparator.comparingInt(Spread::width)).orElseThrow();
        return new Spread(widest.low(), widest.high(), spreads.stream().mapToInt(Spread::margin).max().orElseThrow());
    }

    int highest() {
        return designs.stream().mapToInt(design -> height(design.getHeight().highest())).max().orElseThrow();
    }

    /** How far apart the timber of rooms hewn out of the rock stands: the same as in the tunnels. */
    int supports() {
        return designs.stream().filter(design -> design.getStyle() == DungeonCorridorStyle.TUNNEL).findFirst().orElse(designs.getFirst()).getSupports();
    }

    private static int width(double width) {
        return Math.clamp((int) Math.round(width), PackLimits.MIN_DUNGEON_CORRIDOR_WIDTH, PackLimits.MAX_DUNGEON_CORRIDOR_WIDTH);
    }

    private static int height(double height) {
        return Math.clamp((int) Math.round(height), PackLimits.MIN_DUNGEON_CORRIDOR_HEIGHT, PackLimits.MAX_DUNGEON_CORRIDOR_HEIGHT);
    }
}
