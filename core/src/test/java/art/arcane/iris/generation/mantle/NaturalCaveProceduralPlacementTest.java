package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.cave.CarvingMode;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.procedural.part.ResolvedProceduralObject;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.subterrain.IrisSubterrainFeature;
import art.arcane.iris.generation.subterrain.IrisSubterrainFluid;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlan;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.subterrain.SubterrainPosition;
import art.arcane.iris.generation.subterrain.SubterrainRoom;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.IrisObjectTranslate;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.nativelib.terrain.BlockStateKey;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.RNG;
import com.google.gson.Gson;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class NaturalCaveProceduralPlacementTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    private final Map<String, NativeBlockState> states = new HashMap<>();

    @Before
    public void bindPlatform() {
        IrisPlatforms.unbind();
        PlatformRegistries registries = mock(PlatformRegistries.class);
        when(registries.block(anyString())).thenAnswer(invocation -> state(invocation.getArgument(0)));
        when(registries.blockOrNull(anyString())).thenAnswer(invocation -> state(invocation.getArgument(0)));
        when(registries.blockOrNull(anyString(), eq(false))).thenAnswer(invocation -> state(invocation.getArgument(0)));
        IrisPlatform platform = mock(IrisPlatform.class);
        when(platform.registries()).thenReturn(registries);
        IrisPlatforms.bind(platform);
    }

    @After
    public void unbindPlatform() {
        IrisPlatforms.unbind();
        states.clear();
    }

    @Test
    public void roomProportionalFormationRestsOnActualFloorWithoutTranslation() {
        Fixture fixture = fixture(new FixtureOptions(IrisSubterrainFluid.WATER, 0));
        CaveRoom room = CaveRoom.measure(fixture.placer(), fixture.x(), fixture.floorY() + 3, fixture.z());
        assertEquals(fixture.room().vaultHeight(), room.height());
        ProceduralObject vault = new Gson().fromJson("""
                {"variants":1,"params":[{"name":"room","value":300}],"materials":[{"role":"rock","block":"minecraft:stone"}],
                 "parts":[{"stem":{"length":{"param":"room","times":0.3},"radius":0.5}}]}""", ProceduralObject.class);
        Gson gson = new Gson();
        when(fixture.data().getGson()).thenReturn(gson);
        IrisObject object = new ResolvedProceduralObject("formations/vault", vault, fixture.data()).roomVariant(room.height(), 0).orElseThrow();

        assertTrue(object.getH() <= Math.floor(room.height() * 0.3) + 2);
        assertTrue(object.getH() > 3);
        assertFloorPlacement(object, cavePlacement(0), fixture);
    }

    @Test
    public void crystalBaseAndRotatedShardsRestAboveProtectedCenoteFloor() {
        for (double angle : List.of(0D, 30D)) {
            Fixture fixture = fixture(new FixtureOptions(IrisSubterrainFluid.WATER, 0));
            assertFloorPlacement(crystal(), cavePlacement(angle), fixture);
        }
    }

    @Test
    public void submergedCoralUsesOwnedFluidHeadAboveGlobalWaterAndWaterlogsOnlyInWater() {
        for (IrisSubterrainFluid fluid : IrisSubterrainFluid.values()) {
            Fixture fixture = fixture(new FixtureOptions(fluid, 12));
            assertTrue(fixture.room().floorY() > fixture.placer().getFluidHeight(fixture.x(), fixture.z()));
            IrisObject coral = box(3, 6, 3, "minecraft:tube_coral[waterlogged=true]");
            IrisObjectPlacement placement = cavePlacement(0);
            placement.setUnderwater(true);
            assertFloorPlacement(coral, placement, fixture);
            SubterrainCell.Kind expected = fluid == IrisSubterrainFluid.WATER ? SubterrainCell.Kind.WATER : SubterrainCell.Kind.LAVA;
            for (Map.Entry<SubterrainPosition, NativeBlockState> entry : fixture.writes().entrySet()) {
                SubterrainPosition position = entry.getKey();
                assertEquals(expected, fixture.planner().sample(position.x(), position.y(), position.z()).kind());
                assertEquals(entry.getValue().key(), fluid == IrisSubterrainFluid.WATER, entry.getValue().isWaterLogged());
            }
        }
    }

    @Test
    public void authoredDownwardTranslationStillRejectsWholeObjectAtProtectedFloor() {
        Fixture fixture = fixture(new FixtureOptions(IrisSubterrainFluid.WATER, 0));
        IrisObject object = crystal();
        IrisObjectPlacement placement = cavePlacement(0).setTranslate(new IrisObjectTranslate().setY(-1));
        CaveObjectPlacementTransaction transaction = transaction(fixture);
        int firstAirY = MantleObjectComponent.proceduralFloorY(fixture.placer(), fixture.x(), fixture.floorY() + 3, fixture.z());
        int result = object.placeOnFloor(fixture.x(), firstAirY, fixture.z(), transaction, placement, new RNG(17L),
                (position, block) -> transaction.setData(position.getX(), position.getY(), position.getZ(), "natural-crystal@1"), fixture.data());
        assertTrue(result >= 0);
        assertEquals(CaveObjectPlacementTransaction.CommitResult.REJECTED_SUBTERRAIN, transaction.commit());
        assertTrue(fixture.writes().isEmpty());
        assertTrue(fixture.metadata().isEmpty());
        assertTrue(fixture.placer().get(fixture.x(), fixture.floorY(), fixture.z()).isSolid());
    }

    private void assertFloorPlacement(IrisObject object, IrisObjectPlacement placement, Fixture fixture) {
        assertFalse(placement.isBottom());
        assertEquals(0, placement.getTranslate().getY());
        CaveObjectPlacementTransaction transaction = transaction(fixture);
        int firstAirY = MantleObjectComponent.proceduralFloorY(fixture.placer(), fixture.x(), fixture.floorY() + 3, fixture.z());
        assertEquals(fixture.floorY() + 1, firstAirY);
        int result = object.placeOnFloor(fixture.x(), firstAirY, fixture.z(), transaction, placement, new RNG(17L),
                (position, block) -> transaction.setData(position.getX(), position.getY(), position.getZ(), "natural@1"), fixture.data());
        assertTrue(result >= 0);
        assertTrue(fixture.writes().isEmpty());
        assertTrue(fixture.metadata().isEmpty());
        assertEquals(CaveObjectPlacementTransaction.CommitResult.COMMITTED, transaction.commit());
        assertFalse(fixture.writes().isEmpty());
        int lowest = Integer.MAX_VALUE;
        for (SubterrainPosition position : fixture.writes().keySet()) {
            lowest = Math.min(lowest, position.y());
            SubterrainCell cell = fixture.planner().sample(position.x(), position.y(), position.z());
            assertTrue(cell.occupied());
            assertFalse(cell.room().reservedPassage());
            assertTrue(position.y() > cell.room().floorY());
            assertTrue(position.y() < cell.room().ceilingY());
        }
        assertEquals(fixture.floorY() + 1, lowest);
        boolean supported = false;
        for (SubterrainPosition position : fixture.writes().keySet()) {
            if (position.y() == lowest) {
                assertTrue(fixture.placer().get(position.x(), lowest - 1, position.z()).isSolid());
                assertFalse(fixture.writes().containsKey(new SubterrainPosition(position.x(), lowest - 1, position.z())));
                supported = true;
            }
        }
        assertTrue(supported);
        assertFalse(fixture.metadata().isEmpty());
        assertFalse(placement.isBottom());
    }

    private CaveObjectPlacementTransaction transaction(Fixture fixture) {
        return new CaveObjectPlacementTransaction(fixture.placer(), fixture.floorY() + 3, 6);
    }

    /** A base plate with three shards of different height on it. */
    private IrisObject crystal() {
        NativeBlockState block = state("minecraft:amethyst_block");
        IrisObject shards = new IrisObject(5, 6, 5);
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 5; z++) {
                shards.setUnsigned(x, 0, z, block);
            }
        }
        for (int y = 1; y < 6; y++) {
            shards.setUnsigned(2, y, 2, block);
            shards.setUnsigned(1, Math.min(y, 4), 1, block);
            shards.setUnsigned(3, Math.min(y, 3), 2, block);
        }
        return shards;
    }

    private IrisObject box(int width, int height, int depth, String key) {
        NativeBlockState block = state(key);
        IrisObject box = new IrisObject(width, height, depth);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                for (int z = 0; z < depth; z++) {
                    box.setUnsigned(x, y, z, block);
                }
            }
        }
        return box;
    }

    private static IrisObjectPlacement cavePlacement(double angle) {
        IrisObjectPlacement placement = new IrisObjectPlacement().setRotation(IrisObjectRotation.of(angle, 0, 0));
        placement.setCarvingSupport(CarvingMode.CARVING_ONLY);
        return placement;
    }

    private Fixture fixture(FixtureOptions options) {
        IrisSubterrainFeature feature = new IrisSubterrainFeature().setId("natural-room").setProbability(1)
                .setRadius(32).setHeight(40).setFluid(options.fluid()).setFluidDepth(options.fluidDepth())
                .setPillarSpacing(0).setFormationFraction(0).setWorldYRange(new IrisRange(20, 120));
        SubterrainPlanner planner = new SubterrainPlanner(new SubterrainPlanner.Options(List.of(feature), 83L, 0, 256, (x, z) -> "test-region", B::getState));
        SubterrainPlan plan = planner.plansForBounds(0, 0, 512, 512).getFirst();
        int x = plan.centerX() + 8;
        int z = plan.centerZ() + 8;
        SubterrainRoom room = plan.sample(x, plan.centerY(), z).room();
        assertNotNull(room);
        int floorY = room.floorY();
        Engine engine = mock(Engine.class);
        when(engine.getHeight()).thenReturn(256);
        when(engine.getMinHeight()).thenReturn(0);
        when(engine.getHeight(anyInt(), anyInt(), eq(true))).thenReturn(220);
        when(engine.getSubterrainCell(anyInt(), anyInt(), anyInt())).thenAnswer(invocation ->
                planner.sample(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)));
        IrisData data = mock(IrisData.class);
        when(data.getEngine()).thenReturn(engine);
        Map<SubterrainPosition, NativeBlockState> writes = new HashMap<>();
        Map<SubterrainPosition, Object> metadata = new HashMap<>();
        IObjectPlacer placer = mock(IObjectPlacer.class);
        when(placer.getEngine()).thenReturn(engine);
        when(placer.getFluidHeight()).thenReturn(0);
        when(placer.getFluidHeight(anyInt(), anyInt())).thenReturn(0);
        when(placer.isUnderwater(anyInt(), anyInt())).thenReturn(options.fluidDepth() > 0);
        when(placer.get(anyInt(), anyInt(), anyInt())).thenAnswer(invocation -> {
            SubterrainPosition position = new SubterrainPosition(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2));
            NativeBlockState written = writes.get(position);
            if (written != null) {
                return written;
            }
            SubterrainCell cell = planner.sample(position.x(), position.y(), position.z());
            return state(cell.owned() ? cell.material() : "minecraft:stone");
        });
        when(placer.waterlogged(anyInt(), anyInt(), anyInt(), any())).thenCallRealMethod();
        when(placer.isCarved(anyInt(), anyInt(), anyInt())).thenAnswer(invocation ->
                planner.sample(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)).occupied());
        when(placer.isSolid(anyInt(), anyInt(), anyInt())).thenAnswer(invocation ->
                placer.get(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)).isSolid());
        when(placer.isSurfaceSolid(anyInt(), anyInt(), anyInt())).thenAnswer(invocation ->
                placer.isSolid(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)));
        doAnswer(invocation -> {
            writes.put(new SubterrainPosition(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)), invocation.getArgument(3));
            return null;
        }).when(placer).set(anyInt(), anyInt(), anyInt(), any());
        doAnswer(invocation -> {
            metadata.put(new SubterrainPosition(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)), invocation.getArgument(3));
            return null;
        }).when(placer).setData(anyInt(), anyInt(), anyInt(), any());
        return new Fixture(planner, placer, data, room, x, z, floorY, writes, metadata);
    }

    private NativeBlockState state(String key) {
        NativeBlockState cached = states.get(key);
        if (cached != null) {
            return cached;
        }
        NativeBlockState block = mock(NativeBlockState.class);
        int properties = key.indexOf('[');
        String material = properties < 0 ? key : key.substring(0, properties);
        boolean water = material.equals("minecraft:water");
        boolean lava = material.equals("minecraft:lava");
        boolean air = material.endsWith("air");
        when(block.key()).thenReturn(key);
        when(block.materialKey()).thenReturn(material);
        when(block.isSolid()).thenReturn(!air && !water && !lava);
        when(block.isOccluding()).thenReturn(!air && !water && !lava);
        when(block.isAir()).thenReturn(air);
        when(block.isFluid()).thenReturn(water || lava);
        when(block.isWater()).thenReturn(water);
        when(block.isAirOrFluid()).thenReturn(air || water || lava);
        when(block.isWaterLogged()).thenReturn(key.contains("waterlogged=true"));
        when(block.withProperty(anyString(), anyString())).thenAnswer(invocation ->
                state(BlockStateKey.withProperty(key, invocation.getArgument(0), invocation.getArgument(1))));
        states.put(key, block);
        return block;
    }

    private record FixtureOptions(IrisSubterrainFluid fluid, int fluidDepth) {
    }

    private record Fixture(SubterrainPlanner planner, IObjectPlacer placer, IrisData data, SubterrainRoom room,
                           int x, int z, int floorY, Map<SubterrainPosition, NativeBlockState> writes,
                           Map<SubterrainPosition, Object> metadata) {
    }
}
