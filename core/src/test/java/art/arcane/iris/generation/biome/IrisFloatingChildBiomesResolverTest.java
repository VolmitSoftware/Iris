package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.cave.CarvingMode;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.pack.value.OverrideMode;
import art.arcane.iris.structure.object.IrisObjectPlacement;

import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class IrisFloatingChildBiomesResolverTest {
    private static final IrisObjectPlacement OBJECT = new IrisObjectPlacement().setPlace(new KList<>("rocks/one"));
    private static final IrisObjectPlacement RECIPE = new IrisObjectPlacement().setPlace(new KList<>("procedural/tree"));
    private static final IrisObjectPlacement OVERRIDE = new IrisObjectPlacement().setPlace(new KList<>("rocks/two"));

    @Test
    public void theTopInheritsTheSurfaceObjectsAndRecipesOfItsBiome() {
        IrisFloatingChildBiomes entry = entry(OverrideMode.INHERIT_ONLY);

        assertEquals(List.of(OBJECT, RECIPE), entry.resolveTopObjects(target()));
    }

    @Test
    public void whatBelongsIntoCavesIsNotInherited() {
        IrisObjectPlacement cave = new IrisObjectPlacement().setCarvingSupport(CarvingMode.CARVING_ONLY);
        IrisBiome target = new IrisBiome().setObjects(new KList<>(cave)).setProceduralObjects(new IrisProceduralObjects().setRecipes(new KList<>(cave)));

        assertTrue(entry(OverrideMode.MERGE).setTopObjectOverrides(new KList<>()).resolveTopObjects(target).isEmpty());
    }

    @Test
    public void overridesReplaceObjectsAndRecipes() {
        assertEquals(List.of(OVERRIDE), entry(OverrideMode.REPLACE).resolveTopObjects(target()));
    }

    @Test
    public void mergedOverridesComeAfterObjectsAndRecipes() {
        assertEquals(List.of(OBJECT, RECIPE, OVERRIDE), entry(OverrideMode.MERGE).resolveTopObjects(target()));
    }

    @Test
    public void anEntryThatInheritsNothingKeepsItsOverrides() {
        assertEquals(List.of(OVERRIDE), entry(OverrideMode.MERGE).setInheritObjects(false).resolveTopObjects(target()));
        assertTrue(entry(OverrideMode.INHERIT_ONLY).setInheritObjects(false).resolveTopObjects(target()).isEmpty());
    }

    private static IrisFloatingChildBiomes entry(OverrideMode mode) {
        return new IrisFloatingChildBiomes().setTopObjectMode(mode).setTopObjectOverrides(new KList<>(OVERRIDE));
    }

    private static IrisBiome target() {
        return new IrisBiome().setObjects(new KList<>(OBJECT))
                .setProceduralObjects(new IrisProceduralObjects().setRecipes(new KList<>(RECIPE)));
    }

    @Test
    public void resolveBottomObjects_inheritOnly_returnsEmptyList() {
        IrisFloatingChildBiomes entry = new IrisFloatingChildBiomes();
        entry.setBottomObjectMode(OverrideMode.INHERIT_ONLY);

        KList<IrisObjectPlacement> result = entry.resolveBottomObjects(null);

        assertTrue(result.isEmpty());
    }

    @Test
    public void resolveBottomObjects_replace_returnsBottomOverrides() {
        IrisObjectPlacement overridePlacement = new IrisObjectPlacement();
        KList<IrisObjectPlacement> overrides = new KList<>();
        overrides.add(overridePlacement);

        IrisFloatingChildBiomes entry = new IrisFloatingChildBiomes();
        entry.setBottomObjectMode(OverrideMode.REPLACE);
        entry.setBottomObjectOverrides(overrides);

        KList<IrisObjectPlacement> result = entry.resolveBottomObjects(null);

        assertEquals(1, result.size());
        assertEquals(overridePlacement, result.get(0));
    }

    @Test
    public void resolveTopObjects_inheritTrue_nullTargetProduces_emptySurface() {
        IrisFloatingChildBiomes entry = new IrisFloatingChildBiomes();
        entry.setInheritObjects(true);
        entry.setTopObjectMode(OverrideMode.INHERIT_ONLY);

        KList<IrisObjectPlacement> result = entry.resolveTopObjects(null);

        assertTrue(result.isEmpty());
    }
}
