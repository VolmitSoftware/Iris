package art.arcane.iris.world.tree;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.decoration.tree.IrisTree;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class TreeDefinitionIndexTest {
    @Test
    public void indexSeparatesOrdinaryProceduralAndStructureOwnership() {
        Engine engine = mock(Engine.class);
        IrisDimension dimension = mock(IrisDimension.class);
        IrisRegion region = new IrisRegion();
        IrisBiome biome = new IrisBiome();

        IrisObjectPlacement explicit = new IrisObjectPlacement();
        explicit.getPlace().add("custom/ancient_oak");
        explicit.getTrees().add(new IrisTree());
        region.getObjects().add(explicit);
        IrisObjectPlacement listed = new IrisObjectPlacement();
        listed.getPlace().add("custom/bent_elm");
        listed.getTrees().add(new IrisTree());
        biome.setProceduralObjects(new IrisProceduralObjects().setRecipes(new KList<>(listed)));

        IrisObjectPlacement onIslands = new IrisObjectPlacement();
        onIslands.getPlace().add("custom/island_oak");
        onIslands.getTrees().add(new IrisTree());
        biome.getFloatingChildBiomes().add(new IrisFloatingChildBiomes().setExtraObjects(new KList<>(onIslands)));

        ProceduralVariants oak = recipe("trees/oak", true);
        ProceduralVariants boulder = recipe("rocks/boulder", false);
        ProceduralObjectCatalog recipes = mock(ProceduralObjectCatalog.class);
        when(recipes.definitionKeys()).thenReturn(List.of("procedural/trees/oak", "procedural/rocks/boulder"));
        when(recipes.variants("procedural/trees/oak")).thenReturn(Optional.of(oak));
        when(recipes.variants("procedural/rocks/boulder")).thenReturn(Optional.of(boulder));
        ObjectResourceLoader objects = mock(ObjectResourceLoader.class);
        when(objects.procedural()).thenReturn(recipes);
        IrisData data = mock(IrisData.class);
        when(data.getObjectLoader()).thenReturn(objects);
        when(engine.getData()).thenReturn(data);

        when(engine.getDimension()).thenReturn(dimension);
        when(dimension.getAllRegions(engine)).thenReturn(new KList<IrisRegion>().qadd(region));
        when(dimension.getReachableBiomes(engine)).thenReturn(new KList<IrisBiome>().qadd(biome));

        TreeDefinitionIndex index = TreeDefinitionIndex.build(engine);

        assertTrue(index.isTreeMarker("trees/oak/giant@1"));
        assertTrue(index.isTreeMarker("custom/ancient_oak@2"));
        assertTrue(index.isTreeMarker("custom/bent_elm@2"));
        assertTrue(index.isTreeMarker("custom/island_oak@2"));
        assertTrue(index.isTreeMarker("procedural/trees/oak#0@3"));
        assertTrue(index.isTreeMarker("procedural/trees/oak#1@4"));
        assertFalse(index.isTreeMarker("procedural/rocks/boulder#0@3"));
        assertFalse(index.isTreeMarker("procedural/trees/oak#2@5"));
        assertFalse(index.isTreeMarker(StructurePlacementMarker.encodeStructure(
                "trees/oak/giant",
                1,
                "village"
        )));
    }

    private static ProceduralVariants recipe(String path, boolean tree) {
        ProceduralVariants recipe = mock(ProceduralVariants.class);
        when(recipe.isTree()).thenReturn(tree);
        when(recipe.variantCount()).thenReturn(2);
        when(recipe.variantKey(anyInt())).thenAnswer(call -> "procedural/" + path + "#" + call.getArgument(0));
        return recipe;
    }
}
