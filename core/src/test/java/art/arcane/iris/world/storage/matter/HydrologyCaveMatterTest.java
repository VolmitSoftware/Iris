package art.arcane.iris.world.storage.matter;

import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.testsupport.KeyedBlockState;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterSlice;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class HydrologyCaveMatterTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    private static final String SAVED_CAVE_CELLS = "000000020000000200000002010000000001a16ef850cf00010000007200376172742e617263616e652e697269732e656e67696e652e687964726f6c6f67792e636176652e487964726f6c6f67794361766543656c6c08040100057269766572000c697269733a666c6f6f64656402000572697665720000030005776174657200000400046c61766100009180b004";

    private final Set<String> missing = new HashSet<>();

    @Before
    public void bindBlocks() {
        IrisPlatform platform = mock(IrisPlatform.class);
        PlatformRegistries registries = mock(PlatformRegistries.class);
        when(platform.registries()).thenReturn(registries);
        when(registries.decodeBlockState(anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0);
            return missing.contains(key) ? null : new KeyedBlockState(key);
        });
        IrisPlatforms.bind(platform);
    }

    @After
    public void unbindBlocks() {
        IrisPlatforms.unbind();
    }

    @Test
    public void caveCellsSavedByEarlierWorldsStillLoad() throws IOException {
        IrisMatterSupport.ensureRegistered();
        Matter matter = Matter.read(new ByteArrayInputStream(HexFormat.of().parseHex(SAVED_CAVE_CELLS)));
        MatterSlice<HydrologyCaveCell> cells = matter.getSlice(HydrologyCaveCell.class);

        assertEquals(new HydrologyCaveCell(HydrologyCaveAction.WET_SOURCE, "river").in("iris:flooded"), cells.get(0, 0, 0));
        assertEquals("a saved falling-fluid cell loads as a wet source",
                new HydrologyCaveCell(HydrologyCaveAction.WET_SOURCE, "river"), cells.get(1, 0, 0));
        assertEquals(new HydrologyCaveCell(HydrologyCaveAction.DRY_AIR, "water"), cells.get(0, 1, 1));
        assertEquals(new HydrologyCaveCell(HydrologyCaveAction.SEAL_GUARD, "lava"), cells.get(1, 1, 1));
        assertNull(cells.get(1, 1, 0));
    }

    @Test
    public void everyActionAndProfileRoundTrips() throws IOException {
        HydrologyCaveMatter matter = new HydrologyCaveMatter();
        for (HydrologyCaveAction action : HydrologyCaveAction.values()) {
            for (String profileKey : List.of("water", "underworld", "deep_lava")) {
                HydrologyCaveCell expected = cell(action, profileKey);
                HydrologyCaveCell actual = roundTrip(matter, expected);

                assertEquals(expected, actual);
                assertEquals(expected.block() == null ? null : expected.block().key(), actual.block() == null ? null : actual.block().key());
            }
        }
    }

    @Test
    public void aBlockThisServerNoLongerKnowsLoadsAsAGuardOrAnOpenCell() throws IOException {
        HydrologyCaveMatter matter = new HydrologyCaveMatter();
        missing.add("minecraft:brittle_ice");

        assertEquals("a pool keeps its water where the crust block is gone", new HydrologyCaveCell(HydrologyCaveAction.POOL_SOURCE, "water"),
                roundTrip(matter, cell(HydrologyCaveAction.POOL_CRUST, "water")));
        assertEquals("a lining still holds the pool", new HydrologyCaveCell(HydrologyCaveAction.SEAL_GUARD, "water"),
                roundTrip(matter, cell(HydrologyCaveAction.POOL_LINING, "water")));
        assertEquals("a lid falls in", new HydrologyCaveCell(HydrologyCaveAction.CREVASSE_AIR, "water"),
                roundTrip(matter, cell(HydrologyCaveAction.CREVASSE_LID, "water")));
        for (HydrologyCaveAction action : List.of(HydrologyCaveAction.POOL_RIM, HydrologyCaveAction.CREVASSE_BLOCK)) {
            assertEquals(action.name(), new HydrologyCaveCell(HydrologyCaveAction.SEAL_GUARD, "water"), roundTrip(matter, cell(action, "water")));
        }
    }

    private static HydrologyCaveCell cell(HydrologyCaveAction action, String profileKey) {
        return action.placesBlock() ? new HydrologyCaveCell(action, profileKey, new KeyedBlockState("minecraft:brittle_ice"))
                : new HydrologyCaveCell(action, profileKey);
    }

    private static HydrologyCaveCell roundTrip(HydrologyCaveMatter matter, HydrologyCaveCell cell) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        matter.writeNode(cell, new DataOutputStream(bytes));
        return matter.readNode(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
    }

    @Test
    public void savedActionCodesStayFixedWithTheFallingFluidCodeReserved() throws IOException {
        HydrologyCaveMatter matter = new HydrologyCaveMatter();
        Map<HydrologyCaveAction, Integer> codes = new LinkedHashMap<>();
        codes.put(HydrologyCaveAction.WET_SOURCE, 1);
        codes.put(HydrologyCaveAction.DRY_AIR, 3);
        codes.put(HydrologyCaveAction.SEAL_GUARD, 4);
        codes.put(HydrologyCaveAction.POOL_SOURCE, 5);
        codes.put(HydrologyCaveAction.POOL_FALL, 15);
        codes.put(HydrologyCaveAction.POOL_LIP, 16);
        codes.put(HydrologyCaveAction.SPRING_SOURCE, 6);
        codes.put(HydrologyCaveAction.POOL_LINING, 7);
        codes.put(HydrologyCaveAction.POOL_CRUST, 8);
        codes.put(HydrologyCaveAction.POOL_AIR, 9);
        codes.put(HydrologyCaveAction.POOL_RIM, 10);
        codes.put(HydrologyCaveAction.CREVASSE_SOURCE, 11);
        codes.put(HydrologyCaveAction.CREVASSE_LID, 12);
        codes.put(HydrologyCaveAction.CREVASSE_AIR, 13);
        codes.put(HydrologyCaveAction.CREVASSE_BLOCK, 14);
        assertEquals(List.copyOf(codes.keySet()), List.of(HydrologyCaveAction.values()));
        for (Map.Entry<HydrologyCaveAction, Integer> entry : codes.entrySet()) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            matter.writeNode(cell(entry.getKey(), "water"), new DataOutputStream(bytes));
            assertEquals((int) entry.getValue(), bytes.toByteArray()[0]);
        }
        assertEquals(new HydrologyCaveCell(HydrologyCaveAction.WET_SOURCE, "river"),
                matter.readNode(new DataInputStream(new ByteArrayInputStream(new byte[]{2, 0, 5, 'r', 'i', 'v', 'e', 'r', 0, 0}))));
        HydrologyCaveCell pool = new HydrologyCaveCell(HydrologyCaveAction.POOL_SOURCE, "water");
        assertTrue(pool.isWet());
        assertTrue(pool.carves());
        assertTrue(pool.asCavern().isWater());
        HydrologyCaveCell spring = new HydrologyCaveCell(HydrologyCaveAction.SPRING_SOURCE, "lava");
        assertTrue(spring.isWet());
        assertTrue(spring.carves());
        assertEquals(spring, matter.readNode(new DataInputStream(new ByteArrayInputStream(new byte[]{6, 0, 4, 'l', 'a', 'v', 'a', 0, 0}))));
    }

    @Test
    public void biomesAreSavedAndInvalidActionsRefused() throws IOException {
        HydrologyCaveMatter matter = new HydrologyCaveMatter();
        HydrologyCaveCell expected = new HydrologyCaveCell(HydrologyCaveAction.DRY_AIR, "water");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        matter.writeNode(expected, new DataOutputStream(bytes));

        assertArrayEquals(new byte[]{3, 0, 5, 'w', 'a', 't', 'e', 'r', 0, 0}, bytes.toByteArray());
        assertEquals(expected, matter.readNode(
                new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))));
        byte[] painted = {3, 0, 5, 'w', 'a', 't', 'e', 'r', 0, 4, 'm', 'o', 's', 's'};
        bytes.reset();
        matter.writeNode(expected.in("moss"), new DataOutputStream(bytes));
        assertArrayEquals(painted, bytes.toByteArray());
        assertEquals(expected.in("moss"), matter.readNode(new DataInputStream(new ByteArrayInputStream(painted))));
        assertThrows(IOException.class, () -> matter.readNode(
                new DataInputStream(new ByteArrayInputStream(new byte[]{99}))));
        assertThrows(IOException.class, () -> matter.readNode(
                new DataInputStream(new ByteArrayInputStream(new byte[]{0, 0, 5, 'w', 'a', 't', 'e', 'r', 0, 0}))));
        assertThrows(IllegalArgumentException.class, () -> new HydrologyCaveCell(HydrologyCaveAction.WET_SOURCE, " "));
    }
}
