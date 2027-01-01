package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.studio.render.RenderType;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.awt.Color;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class IrisBiomeLoadTest {
    private static final double EXACT = 0D;

    @Test
    public void recipesCountTowardsTheObjectLoadLikeObjects() {
        IrisBiome biome = new IrisBiome().setObjects(new KList<>(placement(2, 0.5D)))
                .setProceduralObjects(new IrisProceduralObjects().setRecipes(new KList<>(placement(4, 0.25D), placement(3, 1D))));

        assertEquals(5D, biome.objectLoad(), EXACT);
    }

    @Test
    public void theHeaviestBiomeHasTheFullColour() {
        IrisBiome forest = new IrisBiome().setProceduralObjects(new IrisProceduralObjects().setRecipes(new KList<>(placement(4, 0.5D))));
        IrisBiome meadow = new IrisBiome().setDecorators(new KList<>(new IrisDecorator().setChance(0.5D).setStackMax(3)));
        Engine engine = mock(Engine.class);
        when(engine.getMaxBiomeObjectDensity()).thenReturn(forest.objectLoad());
        when(engine.getMaxBiomeDecoratorDensity()).thenReturn(2 * meadow.decoratorLoad());

        assertEquals(Color.getHSBColor(0.225F, 1F, 1F), forest.getColor(engine, RenderType.OBJECT_LOAD));
        assertEquals(Color.getHSBColor(0.41F, 0.5F, 1F), meadow.getColor(engine, RenderType.DECORATOR_LOAD));
    }

    @Test
    public void loadColourFollowsTheCurrentEngineEvenWhenTheBiomeIsReused() {
        IrisBiome biome = new IrisBiome().setObjects(new KList<>(placement(2, 1D)));
        Engine first = mock(Engine.class);
        Engine second = mock(Engine.class);
        when(first.getMaxBiomeObjectDensity()).thenReturn(2D);
        when(second.getMaxBiomeObjectDensity()).thenReturn(4D);

        assertEquals(Color.getHSBColor(0.225F, 1F, 1F), biome.getColor(first, RenderType.OBJECT_LOAD));
        assertEquals(Color.getHSBColor(0.225F, 0.5F, 1F), biome.getColor(second, RenderType.OBJECT_LOAD));
    }

    private static IrisObjectPlacement placement(int density, double chance) {
        return new IrisObjectPlacement().setDensity(density).setChance(chance);
    }
}
