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

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.structure.object.IrisObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * Every recipe in this module's test resources, copied from the overworld pack at one time and not kept up with it,
 * bakes the same variants as when these digests were taken: same names, sizes and blocks, in the order they were made.
 * A digest that changes means world generation places different objects for recipes nobody edited.
 * <p>
 * Shapes match Iris v5 block for block. Palette picks follow v4's noise, which scales zoom over fracture and cellular
 * and keeps the style's own power, so objects with a multi-block palette differ from v5's digests by design.
 */
public class SampleRecipesGoldenTest {
    private static final Map<String, String> GAME_LIKE = Map.ofEntries(
            Map.entry("coral/ocean/reef-brain", "8d7ed207e54660ee"),
            Map.entry("coral/ocean/reef-branch", "90079f9da3f37801"),
            Map.entry("coral/ocean/reef-fan", "e7ccfa20329d3d51"),
            Map.entry("coral/temperate/brain-coral", "c91b0c4b3cc34cdb"),
            Map.entry("coral/temperate/branch-coral", "8ca2665d8a4169f8"),
            Map.entry("crystals/estranged/amethyst-cluster", "8a1cf4b29c5e2643"),
            Map.entry("crystals/estranged/frostspar", "94adf86f507c9775"),
            Map.entry("crystals/frozen/glacial-frost-bloom", "269ba23560175716"),
            Map.entry("crystals/frozen/glacial-frost-sprigs", "e5a0a847860447b6"),
            Map.entry("formations/estranged/boulder", "5075e6b19323bdc7"),
            Map.entry("formations/estranged/obelisk-spire", "31a967f2641562e1"),
            Map.entry("formations/estranged/ossuary-spire", "390225ad03ed90ed"),
            Map.entry("formations/frozen/glacial-arch", "a4eaa2ac66dbe498"),
            Map.entry("formations/frozen/glacial-arch-2", "d90b2acd92233407"),
            Map.entry("formations/frozen/glacial-cave-arch", "4106698fa11c4fd9"),
            Map.entry("formations/frozen/glacial-cave-fissure", "5070983e6fd33709"),
            Map.entry("formations/frozen/glacial-cave-hanging-needle", "619f7a67e25716d2"),
            Map.entry("formations/frozen/glacial-cave-iceberg", "85c94b00f016e48c"),
            Map.entry("formations/frozen/glacial-cave-needle", "8b54927c81e3035d"),
            Map.entry("formations/frozen/glacial-cave-overhang", "f99c488c478d80b3"),
            Map.entry("formations/frozen/glacial-cave-shard-fan", "bdf6728f843298a5"),
            Map.entry("formations/frozen/glacial-cave-spiral", "95dec28606d59bd1"),
            Map.entry("formations/frozen/glacial-crooked-spire", "5002d86cfe043f27"),
            Map.entry("formations/frozen/glacial-crooked-spire-2", "5ca07793a486a186"),
            Map.entry("formations/frozen/glacial-drift", "97d5ab9a9cb47a52"),
            Map.entry("formations/frozen/glacial-fissure", "fb92752e22066cf8"),
            Map.entry("formations/frozen/glacial-fissure-2", "2941380e46ec4612"),
            Map.entry("formations/frozen/glacial-iceberg", "2f3da901641ce6ec"),
            Map.entry("formations/frozen/glacial-iceberg-2", "6442235eb2ace321"),
            Map.entry("formations/frozen/glacial-overhang", "76383d095378441b"),
            Map.entry("formations/frozen/glacial-overhang-2", "354b2fdb3a484894"),
            Map.entry("formations/frozen/glacial-overhang-3", "5571c9f7a4f9e2c6"),
            Map.entry("formations/frozen/glacial-shard-fan", "597627e51c9f6cfc"),
            Map.entry("formations/frozen/glacial-shard-fan-2", "348e1a5fd90e2cd5"),
            Map.entry("formations/frozen/glacial-spiral", "4736b907b62b7dda"),
            Map.entry("formations/frozen/glacial-spiral-2", "3b1fdb376a524794"),
            Map.entry("formations/frozen/glacial-spiral-3", "6a326b0dcfb0c32f"),
            Map.entry("formations/magnetics/glacial-leaning-lance", "e903d16fd0791b7b"),
            Map.entry("formations/magnetics/glacial-leaning-lance-2", "f95293be79600c5e"),
            Map.entry("formations/magnetics/glacial-needle", "3e30f2860328d7cd"),
            Map.entry("formations/magnetics/glacial-needle-2", "b6048a022dc303d4"),
            Map.entry("formations/magnetics/glacial-shard-fan", "c67e724d6b978e28"),
            Map.entry("formations/magnetics/glacial-shard-fan-2", "d41aee044065f1eb"),
            Map.entry("fungi/mushroom/brown-table", "43559217abe6f50e"),
            Map.entry("fungi/mushroom/red-cap", "d530e0ee8bf2c45a"),
            Map.entry("fungi/mushroom/spindle-toadstool", "f9325da029df1a25"),
            Map.entry("ruins/estranged/pallid-marker", "b8c0834b01d1ee8d"),
            Map.entry("ruins/estranged/ruined-pillar", "3f9be02f316fd0f3"),
            Map.entry("ruins/estranged/ruined-wall", "7ed07791b5410fc8"),
            Map.entry("trees/estranged/baobab-giant", "62aa55828a21737c"),
            Map.entry("trees/estranged/baobab-young", "77ced3ea15577153"),
            Map.entry("trees/estranged/birchglass", "49aaffb73b118edf"),
            Map.entry("trees/estranged/birchglass-wide", "472fc2c365c40c25"),
            Map.entry("trees/estranged/bloomspire", "19ef665ce2a46edb"),
            Map.entry("trees/estranged/bonsai-blossom", "dae710bfef899bf4"),
            Map.entry("trees/estranged/bonsai-green", "9095b4200a8e31dd"),
            Map.entry("trees/estranged/candlewood", "1e6e9e38afd66861"),
            Map.entry("trees/estranged/emberbark", "a2cc89488a650cf5"),
            Map.entry("trees/estranged/emberbark-tall", "48833e6e12ad0842"),
            Map.entry("trees/estranged/lollipop-pink", "ce0215d2be4e9cbd"),
            Map.entry("trees/estranged/lollipop-teal", "0cd40281c4c2661d"),
            Map.entry("trees/estranged/mistveil-spire", "2042211859955cb7"),
            Map.entry("trees/estranged/mistveil-young", "5b997ebf801fd7e9"),
            Map.entry("trees/estranged/pallid-spindle", "a9e54143458583dd"),
            Map.entry("trees/estranged/pallid-willow", "d0b96db29a20006d"),
            Map.entry("trees/estranged/skyreach-pine", "56eeb832a996f9f5"),
            Map.entry("trees/estranged/snarlwood", "ae82a4cafa84fbba"),
            Map.entry("trees/estranged/spindle-golden", "8c59979a5ebeb224"),
            Map.entry("trees/estranged/spindle-whorl", "2b91fe5d0c10db6b"),
            Map.entry("trees/estranged/stiltroot", "498f70e424cff3b8"),
            Map.entry("trees/estranged/taxodium", "b73db8019563dccc"),
            Map.entry("trees/estranged/weeping-willow", "1eaf9ef213f2f429")
    );

    private ProceduralFixture fixture;

    @Before
    public void bindGameLikePlatform() throws URISyntaxException {
        fixture = ProceduralFixture.bind();
    }

    @After
    public void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    @Test
    public void everySampleRecipeBakesVariantsWithBlocks() throws IOException {
        List<String> empty = new ArrayList<>();
        for (String path : fixture.definitionPaths()) {
            List<IrisObject> variants = fixture.resolved(path).variants();
            if (variants.isEmpty() || variants.stream().anyMatch(variant -> variant.getBlocks().isEmpty())) {
                empty.add(path);
            }
        }
        assertEquals(List.of(), empty);
    }

    @Test
    public void everySampleRecipeBakesAsWhenTheDigestsWereTaken() throws Exception {
        Map<String, String> actual = new TreeMap<>();
        for (String path : fixture.definitionPaths()) {
            actual.put(path, digest(fixture.resolved(path)));
        }
        assertEquals(new TreeMap<>(GAME_LIKE), actual);
    }

    @Test
    public void theBakedObjectsHoldTheShapesTheDigestsWereTakenOf() throws Exception {
        for (String path : fixture.definitionPaths()) {
            ProceduralVariants variants = fixture.resolved(path);
            for (IrisObject baked : variants.variants()) {
                int index = Integer.parseInt(baked.getLoadKey().substring(baked.getLoadKey().indexOf('#') + 1));
                ProceduralShape shape = shapeOf(variants, index);
                assertNotNull(path, shape);
                assertEquals(path, variants.variantKey(index), baked.getLoadKey());
                assertEquals(path, shape.width(), baked.getW());
                assertEquals(path, shape.height(), baked.getH());
                assertEquals(path, shape.depth(), baked.getD());
                assertEquals(path, shape.blocks().size(), baked.getBlocks().size());
                for (ProceduralBlock block : shape.blocks()) {
                    assertEquals(path, block.state(), baked.getBlocks().get(new IrisBlockVector(block.x(), block.y(), block.z())));
                }
            }
        }
    }

    private static ProceduralShape shapeOf(ProceduralVariants variants, int index) {
        return variants.generate(index, variants.variantRng(index), variants.newBuilder(), BakeProfile.NONE);
    }

    private static String digest(ProceduralVariants variants) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (IrisObject variant : variants.variants()) {
            update(digest, variant.getLoadKey() + ' ' + variant.getW() + 'x' + variant.getH() + 'x' + variant.getD() + ':');
            variant.getBlocks().forEach((position, state) ->
                    update(digest, position.getBlockX() + "," + position.getBlockY() + "," + position.getBlockZ() + "=" + state.key() + ";"));
            update(digest, "\n");
        }
        return HexFormat.of().formatHex(digest.digest(), 0, 8);
    }

    private static void update(MessageDigest digest, String text) {
        digest.update(text.getBytes(StandardCharsets.UTF_8));
    }
}
