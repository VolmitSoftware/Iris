package art.arcane.iris.generation.mantle;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.datapack.terrain.LandBend;
import art.arcane.iris.generation.land.SampleLand;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.IrisRegionEntry;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectTranslate;
import art.arcane.iris.testsupport.LandScene;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import art.arcane.volmlib.util.collection.KList;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class LandObjectsTest {
    private static final LandBend SLOPE = (x, z) -> (x - 60) / 4 + z / 16;
    private static final String POST = "minecraft:oak_log";
    private static final String STAKE = "minecraft:birch_log";

    @ClassRule
    public static final PlatformBinding PLATFORM = LandScene.platform();

    private IrisSettings previousSettings;

    @Before
    public void bindSettings() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
    }

    @After
    public void restoreSettings() {
        IrisSettings.settings = previousSettings;
    }

    /** The lowest layer of an object takes the place of the ground block, on every ground of Iris. */
    @Test
    public void objectsOfTheRegionStandInTheGroundBlockFlatAndOnASlope() {
        for (LandBend bend : new LandBend[]{(x, z) -> 0, SLOPE}) {
            LandScene scene = scene(bend);
            scene.landRegion.setObjects(new KList<>(often(POST).setGroundWhitelist(new KList<>("minecraft:grass_block"))));
            Recorder placed = generate(scene, 1, 5, 1, 3);

            assertTrue(placed.blocks.size() + " blocks", placed.blocks.size() > 60);
            ObjectTerrainSampler terrain = new ObjectTerrainSampler(scene.engine);
            for (Written block : placed.blocks) {
                assertEquals("at " + block, scene.ground(block.x(), block.z()), block.y());
                assertEquals("minecraft:grass_block", terrain.block(block.x(), block.y(), block.z(), false, false).key());
            }
        }
    }

    @Test
    public void whereLandBeginsEachRegionPlacesOnlyInItsOwnColumns() {
        LandScene scene = scene((x, z) -> 0);
        scene.landRegion.setObjects(new KList<>(often(POST)));
        scene.irisRegion.setObjects(new KList<>(often(STAKE)));
        Recorder placed = generate(scene, 0, 0, 0, 8);

        for (Written block : placed.blocks) {
            assertEquals(block.toString(), scene.isLand(block.x(), block.z()) ? POST : STAKE, block.key());
        }
        assertEquals(Set.of(POST, STAKE), Set.copyOf(placed.blocks.stream().map(Written::key).toList()));
    }

    @Test
    public void separatedObjectsKeepTheirRuleWhereLandBegins() {
        LandScene scene = scene((x, z) -> 0);
        scene.landRegion.setObjects(new KList<>(often(POST).setSeparation(9)));
        scene.irisRegion.setObjects(new KList<>(often(POST).setSeparation(9)));
        Recorder placed = generate(scene, -1, 1, -1, 9);

        assertTrue(placed.blocks.size() + " blocks", placed.blocks.size() > 10);
        assertTrue(placed.blocks.stream().anyMatch(block -> scene.isLand(block.x(), block.z())));
        assertFalse(placed.blocks.stream().allMatch(block -> scene.isLand(block.x(), block.z())));
        for (Written block : placed.blocks) {
            assertEquals(1, placed.blocks.stream().filter(other -> Math.hypot(other.x() - block.x(), other.z() - block.z()) < 9).count());
        }
    }

    @Test
    public void noObjectStandsInAVillageOfTheLand() {
        LandScene scene = scene(SLOPE);
        scene.landRegion.setObjects(new KList<>(often(POST)));
        NativeStructureVolume village = new NativeStructureVolume("minecraft:village_plains", 40, 0, 20, 63, 200, 51, null);
        when(scene.engine.getNativeStructureVolumes(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(new KList<>(village));
        Recorder placed = generate(scene, 1, 5, 1, 3);

        assertTrue(placed.blocks.size() + " blocks", placed.blocks.size() > 60);
        assertTrue(placed.blocks.stream().noneMatch(block -> block.x() >= 40 && block.x() <= 63 && block.z() >= 20 && block.z() <= 51));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void aChunkReachesAsFarAsTheObjectsOfItsSides() {
        LandScene scene = scene((x, z) -> 0);
        scene.landRegion.setObjects(new KList<>(often(POST).setTranslate(new IrisObjectTranslate().setX(40))));
        scene.irisRegion.setObjects(new KList<>(often(STAKE)));
        scene.irisBiome.setObjects(new KList<>(often(STAKE).setTranslate(new IrisObjectTranslate().setX(9))));
        scene.dimension.setRegions(IrisRegionEntry.plainList("iris", "land"));
        ResourceLoader<IrisRegion> regions = mock(ResourceLoader.class);
        when(regions.load("iris")).thenReturn(scene.irisRegion);
        when(regions.load("land")).thenReturn(scene.landRegion);
        when(scene.data.getRegionLoader()).thenReturn(regions);
        MantleObjectComponent component = new MantleObjectComponent(scene.engineMantle);

        assertEquals("the land's", 40, component.reachOf(3, 3, scene.complex));
        assertEquals("the biome's", 9, component.reachOf(-2, 3, scene.complex));
        assertEquals("both", 40, component.reachOf(0, 3, scene.complex));
    }

    @Test
    public void aSearchKnowsTheObjectsOfBothSides() {
        LandScene scene = scene((x, z) -> 0);
        scene.landRegion.setObjects(new KList<>(often(POST).setDensity(9)));
        scene.irisRegion.setObjects(new KList<>(often(STAKE).setDensity(9)));
        MantleObjectComponent component = new MantleObjectComponent(scene.engineMantle);

        assertEquals(Set.of(POST, STAKE), component.guess(0, 3));
        assertEquals(Set.of(POST), component.guess(3, 3));
        assertEquals(Set.of(STAKE), component.guess(-2, 3));
    }

    private static IrisObjectPlacement often(String object) {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setPlace(new KList<>(object));
        placement.setChance(1.1D);
        return placement.setDensity(6);
    }

    @SuppressWarnings("unchecked")
    private static LandScene scene(LandBend bend) {
        LandScene scene = new LandScene(bend);
        ResourceLoader<IrisObject> objects = mock(ResourceLoader.class);
        when(objects.load(anyString())).thenAnswer(call -> {
            IrisObject object = new IrisObject(1, 1, 1);
            object.setUnsigned(0, 0, 0, LandScene.state(call.getArgument(0)));
            object.setLoadKey(call.getArgument(0));
            return object;
        });
        when(scene.data.getObjectLoader()).thenReturn(objects);
        return scene;
    }

    private static Recorder generate(LandScene scene, int firstX, int lastX, int firstZ, int lastZ) {
        MantleObjectComponent component = new MantleObjectComponent(scene.engineMantle);
        Recorder placed = new Recorder(scene);
        for (int x = firstX; x <= lastX; x++) {
            for (int z = firstZ; z <= lastZ; z++) {
                component.generateOrigin(placed, x, z, scene.context(x, z));
            }
        }
        return placed;
    }

    private record Written(int x, int y, int z, String key) {
    }

    /** Answers from the scene and keeps what is placed. */
    private static final class Recorder implements ObjectPassPlacer {
        private final LandScene scene;
        private final ObjectTerrainSampler terrain;
        private final List<Written> blocks = new ArrayList<>();

        private Recorder(LandScene scene) {
            this.scene = scene;
            this.terrain = new ObjectTerrainSampler(scene.engine);
        }

        @Override
        public <T> T getDataIfPresent(int x, int y, int z, Class<T> type) {
            return null;
        }

        @Override
        public byte[] getCarvedColumn(int x, int z, int height) {
            return new byte[height];
        }

        @Override
        public int getHighest(int x, int z, IrisData data) {
            return getHighest(x, z, data, false);
        }

        @Override
        public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
            return ignoreFluid ? scene.ground(x, z) : Math.max(scene.ground(x, z), scene.waterHead(x, z));
        }

        @Override
        public void set(int x, int y, int z, NativeBlockState state) {
            blocks.add(new Written(x, y, z, state.key()));
        }

        @Override
        public NativeBlockState get(int x, int y, int z) {
            return null;
        }

        @Override
        public NativeBlockState getTerrain(int x, int y, int z) {
            if (!scene.isLand(x, z)) {
                return LandScene.state(y <= scene.ground(x, z) ? "stone" : "air");
            }
            NativeBlockState block = terrain.block(x, y, z, false, false);
            return block == null ? LandScene.state("air") : block;
        }

        @Override
        public boolean isPreventingDecay() {
            return false;
        }

        @Override
        public boolean isCarved(int x, int y, int z) {
            return false;
        }

        @Override
        public boolean isSolid(int x, int y, int z) {
            return false;
        }

        @Override
        public boolean isUnderwater(int x, int z) {
            return scene.waterHead(x, z) > scene.ground(x, z);
        }

        @Override
        public int getFluidHeight() {
            return SampleLand.FLUID_HEIGHT - LandScene.MIN_HEIGHT;
        }

        @Override
        public boolean isDebugSmartBore() {
            return false;
        }

        @Override
        public void setTile(int x, int y, int z, TileData tile) {
        }

        @Override
        public <T> void setData(int x, int y, int z, T data) {
        }

        @Override
        public Engine getEngine() {
            return scene.engine;
        }
    }
}
