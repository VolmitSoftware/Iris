package art.arcane.iris.studio.map;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.decoration.DecoratorRuntime;
import art.arcane.iris.generation.decoration.IrisDecorationPart;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.decoration.IrisEngineDecorator;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.testsupport.PlantPlatform;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

public class BiomePalettePlacementTest {
    private static final int SEA_LEVEL = 63;

    private PlantPlatform platform;

    @Before
    public void bindBlocks() {
        platform = PlantPlatform.bind(Set.of("minecraft:ladder"));
    }

    @After
    public void restoreBlocks() {
        platform.close();
    }

    @Test
    public void wallDecoratorsShowWhereTheGeneratorPutsThemAtSeaLevel() {
        Engine engine = mock(Engine.class);
        IrisDimension dimension = mock(IrisDimension.class);
        IrisData data = MockPackData.create();
        SeedManager seeds = new SeedManager(1337L);
        doReturn(data).when(engine).getData();
        doReturn(seeds).when(engine).getSeedManager();
        doReturn(dimension).when(engine).getDimension();
        doReturn(SEA_LEVEL).when(dimension).getFluidHeight();
        IrisDecorator decorator = new IrisDecorator().setPartOf(IrisDecorationPart.WALL).setChance(0.3D)
                .setPalette(new KList<IrisBlockData>().qadd(new IrisBlockData("minecraft:ladder")));
        IrisBiome biome = new IrisBiome();
        biome.getDecorators().add(decorator);

        BiomePalettePlacement placement = BiomePalettePlacement.of(engine, biome, new BiomePalette("cave", BiomePalette.Kind.DECORATOR, 0));
        DecoratorRuntime runtime = PackRuntime.of(engine).decorator(decorator);
        RNG random = new RNG(IrisEngineDecorator.seedForPart(seeds.getComponent(), IrisDecorationPart.WALL));
        int shown = 0;
        for (int x = -20; x < 20; x++) {
            for (int z = -20; z < 20; z++) {
                int thickness = placement.thickness(x, z);
                assertEquals(x + "," + z, decorator.passesChanceGate(random, x, SEA_LEVEL, z, runtime) ? 1 : 0, thickness);
                shown += thickness;
            }
        }
        assertTrue("some of the spots, not all: " + shown, shown > 0 && shown < 1600);
    }
}
