package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.decoration.WallSide;
import art.arcane.iris.generation.mantle.CaveTerrainSnapshot;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineTarget;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.runtime.SubterrainChunkCells;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.iris.world.IrisWorld;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.lang.reflect.Method;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/** Chunk 31,0 is the last of its plate. Its eastern neighbour is carved, and its plate lies on disk only. */
public class SavedNeighbourPlateTest {
    private static final MatterCavern CAVE = new MatterCavern(true, "cave", (byte) 0);

    @ClassRule
    public static final PlatformBinding PLATFORM = PlatformBinding.mockPlatform();

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Engine engine = mock(Engine.class);
    private final IrisWorld world = IrisWorld.builder().name("saved-plate").minHeight(0).maxHeight(64).build();
    private Mantle<Matter> mantle;

    @Before
    public void saveTheNeighbour() {
        EngineTarget target = mock(EngineTarget.class);
        doReturn(64).when(target).getHeight();
        doReturn(target).when(engine).getTarget();
        doReturn(world).when(engine).getWorld();
        doReturn(64).when(engine).getHeight();
        doReturn(new File(folder.getRoot(), "iris.json")).when(PLATFORM.platform()).dataFile(any(String[].class));
        mantle = openMantle();
        MantleChunk<Matter> neighbour = mantle.useChunk(32, 0);
        neighbour.getOrCreate(1).slice(MatterCavern.class).set(0, 4, 5, CAVE);
        neighbour.flag(MantleFlag.CARVED, true);
        neighbour.release();
        mantle.close();
        mantle = openMantle();
        assertNull(mantle.getLoadedRegion(1, 0));
    }

    @After
    public void closeTheMantle() {
        mantle.close();
    }

    @Test
    public void theWallTowardsItsCaveIsPainted() throws Exception {
        IrisCarveModifier modifier = mock(IrisCarveModifier.class, CALLS_REAL_METHODS);
        doReturn(engine).when(modifier).getEngine();
        IrisCarveScratch scratch = new IrisCarveScratch();
        Arrays.fill(scratch.surfaceHeights, 30);
        MantleChunk<Matter> chunk = mantle.useChunk(31, 0);
        try {
            Method walls = IrisCarveModifier.class.getDeclaredMethod("addCrossChunkBoundaryWalls",
                    Mantle.class, CaveTerrainSnapshot.class, IrisCarveScratch.class, int.class, int.class);
            walls.setAccessible(true);
            walls.invoke(modifier, mantle, CaveTerrainSnapshot.capture(chunk, 31, 0), scratch, 31, 0);
        } finally {
            chunk.release();
        }

        assertEquals(CAVE, scratch.walls.get(15, 20, 5));
        assertTrue(scratch.boundaryMasks[15 * 16 + 5].contains(20));
        assertNull(scratch.walls.get(15, 21, 5));
    }

    @Test
    public void decoratorsMayUseItsWallsExceptWhereItIsCarved() {
        IrisDimension dimension = mock(IrisDimension.class);
        IrisComplex complex = mock(IrisComplex.class);
        EngineMantle engineMantle = mock(EngineMantle.class);
        doReturn(dimension).when(engine).getDimension();
        doReturn(new KList<MantleFlag>()).when(dimension).getDisabledComponents();
        doReturn(complex).when(engine).getComplex();
        doReturn(true).when(complex).allowsMantleChunkWrite(anyInt(), anyInt());
        doReturn(new SeedManager(1337L)).when(engine).getSeedManager();
        doReturn(engineMantle).when(engine).getMantle();
        doReturn(mantle).when(engineMantle).getMantle();

        BorderWalls walls = new BorderWalls(engine, mock(BorderWalls.CavePaint.class), SubterrainChunkCells.delegated(engine), 31, 0);
        assertTrue(walls.mayStand(WallSide.EAST, 5, 21));
        assertFalse(walls.mayStand(WallSide.EAST, 5, 20));
        walls.release();
    }

    private Mantle<Matter> openMantle() {
        IrisData data = MockPackData.create();
        return IrisEngineMantle.createMantle(engine, new File(folder.getRoot(), "mantle").toPath(), () -> data);
    }
}
