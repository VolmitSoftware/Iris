package art.arcane.iris.generation.hydrology.cave;

import art.arcane.iris.testsupport.KeyedBlockState;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class HydrologyCaveCellTest {
    private static final List<HydrologyCaveAction> STRONGEST_FIRST = List.of(HydrologyCaveAction.WET_SOURCE,
            HydrologyCaveAction.POOL_SOURCE, HydrologyCaveAction.POOL_FALL, HydrologyCaveAction.POOL_LIP, HydrologyCaveAction.POOL_LINING,
            HydrologyCaveAction.SEAL_GUARD, HydrologyCaveAction.POOL_CRUST, HydrologyCaveAction.POOL_AIR,
            HydrologyCaveAction.CREVASSE_SOURCE, HydrologyCaveAction.CREVASSE_LID, HydrologyCaveAction.CREVASSE_AIR,
            HydrologyCaveAction.CREVASSE_BLOCK, HydrologyCaveAction.SPRING_SOURCE, HydrologyCaveAction.POOL_RIM);

    @Test
    public void oneActionWinsEveryPairWhicheverIsWrittenFirst() {
        for (int strong = 0; strong < STRONGEST_FIRST.size(); strong++) {
            for (int weak = strong + 1; weak < STRONGEST_FIRST.size(); weak++) {
                HydrologyCaveCell winner = cell(STRONGEST_FIRST.get(strong), "water", "minecraft:packed_ice");
                HydrologyCaveCell loser = cell(STRONGEST_FIRST.get(weak), "lava", "minecraft:brittle_ice");
                assertTrue(winner + " over " + loser, winner.replaces(loser));
                assertFalse(loser + " over " + winner, loser.replaces(winner));
            }
        }
        for (HydrologyCaveAction action : HydrologyCaveAction.values()) {
            assertTrue(cell(action, "water", "minecraft:packed_ice").replaces(null));
            assertFalse("a grotto cell is never replaced",
                    cell(action, "water", "minecraft:packed_ice").replaces(cell(HydrologyCaveAction.DRY_AIR, "water", null)));
        }
    }

    @Test
    public void equalActionsAgreeOnOneFluidAndOneBlock() {
        HydrologyCaveCell lava = cell(HydrologyCaveAction.SEAL_GUARD, "lava", null);
        HydrologyCaveCell water = cell(HydrologyCaveAction.SEAL_GUARD, "water", null);
        assertTrue(lava.replaces(water));
        assertFalse(water.replaces(lava));
        assertFalse(water.replaces(water));

        HydrologyCaveCell blue = cell(HydrologyCaveAction.POOL_LINING, "water", "minecraft:blue_ice");
        HydrologyCaveCell packed = cell(HydrologyCaveAction.POOL_LINING, "water", "minecraft:packed_ice");
        assertTrue(blue.replaces(packed));
        assertFalse(packed.replaces(blue));
        assertNotEquals(blue, packed);
        assertEquals(blue, cell(HydrologyCaveAction.POOL_LINING, "water", "minecraft:blue_ice"));
        assertEquals(blue.hashCode(), cell(HydrologyCaveAction.POOL_LINING, "water", "minecraft:blue_ice").hashCode());
    }

    @Test
    public void onlyFluidAndOpenCellsCountAsCave() {
        for (HydrologyCaveAction action : HydrologyCaveAction.values()) {
            HydrologyCaveCell cell = cell(action, "water", "minecraft:packed_ice");
            boolean solid = action.placesBlock() || action == HydrologyCaveAction.SEAL_GUARD;
            assertEquals(action.name(), !solid, cell.carves());
            assertEquals(action.name(), solid, cell.asCavern() == null);
            assertEquals(action.name(), cell.isWet(), cell.asCavern() != null && cell.asCavern().isWater());
        }
        assertTrue(cell(HydrologyCaveAction.CREVASSE_SOURCE, "water", null).isWet());
        assertEquals(3, cell(HydrologyCaveAction.CREVASSE_AIR, "water", null).asCavern().getLiquid());
        assertEquals(3, cell(HydrologyCaveAction.POOL_AIR, "water", null).asCavern().getLiquid());
    }

    @Test
    public void aBlockBelongsOnlyToTheActionsThatPlaceOne() {
        assertThrows(IllegalArgumentException.class, () -> new HydrologyCaveCell(HydrologyCaveAction.POOL_CRUST, "water"));
        assertThrows(IllegalArgumentException.class,
                () -> new HydrologyCaveCell(HydrologyCaveAction.POOL_SOURCE, "water", new KeyedBlockState("minecraft:ice")));
        assertNull(new HydrologyCaveCell(HydrologyCaveAction.POOL_SOURCE, "water").block());
    }

    @Test
    public void caveBiomeIsPartOfTheCell() {
        HydrologyCaveCell plain = cell(HydrologyCaveAction.WET_SOURCE, "water", null);
        HydrologyCaveCell deep = plain.in("caves/deep");
        assertNotEquals(plain, deep);
        assertEquals("caves/deep", deep.biome());
        assertEquals("caves/deep", deep.asCavern().getCustomBiome());
        assertTrue("two chunks agree on one biome", deep.replaces(plain) != plain.replaces(deep));
    }

    private static HydrologyCaveCell cell(HydrologyCaveAction action, String fluid, String block) {
        return action.placesBlock() ? new HydrologyCaveCell(action, fluid, new KeyedBlockState(block)) : new HydrologyCaveCell(action, fluid);
    }
}
