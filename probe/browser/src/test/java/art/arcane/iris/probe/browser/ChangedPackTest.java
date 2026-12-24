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

package art.arcane.iris.probe.browser;

import org.junit.Before;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

/** A changed file rebuilds what depends on it and nothing else. */
public final class ChangedPackTest {
    private final PreviewPack pack = new PreviewPack();
    private PreviewWorld before;

    @Before
    public void openWorld() {
        put("dimensions/world.json", "{'regions': ['plain'], 'regionStyle': {'expression': 'regions'}}");
        put("regions/plain.json", "{'landBiomes': ['meadow', 'hills'], 'seaBiomes': ['meadow']}");
        put("biomes/meadow.json", "{'generators': [{'generator': 'low', 'min': 3, 'max': 9}], 'layers': [{'zoom': 2}]}");
        put("biomes/hills.json", "{'children': ['meadow'], 'childStyle': 'snippet/style/patches',"
                + "'generators': ['snippet/generator-layer/high', {'generator': 'gone'}]}");
        put("snippet/generator-layer/high.json", "{'generator': 'high', 'min': 10, 'max': 40}");
        put("snippet/style/patches.json", "{'style': 'CELLULAR'}");
        put("generators/low.json", "{'composite': [{'style': {'expression': 'ground'}}]}");
        put("generators/high.json", "{'composite': [{'style': {'style': 'SIMPLEX'}}]}");
        put("expressions/regions.json", "{'expression': 'x / 100'}");
        put("expressions/ground.json", "{'expression': 'z / 100'}");
        before = world(7);
    }

    @Test
    public void whatNoWorldNeedsChangesNothing() {
        put("biomes/meadow.json", "{'generators': [{'min': 3, 'max': 9, 'generator': 'low'}], 'layers': [{'zoom': 5}], 'rarity': 1}");
        put("biomes/meadow.json", "{ 'layers': [], 'generators': [{'generator': 'low', 'min': 3, 'max': 9}], 'decorators': [{'chance': 1}] }");
        put("generators/unlisted.json", "{");
        assertSame(before, world(7));
    }

    @Test
    public void aGeneratorKeepsTheBiomesAndTheOtherGenerators() {
        put("generators/high.json", "{'composite': [{'style': {'style': 'STATIC'}}]}");
        PreviewWorld after = world(7);
        assertNotEquals(before.revision(), after.revision());
        assertSame(before.biomes, after.biomes);
        assertNotSame(before.ground, after.ground);
        assertEquals(1, keptGenerators(after));
    }

    @Test
    public void anExpressionBelongsToTheFilesThatUseIt() {
        put("expressions/ground.json", "{'expression': 'z / 90'}");
        PreviewWorld after = world(7);
        assertSame(before.biomes, after.biomes);
        assertEquals(1, keptGenerators(after));

        put("expressions/regions.json", "{'expression': 'x / 90'}");
        PreviewWorld last = world(7);
        assertNotSame(after.noise, last.noise);
        assertEquals(after.generatorNoise, last.generatorNoise);
    }

    @Test
    public void aBiomeKeepsTheNoiseOfTheDimensionAndTheGenerators() {
        for (String[] change : new String[][]{{"snippet/generator-layer/high.json", "{'generator': 'high', 'min': 10, 'max': 41}"},
                {"snippet/style/patches.json", "{'style': 'SIMPLEX'}"}, {"biomes/meadow.json", "{'rarity': 4}"}}) {
            put(change[0], change[1]);
            PreviewWorld after = world(7);
            assertSame(change[0], before.noise, after.noise);
            assertNotSame(change[0], before.biomes, after.biomes);
            before = after;
        }
    }

    @Test
    public void aShoreOrACaveKeepsTheGround() {
        put("regions/plain.json", "{'landBiomes': ['meadow'], 'shoreBiomes': ['beach'], 'caveBiomes': ['deep']}");
        put("biomes/beach.json", "{}");
        put("biomes/deep.json", "{'children': ['deeper']}");
        put("biomes/deeper.json", "{}");
        before = world(7);
        assertEquals(List.of("meadow", "beach", "deep", "deeper"), before.biomes());
        for (String path : new String[]{"biomes/beach.json", "biomes/deeper.json"}) {
            put(path, "{'rarity': 5}");
            PreviewWorld after = world(7);
            assertNotEquals(path, before.revision(), after.revision());
            assertSame(path, before.biomes, after.biomes);
            assertSame(path, before.ground, after.ground);
            assertNotSame(path, before.surface, after.surface);
            before = after;
        }
        put("biomes/deeper.json", "{'rarity': ");
        PreviewWorld broken = world(7);
        assertSame(before.ground, broken.ground);
        assertSame(broken, world(7));
        put("biomes/deeper.json", "{'rarity': 5}");
        assertNotEquals(broken.revision(), world(7).revision());
    }

    @Test
    public void aFocusOnABiomeThatNoRegionLeadsToStaysTheSame() {
        put("biomes/alone.json", "{}");
        put("dimensions/world.json", "{'regions': ['plain'], 'focus': 'alone'}");
        before = world(7);
        put("biomes/hills.json", "{}");
        assertSame(before, world(7));
    }

    @Test
    public void anotherSeedIsAnotherWorld() {
        PreviewWorld other = world(8);
        assertNotEquals(before.revision(), other.revision());
        assertNotSame(before.noise, other.noise);
        assertEquals(0, keptGenerators(other));
    }

    @Test
    public void aWorldThatDoesNotOpenIsForgotten() {
        put("biomes/meadow.json", "{'rarity': ");
        assertEquals("biomes/meadow.json", PackProblem.in(() -> world(7))[0]);
        put("biomes/meadow.json", "{'generators': [{'generator': 'low', 'min': 3, 'max': 9}]}");
        assertSame(before, world(7));
    }

    private int keptGenerators(PreviewWorld after) {
        Set<PreviewRuntime> kept = new HashSet<>(before.generatorNoise.values());
        kept.retainAll(after.generatorNoise.values());
        return kept.size();
    }

    private PreviewWorld world(int seed) {
        return pack.world("world", seed);
    }

    private void put(String path, String text) {
        pack.put(path, text.replace('\'', '"'));
    }
}
