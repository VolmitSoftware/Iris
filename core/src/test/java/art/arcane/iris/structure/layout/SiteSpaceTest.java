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
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.volmlib.util.collection.KList;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SiteSpaceTest {
    private static final SampleLand LAND = SampleLand.flat();
    private static final String MINE = """
            {"count":12,"levels":2,"branches":0.5,"spacing":[10,16],"depth":[18,24],"cover":3,"entrance":{"way":"STAIRS","top":[{"place":["hut"]}]},
             "corridors":[{"style":"TUNNEL","width":3,"height":4}],"chambers":[{"width":[7,11],"length":[7,11],"height":[4,5]}]}""";

    @BeforeClass
    public static void bind() {
        DungeonSamples.bind();
    }

    @AfterClass
    public static void unbind() {
        IrisPlatforms.unbind();
    }

    @Test
    public void aMineOnlyTakesTheGroundAroundItsWayIn() {
        LayoutSite mine = mine(0, 5);
        LayoutBounds taken = mine.plan().ground().bounds();
        LayoutBounds bounds = mine.plan().bounds();
        int free = 0;
        int sites = 0;

        for (int x = bounds.minX(); x <= bounds.maxX(); x += 8) {
            for (int z = bounds.minZ(); z <= bounds.maxZ(); z += 8) {
                LayoutSite house = house(x, z);
                boolean overlaps = house.overlaps(mine);
                assertEquals(overlaps, mine.overlaps(house));
                assertTrue(overlaps || !house.plan().bounds().intersects(taken, 0));
                sites++;
                free += overlaps ? 0 : 1;
            }
        }

        assertTrue(free + " of " + sites, free > sites / 2);
        assertTrue(house((taken.minX() + taken.maxX()) / 2, (taken.minZ() + taken.maxZ()) / 2).overlaps(mine));
    }

    @Test
    public void aHouseWithADeepCellarKeepsOffTheRoomsOfAMine() {
        LayoutSite mine = mine(0, 5);
        SiteDrawing.Place room = mine.plan().drawing().places().getLast();
        int x = (room.columns().minX() + room.columns().maxX()) / 2;
        int z = (room.columns().minZ() + room.columns().maxZ()) / 2;

        assertTrue(site("tower", x, z, LAND.ground(x, z) - room.maxY() + 1).overlaps(mine));
    }

    @Test
    public void twoMinesKeepOffEachOtherAltogether() {
        LayoutSite mine = mine(0, 5);

        for (int away = 0; away <= 80; away += 16) {
            LayoutSite other = mine(away, 6);
            assertEquals(mine.plan().bounds().intersects(other.plan().bounds(), 0), mine.overlaps(other));
        }
    }

    private static LayoutSite mine(int x, long seed) {
        IrisStructureLayout layout = new IrisStructureLayout().setDungeon(DungeonSamples.layout(MINE));
        return LayoutSite.plan(DungeonSamples.data, new IrisStructure().setLayout(layout).setMaxSizeChunks(6), DungeonSamples.PIECES, LAND, x, LAND.ground(x, 0) + 1, 0, false, seed, false).site();
    }

    private static LayoutSite house(int x, int z) {
        return site("hut", x, z, 0);
    }

    private static LayoutSite site(String object, int x, int z, int below) {
        SamplePieces pieces = new SamplePieces().with("hut", 11, 11, 6).with("tower", 9, 9, 12).cellar("tower", below);
        IrisStructureLayout layout = new IrisStructureLayout().setSite(new IrisSiteLayout().setCount(ProceduralValue.constant(1))
                .setObjects(new KList<>(new IrisLayoutPiece().setPlace(new KList<>(object)))));
        return LayoutSite.plan(null, new IrisStructure().setLayout(layout).setMaxSizeChunks(3), pieces, LAND, x, LAND.ground(x, z) + 1, z, false, 5, false).site();
    }
}
