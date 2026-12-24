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

/** How one corridor is built: its settings with the width and the height it drew. */
record CorridorKind(IrisDungeonCorridor design, DungeonCorridorStyle style, Spread spread, int height) {
    private static final int CANAL_WIDTH = 3;
    private static final int CANAL_BED = 2;

    static CorridorKind of(IrisDungeonCorridor design, int width, int height) {
        DungeonCorridorStyle style = design.getStyle();
        int least = style == DungeonCorridorStyle.CANAL ? Math.max(CANAL_WIDTH, width) : width;
        return new CorridorKind(design, style, Spread.of(least, style == DungeonCorridorStyle.TUNNEL || style == DungeonCorridorStyle.BURROW), height);
    }

    /** The same for stairs, shafts and dead ends, which have neither a channel nor a bridge. */
    CorridorKind plain() {
        return style == DungeonCorridorStyle.CANAL || style == DungeonCorridorStyle.CHASM ? new CorridorKind(design, DungeonCorridorStyle.VAULT, spread, height) : this;
    }

    CorridorKind with(Spread narrower, int lower) {
        return new CorridorKind(design, style, narrower, lower);
    }

    /** Whether its walls are the bare rock. */
    boolean isTunnel() {
        return style == DungeonCorridorStyle.TUNNEL;
    }

    boolean isBurrow() {
        return style == DungeonCorridorStyle.BURROW;
    }

    boolean isCanal() {
        return style == DungeonCorridorStyle.CANAL;
    }

    boolean isChasm() {
        return style == DungeonCorridorStyle.CHASM;
    }

    /** How many blocks it is dug out under its floor. */
    int below() {
        return isCanal() ? CANAL_BED : 0;
    }

    /** The middle of a CANAL that is filled, with a walk of one or two blocks left to either side. */
    Spread channel() {
        int walk = spread.width() >= 2 * CANAL_WIDTH ? 2 : 1;
        return new Spread(spread.low() - walk, spread.high() - walk, 1);
    }

    /** How far it strays from the straight line, from 0 to 1. */
    double wander() {
        return isCanal() || isChasm() ? 0 : Math.clamp(design.getWander(), 0, 1);
    }
}
