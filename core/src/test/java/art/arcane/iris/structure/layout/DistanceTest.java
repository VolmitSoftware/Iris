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

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DistanceTest {
    private static final int FARTHEST = 1_024;

    /** Plans compare distances with each other, so not even the last bit may differ. */
    @Test
    public void everyDistanceIsTheOneMathHypotGives() {
        for (int x = 0; x <= FARTHEST; x++) {
            for (int z = 0; z <= x; z++) {
                assertEquals(x + "," + z, Double.doubleToLongBits(Math.hypot(x, -z)), Double.doubleToLongBits(Distance.of(x, -z)));
            }
        }
    }
}
