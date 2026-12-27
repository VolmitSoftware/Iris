package art.arcane.iris.structure.object;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.volmlib.nativelib.terrain.NativeDragonCrystal;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class IrisDragonCrystalTest {
    @Test
    public void aDimensionHasNoneOfItsOwn() {
        assertEquals(List.of(), IrisDragonCrystal.resolve(new IrisDimension(), null));
    }

    @Test
    public void onlyTheCrystalsOfTheRegionAtTheirPlaceExist() {
        IrisRegion west = region("west");
        IrisRegion east = region("east");
        IrisDimension dimension = dimension(
                crystal(-20, 90, 5).setRegions(new KList<>("west")),
                crystal(20, 90, 5).setRegions(new KList<>("west")),
                crystal(20, 91, 6).setRegions(new KList<>("north", "east")),
                crystal(900, 92, 7).setFight(false));

        assertEquals(List.of(
                new NativeDragonCrystal(-20, 90, 5, true),
                new NativeDragonCrystal(20, 91, 6, true),
                new NativeDragonCrystal(900, 92, 7, false)), IrisDragonCrystal.resolve(dimension,
                ProceduralStream.of((x, z) -> x < 0 ? west : east, Interpolated.of(region -> 0D, value -> null))));
    }

    @Test
    public void crystalsOfTheFightStandWhereTheGameLoadsTheirChunks() {
        crystal(-144, 90, 159).validate(-64, 320);
        crystal(160, 90, 0).setFight(false).validate(-64, 320);
        assertThrows(IllegalArgumentException.class, () -> crystal(160, 90, 0).validate(-64, 320));
        assertThrows(IllegalArgumentException.class, () -> crystal(0, 90, -145).validate(-64, 320));
    }

    @Test
    public void faultsNameTheirEntry() {
        IllegalArgumentException fault = assertThrows(IllegalArgumentException.class,
                () -> IrisDragonCrystal.resolve(dimension(crystal(0, 90, 0), new IrisDragonCrystal()), null));
        assertTrue(fault.getMessage(), fault.getMessage().startsWith("Invalid dragonCrystals[1] in dimension"));
        assertThrows(IllegalArgumentException.class, () -> IrisDragonCrystal.resolve(dimension(crystal(0, 5000, 0)), null));
    }

    private static IrisDimension dimension(IrisDragonCrystal... crystals) {
        return new IrisDimension().setDragonCrystals(new KList<>(crystals));
    }

    private static IrisDragonCrystal crystal(int x, int y, int z) {
        return new IrisDragonCrystal().setPosition(new IrisPosition(x, y, z));
    }

    private static IrisRegion region(String key) {
        IrisRegion region = mock(IrisRegion.class);
        when(region.getLoadKey()).thenReturn(key);
        return region;
    }
}
