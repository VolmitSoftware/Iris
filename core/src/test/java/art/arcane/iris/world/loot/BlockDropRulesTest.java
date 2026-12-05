package art.arcane.iris.world.loot;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.BiomeEnvironment;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class BlockDropRulesTest {
    private final IrisBlockDrops biomeRule = new IrisBlockDrops();
    private final IrisBlockDrops regionRule = new IrisBlockDrops();
    private final IrisBlockDrops dimensionRule = new IrisBlockDrops().setReplaceVanillaDrops(true);
    private final BiomeEnvironment environment = environment();

    @Test
    public void biomeRegionAndDimensionRulesFireInThatOrder() {
        KList<IrisBlockDrops> matching = BlockDropRules.matching(environment, rule -> true);

        assertEquals(List.of(biomeRule, regionRule, dimensionRule), matching);
        assertTrue(BlockDropRules.replaceVanillaDrops(matching));
    }

    @Test
    public void aMatchingBiomeRuleThatSkipsParentsIsTheOnlyRule() {
        biomeRule.setSkipParents(true);

        assertEquals(List.of(biomeRule), BlockDropRules.matching(environment, rule -> true));
    }

    @Test
    public void aBiomeRuleThatSkipsParentsButDoesNotMatchKeepsTheParents() {
        biomeRule.setSkipParents(true);

        KList<IrisBlockDrops> matching = BlockDropRules.matching(environment, rule -> rule != biomeRule);

        assertEquals(List.of(regionRule, dimensionRule), matching);
    }

    @Test
    public void rulesWithoutReplaceKeepVanillaDrops() {
        assertFalse(BlockDropRules.replaceVanillaDrops(new KList<>(biomeRule, regionRule)));
    }

    @Test
    public void onlyDropsThatPassTheirRarityAreHandedOn() {
        IrisLoot always = new IrisLoot().setType("minecraft:stick").setRarity(1);
        IrisLoot never = new IrisLoot().setType("minecraft:diamond").setRarity(Integer.MAX_VALUE);
        IrisBlockDrops rule = new IrisBlockDrops().setDrops(new KList<>(always, never));
        List<IrisLoot> dropped = new ArrayList<>();

        rule.rollDrops(new RNG(7L), recipe -> dropped.add(recipe.loot()));

        assertEquals(List.of(always), dropped);
    }

    private BiomeEnvironment environment() {
        IrisBiome biome = mock(IrisBiome.class);
        IrisRegion region = mock(IrisRegion.class);
        IrisDimension dimension = mock(IrisDimension.class);
        when(biome.getBlockDrops()).thenReturn(new KList<>(biomeRule));
        when(region.getBlockDrops()).thenReturn(new KList<>(regionRule));
        when(dimension.getBlockDrops()).thenReturn(new KList<>(dimensionRule));
        return new BiomeEnvironment(1L, biome, region, dimension, mock(IrisData.class));
    }
}
