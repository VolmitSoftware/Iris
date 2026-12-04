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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCaveAnchorMode;
import art.arcane.volmlib.util.collection.KList;

/** Finds the anchor heights in one carved column: carved blocks whose solid neighbours match the anchor mode. */
final class CaveAnchorColumn {
    private static final int BEDROCK_CLEARANCE_BLOCKS = 6;
    private static final int SOLID_PROBE_DEPTH_BLOCKS = 3;
    private static final byte CARVED = 1;

    private CaveAnchorColumn() {
    }

    /**
     * @param height        rows of {@code carvedColumn} that count as inside the world; rows beyond it are solid
     * @param maxAnchorY    exclusive upper bound of the anchors returned
     */
    static KList<Integer> anchors(IrisCaveAnchorMode anchorMode, int step, int height, int maxAnchorY, byte[] carvedColumn) {
        KList<Integer> anchors = new KList<>();
        for (int y = BEDROCK_CLEARANCE_BLOCKS; y < maxAnchorY; y += step) {
            if (!isCarved(carvedColumn, y)) {
                continue;
            }
            boolean solidBelow = hasSolidNeighbor(carvedColumn, y, height, -1);
            boolean solidAbove = hasSolidNeighbor(carvedColumn, y, height, 1);
            if (matches(anchorMode, solidBelow, solidAbove)) {
                anchors.add(y);
            }
        }
        return anchors;
    }

    private static boolean isCarved(byte[] carvedColumn, int y) {
        return y >= 0 && y < carvedColumn.length && carvedColumn[y] == CARVED;
    }

    private static boolean hasSolidNeighbor(byte[] carvedColumn, int y, int height, int direction) {
        for (int d = 1; d <= SOLID_PROBE_DEPTH_BLOCKS; d++) {
            int ny = y + (direction * d);
            if (ny < 0 || ny >= height) {
                return true;
            }
            if (!isCarved(carvedColumn, ny)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matches(IrisCaveAnchorMode anchorMode, boolean solidBelow, boolean solidAbove) {
        return switch (anchorMode) {
            case PROFILE_DEFAULT, FLOOR -> solidBelow;
            case CEILING -> solidAbove;
            case CENTER -> !solidBelow && !solidAbove;
            case ANY -> true;
        };
    }
}
