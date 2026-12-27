/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.procedural.part.ProceduralTheme;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

public class ProceduralObjectCatalogTest {
    private static final String RED_CAP = "fungi/mushroom/red-cap";
    private static final String RED_CAP_KEY = ProceduralObjectCatalog.KEY_PREFIX + RED_CAP;
    private static final int RED_CAP_VARIANTS = 6;

    private ProceduralFixture fixture;
    private ResourceLoader<ProceduralObject> definitions;
    private ProceduralObjectCatalog catalog;

    @Before
    @SuppressWarnings("unchecked")
    public void bindPackWithRedCap() throws Exception {
        fixture = ProceduralFixture.bind();
        definitions = mock(ResourceLoader.class);
        doReturn(new String[]{RED_CAP}).when(definitions).getPossibleKeys();
        doReturn(null).when(definitions).load(anyString(), eq(false));
        doReturn(fixture.definition(RED_CAP)).when(definitions).load(RED_CAP, false);
        doReturn(definitions).when(fixture.data()).getProceduralObjectLoader();
        catalog = new ProceduralObjectCatalog(fixture.data());
    }

    @After
    public void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    @Test
    public void listsEveryDefinitionAsAPoolKey() {
        assertEquals(List.of(RED_CAP_KEY), catalog.definitionKeys());
    }

    @Test
    public void aPinnedKeyGivesThatVariant() {
        Optional<IrisObject> third = catalog.object(RED_CAP_KEY + "#2");
        assertTrue(third.isPresent());
        assertEquals(RED_CAP_KEY + "#2", third.get().getLoadKey());
    }

    @Test
    public void aPoolKeyPicksTheSameVariantForTheSameSeed() {
        IrisObject first = catalog.object(RED_CAP_KEY, new RNG(42)).orElseThrow();
        IrisObject again = catalog.object(RED_CAP_KEY, new RNG(42)).orElseThrow();
        assertEquals(first.getLoadKey(), again.getLoadKey());
        assertEquals(RED_CAP_VARIANTS, catalog.placeable(RED_CAP_KEY).size());
    }

    @Test
    public void aKeyTheOtherPackObjectsUseIsNotProcedural() {
        assertFalse(ProceduralObjectCatalog.isProceduralKey("trees/oak"));
        assertTrue(ProceduralObjectCatalog.isProceduralKey(RED_CAP_KEY));
    }

    @Test
    public void anUnknownDefinitionGivesNothing() {
        assertTrue(catalog.object(ProceduralObjectCatalog.KEY_PREFIX + "fungi/missing").isEmpty());
    }

    @Test
    public void definitionsBakeOnceUntilInvalidated() {
        catalog.object(RED_CAP_KEY);
        catalog.object(RED_CAP_KEY + "#1");
        verify(definitions, times(1)).load(RED_CAP, false);

        catalog.invalidate();
        catalog.object(RED_CAP_KEY);
        verify(definitions, times(2)).load(RED_CAP, false);
    }

    @Test
    public void aRecipeThatChangesWhileItIsReadIsNotKept() throws Exception {
        ProceduralObject outdated = fixture.definition(RED_CAP);
        doAnswer(call -> {
            catalog.invalidate();
            return outdated;
        }).doReturn(fixture.definition(RED_CAP)).when(definitions).load(RED_CAP, false);

        catalog.object(RED_CAP_KEY);
        catalog.object(RED_CAP_KEY);

        verify(definitions, times(2)).load(RED_CAP, false);
    }

    @Test
    public void aPinnedVariantStaysTheSameDrawUnderItsHostsTheme() {
        String hut = "huts/hut";
        doReturn(new com.google.gson.Gson().fromJson("""
                {"variants":4,"params":[{"name":"tall","value":[3,40]}],"materials":[{"role":"rock","block":"minecraft:stone"}],
                 "parts":[{"stem":{"length":{"param":"tall"}}},
                          {"choose":[{"part":{"blob":{"radius":2}}},{"part":{"blob":{"radius":5}}}]}]}""", ProceduralObject.class)).when(definitions).load(hut, false);
        ProceduralTheme dirt = new com.google.gson.Gson().fromJson("{\"materials\":[{\"role\":\"rock\",\"block\":\"minecraft:dirt\"}]}", ProceduralTheme.class);
        ProceduralInputs inputs = new ProceduralInputs(Map.of(), dirt, OptionalDouble.empty());
        for (int index = 0; index < 4; index++) {
            String key = ProceduralObjectCatalog.KEY_PREFIX + hut + "#" + index;
            Map<String, String> pooled = BakedBlocks.of(catalog.object(key).orElseThrow());
            Map<String, String> themed = BakedBlocks.of(catalog.object(key, inputs, 99).orElseThrow());
            assertEquals(key, pooled.keySet(), themed.keySet());
            assertEquals(Set.of("minecraft:dirt"), new HashSet<>(themed.values()));
        }
    }

    @Test
    public void aPoolThatCannotBakeIsNotTriedAgainUntilInvalidated() {
        Broken broken = new Broken(fixture.data());
        IllegalArgumentException first = assertThrows(IllegalArgumentException.class, () -> broken.variant(new RNG(1)));
        assertEquals("Stem radius too large", first.getMessage());
        assertEquals("Stem radius too large", assertThrows(IllegalArgumentException.class, () -> broken.variant(0)).getMessage());
        assertThrows(IllegalArgumentException.class, () -> broken.variant(0));
        assertEquals("the variant that was picked and the first", Set.of(0, new RNG(1).i(2)).size(), broken.bakes);

        String post = "posts/post";
        String recipe = "{\"variants\":1,\"materials\":[{\"role\":\"rock\"}],\"parts\":[{\"stem\":{\"radius\":%s}}]}";
        doReturn(new com.google.gson.Gson().fromJson(recipe.formatted(400), ProceduralObject.class)).when(definitions).load(post, false);
        String key = ProceduralObjectCatalog.KEY_PREFIX + post;
        assertThrows(IllegalArgumentException.class, () -> catalog.object(key));
        doReturn(new com.google.gson.Gson().fromJson(recipe.formatted(1), ProceduralObject.class)).when(definitions).load(post, false);
        assertThrows(IllegalArgumentException.class, () -> catalog.object(key));
        catalog.invalidate();
        assertTrue(catalog.object(key).isPresent());
    }

    /** A pool whose recipe asks for more than an object may be. */
    private static final class Broken extends ProceduralVariants {
        private int bakes;

        private Broken(IrisData data) {
            super("broken", 1, 2, data);
        }

        @Override
        protected ProceduralShape generate(int index, ProceduralInputs inputs, RNG rng, ObjectBuilder blocks, BakeProfile profile) {
            bakes++;
            throw new IllegalArgumentException("Stem radius too large");
        }

        @Override
        protected Optional<VariantSize> largest(int index, ProceduralInputs inputs, RNG rng) {
            return Optional.empty();
        }

        @Override
        public boolean takes(String param) {
            return false;
        }

        @Override
        public boolean isTree() {
            return false;
        }
    }

    @Test
    public void aVariantBakedAloneIsTheSameAsInItsPool() throws Exception {
        List<IrisObject> together = fixture.resolved(RED_CAP).variants();
        for (int index = RED_CAP_VARIANTS - 1; index >= 0; index--) {
            assertEquals(BakedBlocks.of(together.get(index)), BakedBlocks.of(fixture.resolved(RED_CAP).variant(index).orElseThrow()));
        }
    }

    @Test
    public void aRecipeWithARoomParamGrowsToSuitTheRoom() {
        String pillar = "formations/pillar";
        doReturn(new com.google.gson.Gson().fromJson("""
                {"variants":3,"params":[{"name":"room","value":[4,40]}],"materials":[{"role":"rock","block":"minecraft:stone"}],
                 "parts":[{"stem":{"length":{"param":"room","times":0.5}}}]}""", ProceduralObject.class)).when(definitions).load(pillar, false);
        String key = ProceduralObjectCatalog.KEY_PREFIX + pillar;
        IrisObject low = catalog.objectForRoom(key, 12, new RNG(1)).orElseThrow();
        assertEquals(6, low.getH());
        assertTrue(catalog.takesRoom(key));
        assertEquals(20, catalog.objectForRoom(key + "#2", 40, new RNG(1)).orElseThrow().getH());
        assertEquals(key + "#2", catalog.objectForRoom(key + "#2", 40, new RNG(9)).orElseThrow().getLoadKey());
        assertSame("baked once per height", low, catalog.objectForRoom(key, 12, new RNG(1)).orElseThrow());
        assertSame("rooms of nearly the same height share one", catalog.objectForRoom(key + "#0", 41, new RNG(1)).orElseThrow(),
                catalog.objectForRoom(key + "#0", 43, new RNG(1)).orElseThrow());
        assertTrue("never taller than the room asks", catalog.objectForRoom(key + "#0", 43, new RNG(1)).orElseThrow().getH() <= 22);
    }

    @Test
    public void everyObjectForTheRoomsAPlacementAllowsIsKnown() {
        String pillar = "formations/pillar";
        doReturn(new com.google.gson.Gson().fromJson("""
                {"variants":2,"params":[{"name":"room","value":4}],"materials":[{"role":"rock","block":"minecraft:stone"}],
                 "parts":[{"stem":{"length":{"param":"room"}}}]}""", ProceduralObject.class)).when(definitions).load(pillar, false);
        String key = ProceduralObjectCatalog.KEY_PREFIX + pillar;
        Set<IrisObject> known = Collections.newSetFromMap(new IdentityHashMap<>());
        catalog.pooledInRooms(key, height -> height >= 10 && height <= 40).forEach(variant -> known.add(variant.object().orElseThrow()));
        for (int height = 10; height <= 40; height++) {
            assertTrue("height " + height, known.contains(catalog.objectForRoom(key, height, new RNG(height)).orElseThrow()));
        }
        assertEquals(40, known.stream().mapToInt(IrisObject::getH).max().orElseThrow());
        assertEquals(10, catalog.pooledInRooms(key + "#1", height -> height == 10).getFirst().size().orElseThrow().height());
        assertEquals(1, catalog.pooledInRooms(key + "#1", height -> height == 10).size());
        assertTrue(catalog.pooledInRooms(key + "#2", height -> true).isEmpty());
        assertTrue(catalog.pooledInRooms(RED_CAP_KEY, height -> true).isEmpty());
    }

    @Test
    public void aRecipeWithoutARoomParamHasNoObjectForARoom() {
        assertFalse(catalog.takesRoom(RED_CAP_KEY));
        assertFalse(catalog.takesRoom("trees/oak"));
        assertTrue(catalog.objectForRoom(RED_CAP_KEY, 20, new RNG(1)).isEmpty());
        assertTrue(catalog.objectForRoom("procedural/none", 20, new RNG(1)).isEmpty());
        assertTrue(catalog.objectForRoom("trees/oak", 20, new RNG(1)).isEmpty());
    }
}
