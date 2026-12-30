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

import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class EarthSlopesTest {
    @Test
    public void aHighBankFallsOneBlockAtATime() {
        for (int seed = 0; seed < 10; seed++) {
            for (int height : new int[]{58, 84}) {
                LayoutDraft draft = draft(SampleLand.flat(), seed);
                draft.pad(new LayoutBounds(-4, -4, 4, 4), height, GroundSurface.NATURAL, 0);

                draft.soften();

                for (int x = 4; x < 40; x++) {
                    assertTrue("a wall at " + x + " under " + height, Math.abs(draft.ground(x, 0) - draft.ground(x + 1, 0)) <= 1);
                }
                assertEquals(70, draft.ground(40, 0));
            }
        }
    }

    @Test
    public void aBankMeetsAHillsideThatIsAsSteepAsItself() {
        SampleLand steep = SampleLand.slope(1.2);
        for (int seed = 0; seed < 10; seed++) {
            LayoutDraft draft = draft(steep, seed);
            draft.pad(new LayoutBounds(-5, -5, 5, 5), 70, GroundSurface.NATURAL, 0);

            draft.soften();

            for (int x = -40; x < 40; x++) {
                assertTrue("a wall at " + x, Math.abs(draft.ground(x + 1, 0) - draft.ground(x, 0)) <= 2);
            }
        }
    }

    @Test
    public void aStripTooNarrowForTwoBanksIsNoTrench() {
        for (int width = 1; width <= 3; width++) {
            LayoutDraft draft = draft(SampleLand.flat(), 1);
            draft.pad(new LayoutBounds(-9, -9, 0, 9), 78, GroundSurface.NATURAL, 0);
            draft.pad(new LayoutBounds(width + 1, -9, width + 9, 9), 76, GroundSurface.NATURAL, 0);

            draft.soften();

            for (int x = 1; x <= width; x++) {
                int y = draft.ground(x, 0);
                assertTrue("a trench down to " + y + " at " + x + " of " + width, y >= 76 && y <= 78);
            }
        }
    }

    @Test
    public void whatAnObjectDoesNotStandInSlopesWithTheLand() {
        LayoutDraft draft = draft(SampleLand.flat(), 1);
        LongLinkedOpenHashSet level = columns(new LayoutBounds(-8, -8, 8, 8));
        LongLinkedOpenHashSet standing = columns(new LayoutBounds(-2, -2, 2, 2));

        draft.stand(level, standing, column -> new GroundColumn(76, Kind.GROUND, GroundSurface.BARE, 9));
        draft.soften();

        assertEquals(76, draft.ground(2, 0));
        assertTrue("a platform", draft.ground(8, 0) < 74);
        assertEquals("still cleared", 9, draft.column(8, 0).headroom());
        for (int x = 2; x < 20; x++) {
            assertTrue("a wall at " + x, draft.ground(x, 0) - draft.ground(x + 1, 0) <= 1);
        }
    }

    private static LongLinkedOpenHashSet columns(LayoutBounds bounds) {
        return new LongLinkedOpenHashSet(PieceOutline.whole(bounds).level());
    }

    private static LayoutDraft draft(LayoutTerrain land, long seed) {
        return new LayoutDraft(new LayoutContext(null, 0, 71, 0, 48, seed, false, ProceduralInputs.NONE, land, new SamplePieces()));
    }
}
