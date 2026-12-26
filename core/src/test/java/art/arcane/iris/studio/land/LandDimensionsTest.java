package art.arcane.iris.studio.land;

import art.arcane.volmlib.nativelib.terrain.land.NativeLandDimension;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

public class LandDimensionsTest {
    private static final String LAND = "{}";
    private final FakeLand game = new FakeLand();

    private List<String> found() {
        List<NativeLandDimension> all = new LandDimensions(game).all();
        for (NativeLandDimension each : game.dimensions()) {
            assertEquals(all.stream().filter(dimension -> dimension.id().equals(each.id())).findFirst(), LandDimensions.find(game, each.id()));
        }
        return all.stream().map(NativeLandDimension::world).map(String.class::cast).toList();
    }

    @Test
    public void all_onlyIrisWorlds_isWhatTheRegistryHas() {
        game.dimension("minecraft:overworld", LAND).dimension("minecraft:survival", LAND)
                .stem("minecraft:overworld", "overworld", LAND).stem("minecraft:the_nether", "nether", LAND)
                .stem("mod:moon", "moon", LAND).stem("iris:survival", "void", LAND);
        game.irisWorlds.addAll(List.of("minecraft:overworld", "minecraft:survival", "void"));
        assertEquals(List.of("overworld", "nether", "moon"), found());
    }

    @Test
    public void all_loadedDimension_comesBeforeItsEntryInTheRegistry() {
        game.dimension("minecraft:overworld", LAND).dimension("minecraft:resources", LAND)
                .stem("minecraft:overworld", "overworld", LAND).stem("minecraft:the_end", "end", LAND);
        assertEquals(List.of("minecraft:overworld", "minecraft:resources", "end"), found());
    }

    @Test
    public void all_dimensionThatIrisReplacedInTheRegistry_isItsOriginal() {
        game.dimension("minecraft:overworld", LAND).dimension("minecraft:the_nether", LAND)
                .stem("minecraft:overworld", "iris stem", LAND).stem("minecraft:the_nether", "nether", LAND)
                .original("minecraft:overworld", "iris file", LAND).original("minecraft:overworld", "terralith", LAND)
                .original("minecraft:overworld", "preset", LAND).original("minecraft:the_nether", "nether preset", LAND);
        game.irisWorlds.addAll(List.of("minecraft:overworld", "iris stem", "iris file"));
        assertEquals(List.of("terralith", "minecraft:the_nether"), found());
    }

    @Test
    public void all_dimensionThatOnlyIrisEverMade_isNoLandOfTheServer() {
        game.dimension("irisworldgen:studio", LAND).dimension("pack:islands", LAND).stem("pack:islands", "iris stem", LAND)
                .original("pack:islands", "iris file", LAND);
        game.irisWorlds.addAll(List.of("irisworldgen:studio", "pack:islands", "iris stem", "iris file"));
        assertEquals(List.of(), found());
    }
}
