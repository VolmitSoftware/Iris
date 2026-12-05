package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.PackEnvironment;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.spi.PlatformSource;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.iris.world.loot.IrisVanillaLootTable;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class IrisObjectPlacementLootTableTest {
    private static final long PICK_SEED = 7L;

    private final ResourceLoader<IrisLootTable> lootLoader = lootLoader();
    private final PlatformRegistries registries = mock(PlatformRegistries.class);
    private IrisData data;
    private NativeBlockState northChest;
    private NativeBlockState southChest;
    private NativeBlockState barrel;
    private NativeBlockState stone;
    private NativeBlockState customChest;

    @Before
    public void createStates() {
        data = mock(IrisData.class);
        when(data.getLootLoader()).thenReturn(lootLoader);
        PackEnvironment environment = environmentWith(registries);
        when(data.getEnvironment()).thenReturn(environment);
        northChest = state("minecraft:chest[facing=north]", true);
        southChest = state("minecraft:chest[facing=south]", true);
        barrel = state("minecraft:barrel[facing=up]", true);
        stone = state("minecraft:stone", false);
        customChest = customState("craftengine:fancy_chest", northChest);
    }

    @Test
    public void exactFilterWinsOverMaterialAndGlobalTables() {
        Tables tables = placementWithEveryKind(northChest);

        assertSame(tables.exact(), tableFor(tables.placement(), northChest));
    }

    @Test
    public void materialFilterMatchesOtherStatesOfTheSameBlock() {
        Tables tables = placementWithEveryKind(northChest);

        assertSame(tables.basic(), tableFor(tables.placement(), southChest));
    }

    @Test
    public void globalTableAppliesToStorageOfAnotherBlock() {
        Tables tables = placementWithEveryKind(northChest);

        assertSame(tables.global(), tableFor(tables.placement(), barrel));
    }

    @Test
    public void blocksWithoutStorageGetNoTable() {
        Tables tables = placementWithEveryKind(northChest);

        assertNull(tableFor(tables.placement(), stone));
    }

    @Test
    public void customBlockFilterGroupsByTheBlockItPlaces() {
        IrisLootTable basic = table("basic");
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setLoot(new KList<>(loot("basic", false, customChest)));

        assertSame(basic, tableFor(placement, southChest));
    }

    @Test
    public void vanillaTableCarriesTheKeyThePlatformFoundItUnder() {
        when(registries.lootTableKeyOrNull("chests/simple_dungeon")).thenReturn("minecraft:chests/simple_dungeon");
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setVanillaLoot(new KList<>(vanillaLoot("chests/simple_dungeon")));

        IrisLootTable picked = tableFor(placement, barrel);

        assertEquals(new IrisVanillaLootTable("minecraft:chests/simple_dungeon"), picked);
    }

    @Test
    public void vanillaTableThePlatformCannotFindIsLeftOut() {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setVanillaLoot(new KList<>(vanillaLoot("chests/missing")));

        assertNull(tableFor(placement, barrel));
    }

    private IrisLootTable tableFor(IrisObjectPlacement placement, NativeBlockState state) {
        return placement.getTable(state, data, new RNG(PICK_SEED));
    }

    private Tables placementWithEveryKind(NativeBlockState filter) {
        IrisLootTable global = table("global");
        IrisLootTable basic = table("basic");
        IrisLootTable exact = table("exact");
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setLoot(new KList<>(
                loot("global", false),
                loot("basic", false, filter),
                loot("exact", true, filter)));
        return new Tables(placement, global, basic, exact);
    }

    private IrisLootTable table(String name) {
        IrisLootTable table = mock(IrisLootTable.class);
        when(lootLoader.load(name)).thenReturn(table);
        return table;
    }

    private IrisObjectLoot loot(String name, boolean exact, NativeBlockState... filter) {
        IrisObjectLoot loot = mock(IrisObjectLoot.class);
        when(loot.getName()).thenReturn(name);
        when(loot.getWeight()).thenReturn(1);
        when(loot.isExact()).thenReturn(exact);
        when(loot.getFilter()).thenReturn(declaredFilter(filter.length));
        when(loot.getFilter(data)).thenReturn(new KList<>(filter));
        return loot;
    }

    private static IrisObjectVanillaLoot vanillaLoot(String name) {
        IrisObjectVanillaLoot loot = new IrisObjectVanillaLoot();
        loot.setName(name);
        return loot;
    }

    private static KList<IrisBlockData> declaredFilter(int size) {
        KList<IrisBlockData> declared = new KList<>();
        for (int index = 0; index < size; index++) {
            declared.add(new IrisBlockData());
        }
        return declared;
    }

    private static NativeBlockState state(String key, boolean storageChest) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn(key);
        when(state.isStorageChest()).thenReturn(storageChest);
        when(state.placementBaseState()).thenReturn(state);
        return state;
    }

    private static NativeBlockState customState(String key, NativeBlockState base) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn(key);
        when(state.isCustom()).thenReturn(true);
        when(state.placementBaseState()).thenReturn(base);
        return state;
    }

    private static PackEnvironment environmentWith(PlatformRegistries registries) {
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.registries()).thenReturn(registries);
        PackEnvironment environment = mock(PackEnvironment.class);
        when(environment.platform()).thenReturn(PlatformSource.of(platform));
        return environment;
    }

    @SuppressWarnings("unchecked")
    private static ResourceLoader<IrisLootTable> lootLoader() {
        return mock(ResourceLoader.class);
    }

    private record Tables(IrisObjectPlacement placement, IrisLootTable global, IrisLootTable basic, IrisLootTable exact) {
    }
}
