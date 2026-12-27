package art.arcane.iris.structure.object;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.volmlib.nativelib.terrain.NativeDragonGateway;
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

public class IrisDragonGatewayTest {
    @Test
    public void aDimensionHasNoneOfItsOwn() {
        assertEquals(List.of(), IrisDragonGateway.resolve(new IrisDimension(), null));
    }

    @Test
    public void onlyTheGatewaysOfTheRegionAtTheirPlaceExist() {
        IrisRegion west = region("west");
        IrisRegion east = region("east");
        IrisDimension dimension = dimension(
                gateway(-200, 90, 5).setRegions(new KList<>("west")),
                gateway(200, 90, 5).setRegions(new KList<>("west")),
                gateway(200, 91, 6).setRegions(new KList<>("north", "east")),
                gateway(150, 92, 7));

        assertEquals(List.of(
                new NativeDragonGateway(-200, 90, 5, -196, 89, 5),
                new NativeDragonGateway(200, 91, 6, 204, 90, 6),
                new NativeDragonGateway(150, 92, 7, 154, 91, 7)), IrisDragonGateway.resolve(dimension,
                ProceduralStream.of((x, z) -> x < 0 ? west : east, Interpolated.of(region -> 0D, value -> null))));
    }

    @Test
    public void theyStandWhereTheFightReachesAndTheirFrameFits() {
        gateway(-512, 90, 511).validate(-64, 320);
        gateway(0, -62, 0).validate(-64, 320);
        gateway(0, 317, 0).validate(-64, 320);
        assertRefused(gateway(512, 90, 0), "position.x and position.z");
        assertRefused(gateway(0, 90, -513), "position.x and position.z");
        assertRefused(gateway(0, -63, 0), "position.y");
        assertRefused(gateway(0, 318, 0), "position.y");
    }

    @Test
    public void nobodyComesBackIntoTheFrame() {
        assertRefused(gateway(0, 90, 0).setReturnPosition(null), "returnPosition is required.");
        assertRefused(gateway(0, 90, 0).setReturnPosition(new IrisPosition(0, 400, 9)), "returnPosition.y");
        for (int[] inside : new int[][]{{0, 0, 0}, {1, 2, -1}, {-1, -3, 1}}) {
            assertRefused(gateway(5, 90, 5).setReturnPosition(new IrisPosition(5 + inside[0], 90 + inside[1], 5 + inside[2])),
                    "returnPosition must be outside");
        }
        for (int[] outside : new int[][]{{2, 0, 0}, {0, 3, 0}, {0, -4, 0}, {0, 0, -2}}) {
            gateway(5, 90, 5).setReturnPosition(new IrisPosition(5 + outside[0], 90 + outside[1], 5 + outside[2])).validate(-64, 320);
        }
    }

    @Test
    public void faultsNameTheirEntry() {
        IllegalArgumentException fault = assertThrows(IllegalArgumentException.class,
                () -> IrisDragonGateway.resolve(dimension(gateway(0, 90, 0), new IrisDragonGateway()), null));
        assertTrue(fault.getMessage(), fault.getMessage().startsWith("Invalid dragonGateways[1] in dimension"));
    }

    private static void assertRefused(IrisDragonGateway gateway, String reason) {
        IllegalArgumentException fault = assertThrows(IllegalArgumentException.class, () -> gateway.validate(-64, 320));
        assertTrue(fault.getMessage(), fault.getMessage().startsWith(reason));
    }

    private static IrisDimension dimension(IrisDragonGateway... gateways) {
        return new IrisDimension().setDragonGateways(new KList<>(gateways));
    }

    private static IrisDragonGateway gateway(int x, int y, int z) {
        return new IrisDragonGateway().setPosition(new IrisPosition(x, y, z)).setReturnPosition(new IrisPosition(x + 4, y - 1, z));
    }

    private static IrisRegion region(String key) {
        IrisRegion region = mock(IrisRegion.class);
        when(region.getLoadKey()).thenReturn(key);
        return region;
    }
}
