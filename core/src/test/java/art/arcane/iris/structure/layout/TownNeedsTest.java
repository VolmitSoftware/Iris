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
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** What an entry's {@code min} asks for stands in the town, however little room the rest leaves. */
public class TownNeedsTest {
    private static final int SEEDS = 24;
    private static final SamplePieces PIECES = new SamplePieces().with("croft", 15, 11, 7).with("hall", 31, 27, 12).with("shed", 7, 7, 5)
            .with("well", 5, 5, 4).with("lamp", 1, 1, 4).with("post", 3, 3, 5).with("belfry", 9, 9, 6);

    @Test
    public void aWideBellStandsInEveryHamlet() {
        everyLand((name, land, seed) -> {
            LayoutPlan plan = hamlet().setFurniture(new KList<>(bell("belfry"), piece("lamp"))).plan(context(land, seed));

            assertNotNull(name, plan);
            assertEquals(name, 1, count(plan, "belfry"));
        });
    }

    @Test
    public void aBellThatHasRoomMovesNoHouse() {
        everyLand((name, land, seed) -> {
            LayoutPlan without = hamlet().setFurniture(new KList<>(piece("lamp"))).plan(context(land, seed));
            LayoutPlan with = hamlet().setFurniture(new KList<>(bell("post"), piece("lamp"))).plan(context(land, seed));

            assertEquals(name, 1, count(with, "post"));
            assertEquals(name, houses(without), houses(with));
        });
    }

    @Test
    public void aTownIsAsLargeAsWhatItMustHave() {
        for (long seed = 0; seed < SEEDS; seed++) {
            LayoutPlan plan = hamlet().setCount(ProceduralValue.constant(6))
                    .setBuildings(new KList<>(piece("croft").setMin(7), piece("shed").setMin(2).setMax(2))).plan(context(SampleLand.flat(), seed));

            assertEquals("seed " + seed, 7, count(plan, "croft"));
            assertEquals("seed " + seed, 2, count(plan, "shed"));
        }
    }

    @Test
    public void largeBuildingsATownMustHaveStandAmongTheOthers() {
        everyLand((name, land, seed) -> {
            LayoutPlan plan = hamlet().setBuildings(new KList<>(piece("croft").setMin(7), piece("hall").setMin(2).setMax(2).setZone(new KList<>(0D, 0.4D))))
                    .setCount(ProceduralValue.constant(9)).plan(context(land, seed));

            assertEquals(name, 2, count(plan, "hall"));
            assertTrue(name, count(plan, "croft") >= 7);
        });
    }

    private static void everyLand(Check check) {
        for (long seed = 0; seed < SEEDS; seed++) {
            Map<String, SampleLand> lands = new TreeMap<>(Map.of("flat", SampleLand.flat(), "slope", SampleLand.slope(0.2),
                    "hills", SampleLand.hills(seed), "river", SampleLand.river(150, 158)));
            for (Map.Entry<String, SampleLand> land : lands.entrySet()) {
                check.on(land.getKey() + " " + seed, land.getValue(), seed);
            }
        }
    }

    private interface Check {
        void on(String name, SampleLand land, long seed);
    }

    private static long count(LayoutPlan plan, String key) {
        return plan.pieces().stream().filter(piece -> piece.key().equals(key)).count();
    }

    private static List<PlannedPiece> houses(LayoutPlan plan) {
        List<PlannedPiece> houses = new ArrayList<>(plan.pieces());
        houses.removeIf(piece -> !piece.key().equals("croft"));
        return houses;
    }

    private static IrisTownLayout hamlet() {
        return new IrisTownLayout().setCount(ProceduralValue.range(6, 9)).setRoads(ProceduralValue.range(2, 3)).setSquare(ProceduralValue.range(10, 13))
                .setCenter(new KList<>(piece("well"))).setBuildings(new KList<>(piece("croft")))
                .setSpacing(ProceduralValue.constant(2)).setSetback(ProceduralValue.constant(2))
                .setFields(new KList<>(new IrisTownField())).setGardens(new KList<>(new IrisTownField())).setGardenChance(0.8)
                .setFurnitureSpacing(ProceduralValue.constant(12));
    }

    private static IrisLayoutPiece bell(String object) {
        return piece(object).setMin(1).setMax(1).setZone(new KList<>(0D, 0.4D));
    }

    private static IrisLayoutPiece piece(String object) {
        return new IrisLayoutPiece().setPlace(new KList<>(object));
    }

    private static LayoutContext context(SampleLand land, long seed) {
        return new LayoutContext(null, 100, land.ground(100, -60) + 1, -60, 112, seed, false, ProceduralInputs.NONE, land, PIECES);
    }
}
