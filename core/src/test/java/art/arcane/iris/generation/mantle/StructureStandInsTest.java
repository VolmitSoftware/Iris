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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutBox;
import art.arcane.iris.structure.layout.SiteDrawing;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy.Box;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy.StandInPart;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class StructureStandInsTest {
    private static final PlacedStructurePiece HOUSE = piece(2, 60, 2, 12, 70, 12);
    private static final PlacedStructurePiece BED = piece(4, 61, 4, 5, 61, 4);
    private static final PlacedStructurePiece FAR = piece(40, 58, 3, 50, 66, 10);

    @Test
    public void everyChunkGetsThePiecesThatReachIntoIt() {
        StructureStandIns village = StructureStandIns.of(structure("minecraft:village_plains"), List.of(BED, HOUSE, FAR), null, false);
        Box whole = new Box(2, 58, 2, 50, 70, 12);

        assertEquals(List.of(new StandInPart("minecraft:village_plains", whole, List.of(box(HOUSE)))), at(village, 0, 0));
        assertEquals(List.of(new StandInPart("minecraft:village_plains", whole, List.of())), at(village, 1, 0));
        assertEquals(List.of(new StandInPart("minecraft:village_plains", whole, List.of(box(FAR)))), at(village, 2, 0));
        assertEquals(List.of(), at(village, 0, 1));
    }

    @Test
    public void aDungeonCountsWhereItsRoomsAndPassagesAre() {
        IrisObject drawn = new IrisObject(50, 200, 50);
        drawn.setLoadKey(SiteDrawing.KEY_PREFIX + "dungeon");
        PlacedStructurePiece dungeon = new PlacedStructurePiece(drawn, 0, -200, 0, null, 0, -200, 0, 49, -1, 49);
        SiteDrawing drawing = mock(SiteDrawing.class);
        when(drawing.boxes()).thenReturn(List.of(room(2, -200, 2, 12, -190, 12), room(8, -100, 8, 12, -90, 12), room(13, -200, 5, 40, -196, 7)));
        StructureStandIns city = StructureStandIns.of(structure("minecraft:ancient_city"), List.of(dungeon), drawing, true);

        assertEquals(List.of(new StandInPart("minecraft:ancient_city", new Box(13, -200, 5, 40, -196, 7), List.of(new Box(13, -200, 5, 40, -196, 7)))), at(city, 1, 0));
        assertEquals(new Box(2, -200, 2, 40, -90, 12), at(city, 0, 0).getFirst().whole());
        assertEquals(3, at(city, 0, 0).getFirst().pieces().size());
        assertEquals(List.of(), at(city, 1, 1));
    }

    @Test
    public void everyStructureItStandsInForIsNamed() {
        StructureStandIns wreck = StructureStandIns.of(structure("minecraft:shipwreck", "minecraft:shipwreck_beached"), List.of(HOUSE), null, false);

        assertEquals(List.of("minecraft:shipwreck", "minecraft:shipwreck_beached"), at(wreck, 0, 0).stream().map(StandInPart::key).toList());
    }

    @Test
    public void aStructureThatStandsInForNothingTellsNothing() {
        assertSame(StructureStandIns.NONE, StructureStandIns.of(structure(), List.of(HOUSE), null, false));
        assertEquals(List.of(), at(StructureStandIns.NONE, 0, 0));
    }

    private static List<StandInPart> at(StructureStandIns standIns, int chunkX, int chunkZ) {
        List<StandInPart> found = new ArrayList<>();
        standIns.addAt(chunkX, chunkZ, found);
        return found;
    }

    private static IrisStructure structure(String... standsInFor) {
        IrisStructure structure = new IrisStructure();
        structure.getStandsInFor().addAll(List.of(standsInFor));
        return structure;
    }

    private static LayoutBox room(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return new LayoutBox(new LayoutBounds(minX, minZ, maxX, maxZ), minY, maxY);
    }

    private static Box box(PlacedStructurePiece piece) {
        return new Box(piece.getMinX(), piece.getMinY(), piece.getMinZ(), piece.getMaxX(), piece.getMaxY(), piece.getMaxZ());
    }

    private static PlacedStructurePiece piece(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return new PlacedStructurePiece(null, minX, minY, minZ, null, minX, minY, minZ, maxX, maxY, maxZ);
    }
}
