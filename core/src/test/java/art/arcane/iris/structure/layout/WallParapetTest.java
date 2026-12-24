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
import static org.junit.Assert.assertTrue;

public class WallParapetTest {
    @Test
    public void everyFaceStartsAndEndsWithAMerlon() {
        for (int blocks = 1; blocks <= 80; blocks++) {
            assertTrue(blocks + " blocks", WallParapet.isMerlon(0, blocks) && WallParapet.isMerlon(blocks - 1, blocks));
        }
    }

    @Test
    public void merlonsAreNeverSingleBlocksAndGapsAlwaysAre() {
        for (int blocks = 5; blocks <= 80; blocks++) {
            int from = 0;
            for (int at = 1; at <= blocks; at++) {
                boolean isMerlon = WallParapet.isMerlon(from, blocks);
                if (at < blocks && WallParapet.isMerlon(at, blocks) == isMerlon) {
                    continue;
                }
                assertTrue(at - from + " in a row at " + from + " of " + blocks, isMerlon ? at - from == 2 || at - from == 3 : at - from == 1);
                from = at;
            }
        }
    }

    @Test
    public void longFacesHaveOneRhythm() {
        for (int blocks = 20; blocks <= 80; blocks++) {
            int gaps = 0;
            for (int at = 0; at < blocks; at++) {
                gaps += WallParapet.isMerlon(at, blocks) ? 0 : 1;
            }
            assertEquals(blocks + " blocks", (blocks - 2) / 3, gaps);
        }
    }
}
