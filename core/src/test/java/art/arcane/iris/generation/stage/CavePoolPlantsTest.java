package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.decoration.IrisDecorationPart;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.underground.CavePolicy;
import art.arcane.iris.generation.mantle.CaveTerrainSnapshot;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.testsupport.PlantBlockState;
import art.arcane.iris.testsupport.PlantPlatform;
import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.IrisMatter;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class CavePoolPlantsTest {
    private static final Set<String> KNOWN = Set.of("minecraft:air", "minecraft:stone", "minecraft:water", "minecraft:brittle_ice", "minecraft:seagrass",
            "minecraft:kelp", "minecraft:kelp_plant", "minecraft:lily_pad", "minecraft:fern", "minecraft:small_dripleaf", "minecraft:big_dripleaf",
            "minecraft:big_dripleaf_stem", "minecraft:sea_pickle");
    private static final int LEVEL = 21;

    private final IrisData data = MockPackData.create();
    private final Matter[] sections = {new IrisMatter(16, 16, 16), new IrisMatter(16, 16, 16), new IrisMatter(16, 16, 16)};
    private PlantPlatform platform;
    private Hunk<NativeBlockState> output;

    @Before
    public void digPool() {
        IrisMatterSupport.ensureRegistered();
        platform = PlantPlatform.bind(KNOWN);
        output = Hunk.newArrayHunk(16, 48, 16);
        output.fill(PlantBlockState.of("minecraft:stone"));
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = LEVEL + 1; y < 34; y++) {
                    output.set(x, y, z, PlantBlockState.of("minecraft:air"));
                }
            }
        }
        for (int x = 2; x <= 8; x++) {
            for (int z = 2; z <= 8; z++) {
                for (int y = LEVEL - (x - 2) / 2; y <= LEVEL; y++) {
                    cell(x, y, z, new HydrologyCaveCell(HydrologyCaveAction.POOL_SOURCE, "water"), "minecraft:water");
                }
            }
        }
        for (int at = 2; at <= 8; at++) {
            for (int[] wall : new int[][]{{1, at}, {9, at}, {at, 1}, {at, 9}}) {
                cell(wall[0], LEVEL, wall[1], new HydrologyCaveCell(HydrologyCaveAction.SEAL_GUARD, "water"), "minecraft:stone");
            }
        }
    }

    @After
    public void restoreBlocks() {
        platform.close();
    }

    @Test
    public void liliesFloatOnOpenWaterAndFernsStandOnTheShore() {
        for (int z = 2; z <= 8; z++) {
            cell(5, LEVEL, z, new HydrologyCaveCell(HydrologyCaveAction.POOL_CRUST, "water", PlantBlockState.of("minecraft:brittle_ice")), "minecraft:brittle_ice");
        }
        grow(decorator(IrisDecorationPart.SEA_SURFACE, "minecraft:lily_pad"), decorator(IrisDecorationPart.SHORE_LINE, "minecraft:fern"));
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                boolean pool = x >= 2 && x <= 8 && z >= 2 && z <= 8;
                boolean shore = !pool && (x >= 1 && x <= 9 && z >= 2 && z <= 8 || z >= 1 && z <= 9 && x >= 2 && x <= 8);
                String expected = pool ? x == 5 ? "minecraft:air" : "minecraft:lily_pad" : shore ? "minecraft:fern" : "minecraft:air";
                assertEquals(x + "," + z, expected, block(x, LEVEL + 1, z));
            }
        }
    }

    @Test
    public void smallDripleafRisesOutOfShallowWater() {
        grow(decorator(IrisDecorationPart.SEA_FLOOR, "minecraft:small_dripleaf[half=lower,waterlogged=false]"));
        assertEquals("minecraft:small_dripleaf", block(2, LEVEL, 4));
        assertEquals("lower", property(2, LEVEL, 4, "half"));
        assertEquals("true", property(2, LEVEL, 4, "waterlogged"));
        assertEquals("minecraft:small_dripleaf", block(2, LEVEL + 1, 4));
        assertEquals("upper", property(2, LEVEL + 1, 4, "half"));
        assertEquals("the leaf above the water stands in air", "false", property(2, LEVEL + 1, 4, "waterlogged"));
        assertEquals("in deeper water it stays below the surface", "minecraft:water", block(8, LEVEL, 4));
        assertEquals("true", property(8, LEVEL - 2, 4, "waterlogged"));
        assertEquals("nothing grows on dry floor", "minecraft:air", block(12, LEVEL + 1, 4));
    }

    @Test
    public void stemsCarryBigDripleafAboveTheWater() {
        IrisDecorator tall = decorator(IrisDecorationPart.SEA_FLOOR, "minecraft:big_dripleaf_stem[waterlogged=false]").setStackMin(5).setStackMax(5)
                .setTopThreshold(1D);
        tall.getTopPalette().add(IrisBlockData.from("minecraft:big_dripleaf[waterlogged=false]"));
        grow(tall);
        for (int y = LEVEL - 3; y <= LEVEL; y++) {
            assertEquals("minecraft:big_dripleaf_stem", block(8, y, 5));
            assertEquals("true", property(8, y, 5, "waterlogged"));
        }
        assertEquals("minecraft:big_dripleaf", block(8, LEVEL + 1, 5));
        assertEquals("false", property(8, LEVEL + 1, 5, "waterlogged"));
        assertEquals("minecraft:air", block(8, LEVEL + 2, 5));
    }

    @Test
    public void waterPlantsStayUnderWaterAndUnderACrust() {
        for (int x = 2; x <= 8; x++) {
            cell(x, LEVEL, 6, new HydrologyCaveCell(HydrologyCaveAction.POOL_CRUST, "water", PlantBlockState.of("minecraft:brittle_ice")), "minecraft:brittle_ice");
        }
        IrisDecorator kelp = decorator(IrisDecorationPart.SEA_FLOOR, "minecraft:kelp_plant").setStackMin(9).setStackMax(9);
        kelp.getTopPalette().add(IrisBlockData.from("minecraft:kelp"));
        grow(kelp);
        assertEquals("a single block of water still holds one", "minecraft:kelp", block(2, LEVEL, 4));
        assertEquals("the top of deeper water stays clear", "minecraft:water", block(8, LEVEL, 4));
        assertEquals("minecraft:kelp", block(8, LEVEL - 1, 4));
        assertEquals("minecraft:kelp_plant", block(8, LEVEL - 3, 4));
        assertEquals("minecraft:brittle_ice", block(8, LEVEL, 6));
        assertEquals("minecraft:stone", block(2, LEVEL - 1, 6));
        assertEquals("minecraft:kelp_plant", block(8, LEVEL - 3, 6));
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                assertEquals("minecraft:air", block(x, LEVEL + 1, z));
            }
        }
    }

    @Test
    public void plantsThatNeedNoWaterCannotStandOnTheBed() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> plants(decorator(IrisDecorationPart.SEA_FLOOR, "minecraft:fern")));
        assertTrue(failure.getMessage(), failure.getMessage().startsWith("test[0].palette[0] names 'minecraft:fern', which cannot stand in water"));
    }

    @Test
    public void aCutPoolAsksTheCaveAboveItsBankForTheBiome() {
        for (int y = LEVEL + 3; y <= LEVEL + 5; y++) {
            sections[y >> 4].<MatterCavern>slice(MatterCavern.class).set(4, y & 15, 4, new MatterCavern(true, "carving/ice", (byte) 0));
        }
        sections[LEVEL >> 4].<MatterCavern>slice(MatterCavern.class).set(6, LEVEL & 15, 6, new MatterCavern(true, "", (byte) 0));
        CaveTerrainSnapshot terrain = CaveTerrainSnapshot.capture(chunk(), 0, 0);
        assertEquals("carving/ice", CavePoolPlants.painted(terrain, 4, LEVEL, 4));
        assertEquals("", CavePoolPlants.painted(terrain, 6, LEVEL, 6));
        assertEquals("", CavePoolPlants.painted(terrain, 12, LEVEL, 12));
    }

    private void grow(IrisDecorator... decorators) {
        CavePolicy.Plants plants = plants(decorators);
        new CavePoolPlants(7L, null, data.standalonePackRuntime(), (x, y, z) -> plants)
                .grow(output, CaveTerrainSnapshot.capture(chunk(), 0, 0), 0, 0);
    }

    private CavePolicy.Plants plants(IrisDecorator... decorators) {
        return CavePolicy.Plants.compile(List.of(decorators), data, "test");
    }

    @SuppressWarnings("unchecked")
    private MantleChunk<Matter> chunk() {
        MantleChunk<Matter> chunk = mock(MantleChunk.class);
        when(chunk.sectionCount()).thenReturn(sections.length);
        when(chunk.exists(anyInt())).thenReturn(true);
        when(chunk.get(anyInt())).thenAnswer(call -> sections[call.<Integer>getArgument(0)]);
        return chunk;
    }

    private void cell(int x, int y, int z, HydrologyCaveCell cell, String block) {
        sections[y >> 4].<HydrologyCaveCell>slice(HydrologyCaveCell.class).set(x, y & 15, z, cell);
        output.set(x, y, z, PlantBlockState.of(block));
    }

    private static IrisDecorator decorator(IrisDecorationPart part, String block) {
        IrisDecorator decorator = new IrisDecorator().setPartOf(part).setChance(1D).setStackMin(1).setStackMax(1);
        decorator.setPalette(new KList<>(IrisBlockData.from(block)));
        return decorator;
    }

    private String block(int x, int y, int z) {
        return ((PlantBlockState) output.get(x, y, z)).block();
    }

    private String property(int x, int y, int z, String property) {
        return IrisProceduralBlocks.propertyValue(output.get(x, y, z), property);
    }
}
