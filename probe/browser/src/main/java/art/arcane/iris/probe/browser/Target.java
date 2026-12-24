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

package art.arcane.iris.probe.browser;

import java.util.ArrayList;
import java.util.List;

/** What a map can show of a block column. Studio asks for them by the bits of their numbers. */
public enum Target {
    REGION, BIOME, HEIGHT, LAND, SEA, SHORE, CAVE, SURFACE;

    /** The number of a biome where the region lists none. */
    public static final int NONE = 0xFFFF;

    /** The targets of a sum of bits, in the order of the bits. */
    public static List<Target> of(int bits) {
        List<Target> targets = new ArrayList<>();
        for (Target target : values()) {
            if ((bits & 1 << target.ordinal()) != 0) {
                targets.add(target);
            }
        }
        return targets;
    }
}
