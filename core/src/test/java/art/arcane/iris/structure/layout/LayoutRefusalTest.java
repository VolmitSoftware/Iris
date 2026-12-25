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

import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class LayoutRefusalTest {
    private static final SampleLand SEA = new SampleLand((x, z) -> 40, 62);
    private static final SampleLand MOUNTAIN = SampleLand.slope(3);
    private static final HollowLand CAVERN = new HollowLand(SampleLand.flat(), new LayoutBounds(-200, -200, 200, 200), 1, 14);

    @Test
    public void aLayoutTellsWhatIsWrongWithTheLand() {
        for (IrisStructureLayout layout : new IrisStructureLayout[]{ring("house"), town("cottage"), fort("house")}) {
            assertEquals(LayoutRefusal.WATER, refusal(layout, SEA));
            assertEquals(LayoutRefusal.TOO_STEEP, refusal(layout, MOUNTAIN));
            assertEquals(LayoutRefusal.HOLLOW_GROUND, refusal(layout, CAVERN));
            assertEquals(LayoutRefusal.WRONG_BIOME, refusal(layout, new BorderLand(SampleLand.flat(), -300)));
        }
    }

    @Test
    public void aLayoutTellsWhenThePackLacksItsObjects() {
        for (IrisStructureLayout layout : new IrisStructureLayout[]{ring("gone"), town("gone"), fort("gone")}) {
            assertEquals(LayoutRefusal.NO_OBJECTS, refusal(layout, SampleLand.flat()));
        }
    }

    @Test
    public void aLayoutTooLargeForItsReachHasNoRoom() {
        IrisStructureLayout crowded = ring("house");
        crowded.getSite().setCount(ProceduralValue.constant(60)).setSpacing(ProceduralValue.constant(12));

        assertEquals(LayoutRefusal.NO_ROOM, attempt(crowded, SampleLand.flat(), 1).refusal());
    }

    @Test
    public void aSiteAboveTheWorldIsRefused() {
        assertEquals(LayoutRefusal.OUTSIDE_WORLD, refusal(ring("house"), new SampleLand((x, z) -> 318, SampleLand.DRY_LEVEL)));
    }

    @Test
    public void aLayoutThatFitsHasNoReason() {
        LayoutAttempt attempt = attempt(ring("house"), SampleLand.flat(), 6);

        assertNotNull(attempt.site());
        assertNull(attempt.refusal());
    }

    private static LayoutRefusal refusal(IrisStructureLayout layout, LayoutTerrain land) {
        return attempt(layout, land, 6).refusal();
    }

    private static LayoutAttempt attempt(IrisStructureLayout layout, LayoutTerrain land, int chunks) {
        IrisStructure structure = new IrisStructure().setLayout(layout).setMaxSizeChunks(chunks);
        return LayoutSite.plan(null, structure, TownPlannerTest.PIECES, land, 0, land.ground(0, 0) + 1, 0, false, 5, false);
    }

    private static IrisStructureLayout ring(String object) {
        return new IrisStructureLayout().setSite(new IrisSiteLayout().setObjects(pieces(object)));
    }

    private static IrisStructureLayout town(String object) {
        return new IrisStructureLayout().setTown(new IrisTownLayout().setBuildings(pieces(object)));
    }

    private static IrisStructureLayout fort(String object) {
        return new IrisStructureLayout().setCompound(new IrisCompoundLayout().setMain(pieces(object)).setBuildings(pieces(object)));
    }

    private static KList<IrisLayoutPiece> pieces(String object) {
        return new KList<>(new IrisLayoutPiece().setPlace(new KList<>(object)));
    }
}
