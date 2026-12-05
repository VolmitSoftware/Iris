package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.block.IrisCustomData;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.platform.bukkit.BukkitBlockResolution;
import art.arcane.iris.testsupport.BukkitTestServer;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import io.papermc.paper.registry.RegistryAccess;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.Set;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class IrisObjectPlacementLootTableTest {
    private static final long PICK_SEED = 7L;
    private static final Set<Material> STORAGE_CHESTS = Set.of(Material.CHEST, Material.BARREL);

    private final ResourceLoader<IrisLootTable> lootLoader = lootLoader();
    private IrisData data;
    private NativeBlockState northChest;
    private NativeBlockState southChest;
    private NativeBlockState barrel;
    private NativeBlockState stone;
    private NativeBlockState customChest;

    @BeforeClass
    public static void installServer() {
        BukkitTestServer.install();
    }

    @Before
    public void createStates() {
        data = mock(IrisData.class);
        when(data.getLootLoader()).thenReturn(lootLoader);
        northChest = state("minecraft:chest[facing=north]", Material.CHEST, true);
        southChest = state("minecraft:chest[facing=south]", Material.CHEST, true);
        barrel = state("minecraft:barrel[facing=up]", Material.BARREL, true);
        stone = state("minecraft:stone", Material.STONE, false);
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
        IrisObjectPlacement placement = placementWith(loot("basic", false, customChest));

        assertSame(basic, tableFor(placement, southChest));
    }

    private IrisLootTable tableFor(IrisObjectPlacement placement, NativeBlockState state) {
        try (MockedStatic<RegistryAccess> registries = mockStatic(RegistryAccess.class)) {
            registries.when(RegistryAccess::registryAccess).thenReturn(BukkitTestServer.registryAccess());
            return storageAwareTableFor(placement, state);
        }
    }

    private IrisLootTable storageAwareTableFor(IrisObjectPlacement placement, NativeBlockState state) {
        try (MockedStatic<BukkitBlockResolution> resolution = mockStatic(BukkitBlockResolution.class)) {
            resolution.when(() -> BukkitBlockResolution.isStorageChest(any(BlockData.class)))
                    .thenAnswer(call -> STORAGE_CHESTS.contains(((BlockData) call.getArgument(0)).getMaterial()));
            return placement.getTable(state, data, new RNG(PICK_SEED));
        }
    }

    private Tables placementWithEveryKind(NativeBlockState filter) {
        IrisLootTable global = table("global");
        IrisLootTable basic = table("basic");
        IrisLootTable exact = table("exact");
        IrisObjectPlacement placement = placementWith(
                loot("global", false),
                loot("basic", false, filter),
                loot("exact", true, filter));
        return new Tables(placement, global, basic, exact);
    }

    private IrisLootTable table(String name) {
        IrisLootTable table = mock(IrisLootTable.class);
        when(lootLoader.load(name)).thenReturn(table);
        return table;
    }

    private IrisObjectLoot loot(String name, boolean exact, NativeBlockState... filter) {
        IrisObjectLoot loot = mock(IrisObjectLoot.class);
        KList<IrisBlockData> declared = new KList<>();
        for (int index = 0; index < filter.length; index++) {
            declared.add(new IrisBlockData());
        }
        when(loot.getName()).thenReturn(name);
        when(loot.getWeight()).thenReturn(1);
        when(loot.isExact()).thenReturn(exact);
        when(loot.getFilter()).thenReturn(declared);
        when(loot.getFilter(data)).thenReturn(new KList<>(filter));
        return loot;
    }

    private static IrisObjectPlacement placementWith(IrisObjectLoot... loot) {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setLoot(new KList<>(loot));
        return placement;
    }

    private static NativeBlockState state(String key, Material material, boolean storageChest) {
        BlockData handle = mock(BlockData.class);
        when(handle.getMaterial()).thenReturn(material);
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn(key);
        when(state.isStorageChest()).thenReturn(storageChest);
        when(state.placementBaseState()).thenReturn(state);
        when(state.nativeHandle()).thenReturn(handle);
        return state;
    }

    private static NativeBlockState customState(String key, NativeBlockState base) {
        IrisCustomData handle = IrisCustomData.of((BlockData) base.nativeHandle(), Identifier.fromString(key));
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn(key);
        when(state.isCustom()).thenReturn(true);
        when(state.placementBaseState()).thenReturn(base);
        when(state.nativeHandle()).thenReturn(handle);
        return state;
    }

    @SuppressWarnings("unchecked")
    private static ResourceLoader<IrisLootTable> lootLoader() {
        return mock(ResourceLoader.class);
    }

    private record Tables(IrisObjectPlacement placement, IrisLootTable global, IrisLootTable basic, IrisLootTable exact) {
    }
}
