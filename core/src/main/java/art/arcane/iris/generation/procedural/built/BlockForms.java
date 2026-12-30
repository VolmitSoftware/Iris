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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.ObjectBuilder;
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Cuts and turns a material's block the way a built part asked. The members of a block's family are found by how the game
 * names them, such as stone_bricks and stone_brick_stairs, and only used when the platform has them.
 */
public final class BlockForms {
    /** Words a full block's name ends in that its family leaves out. */
    private static final List<String> FULL_BLOCK_WORDS = List.of("_planks", "_block", "_log", "_wood", "_stem", "_hyphae", "_pillar");
    /** What a name may lose and still be the same family: words for how the surface is finished. */
    private static final Set<String> FINISHES = Set.of("stripped", "cracked", "chiseled", "polished", "smooth", "cut", "mossy", "waxed");
    /** Full blocks the game cuts under another name. */
    private static final Map<String, String> NAMED_OTHERWISE = Map.of("quartz_bricks", "quartz_block", "prismarine_bricks", "prismarine",
            "gilded_blackstone", "blackstone", "packed_mud", "mud_bricks");
    /** Name endings of blocks that do not fill their whole space, so nothing connects to them. */
    private static final List<String> PARTIAL_ENDINGS = List.of("_stairs", "_slab", "_wall", "_fence", "_fence_gate", "_pane", "_bars", "_door",
            "_trapdoor", "_button", "_pressure_plate", "_carpet", "_bed", "_sign", "_banner", "torch", "lantern", "chain", "_head", "_skull",
            "candle", "flower_pot", "_rod", "ladder", "vine", "_lichen", "_vein", "resin_clump", "_bud", "_cluster", "chest", "anvil", "bell",
            "brewing_stand", "campfire", "cauldron", "lectern", "grindstone", "stonecutter", "hopper", "_leaves", "scaffolding", "cobweb",
            "enchanting_table", "_shelf", "_sapling", "_mushroom", "snow", "farmland", "dirt_path", "_golem_statue", "heavy_core", "conduit",
            "decorated_pot", "lever");
    /** Full blocks that are named like a partial one. */
    private static final Set<String> FULL_ALL_THE_SAME = Set.of("minecraft:sea_lantern", "minecraft:powder_snow");
    /** Properties that point somewhere. A log's axis is not one of them: it lies as well at any angle. */
    private static final Set<String> POINTING = Set.of("facing", "vertical_direction", "orientation", "shape");
    private static final List<String> SIDES = List.of("north", "east", "south", "west");
    private static final String LEAVES = "_leaves";
    private static final String WOOL = "_wool";
    /** Name endings of blocks that fill their space although light or redstone passes through them. */
    private static final List<String> CLEAR_BLOCKS = List.of("glowstone", ":sea_lantern", ":jack_o_lantern", ":redstone_block", "copper_bulb",
            "copper_grate", ":beacon", ":tnt", ":observer");

    private BlockForms() {
    }

    public static NativeBlockState shaped(ObjectBuilder blocks, NativeBlockState material, BlockShape shape, MaterialForms forms) {
        String written = forms == null ? null : forms.of(shape.form());
        NativeBlockState cut = written == null ? null : blocks.block(written);
        NativeBlockState state = cut == null ? blocks.cut(material, shape.form()) : cut;
        if (shape.facing() != null) {
            if (ProceduralBlocks.hasProperty(state, "facing")) {
                state = blocks.withPropertyIfAccepted(state, "facing", shape.facing().key());
            } else if (ProceduralBlocks.hasProperty(state, "axis")) {
                state = blocks.withPropertyIfAccepted(state, "axis", axisOf(shape));
            }
        }
        if (shape.upper()) {
            state = onUpperHalf(blocks, state);
        }
        for (Map.Entry<String, String> property : shape.properties().entrySet()) {
            if (ProceduralBlocks.hasProperty(state, property.getKey())) {
                state = blocks.withPropertyIfAccepted(state, property.getKey(), property.getValue());
            }
        }
        return state;
    }

    private static NativeBlockState onUpperHalf(ObjectBuilder blocks, NativeBlockState state) {
        if (nameOf(state).endsWith("_slab")) {
            return blocks.withPropertyIfAccepted(state, "type", "top");
        }
        if (!ProceduralBlocks.hasProperty(state, "half")) {
            return state;
        }
        return blocks.withPropertyIfAccepted(state, "half", "lower".equals(ProceduralBlocks.propertyValue(state, "half")) ? "upper" : "top");
    }

    /** The member of the family of {@code material} with the form, as the platform makes it by default. */
    public static NativeBlockState member(NativeBlockState material, BlockForm form) {
        String key = nameOf(material);
        boolean fits = form == BlockForm.WHOLE ? !key.endsWith(BlockForm.PANE.ending()) : key.endsWith(form.ending());
        if (form == BlockForm.FULL || fits) {
            return material;
        }
        for (BlockForm wanted : form.instead() == null ? List.of(form) : List.of(form, form.instead())) {
            for (String candidate : candidates(key, wanted)) {
                NativeBlockState found = existing(candidate);
                if (found != null) {
                    return found;
                }
            }
        }
        NativeBlockState common = form.common() == null ? null : existing(form.common());
        return common == null ? material : common;
    }

    /** A cracked, mossy or cobbled relative of a block with the same cut and direction; {@code state} itself when there is none. */
    public static NativeBlockState worn(NativeBlockState state, Weathering weathering) {
        String key = nameOf(state);
        int colon = key.indexOf(':') + 1;
        String space = key.substring(0, colon);
        String properties = state.key().substring(key.length());
        for (String name : unfinished(key.substring(colon))) {
            if (name.startsWith(weathering.prefix())) {
                return state;
            }
            NativeBlockState found = existing(space + weathering.prefix() + name + properties);
            if (found == null && weathering == Weathering.COBBLED) {
                found = existing(space + "cobble" + name + properties);
            }
            if (found != null) {
                return found;
            }
        }
        return state;
    }

    /** How stone ages, and how the game names the block it becomes. */
    public enum Weathering {
        CRACKED("cracked_"),
        MOSSY("mossy_"),
        COBBLED("cobbled_");

        private final String prefix;

        Weathering(String prefix) {
            this.prefix = prefix;
        }

        String prefix() {
            return prefix;
        }
    }

    /** Whether the block fills its whole space, so fences, walls and panes join it. */
    public static boolean fillsBlock(NativeBlockState state) {
        String key = nameOf(state);
        if (key.endsWith("_slab")) {
            return "double".equals(ProceduralBlocks.propertyValue(state, "type"));
        }
        for (String ending : PARTIAL_ENDINGS) {
            if (key.endsWith(ending)) {
                return false;
            }
        }
        return state.isOccluding() || key.endsWith("glass") || key.endsWith("ice");
    }

    /** Whether the block is cut, points somewhere or differs from side to side, so it only lines up with its neighbours after quarter turns. */
    public static boolean hasShape(NativeBlockState state) {
        String key = nameOf(state);
        if (key.endsWith(LEAVES) || FULL_ALL_THE_SAME.contains(key)) {
            return false;
        }
        if (key.endsWith("_slab")) {
            return !fillsBlock(state);
        }
        for (String ending : PARTIAL_ENDINGS) {
            if (key.endsWith(ending)) {
                return true;
            }
        }
        for (String property : POINTING) {
            if (ProceduralBlocks.hasProperty(state, property)) {
                return true;
            }
        }
        return SIDES.stream().map(side -> ProceduralBlocks.propertyValue(state, side)).distinct().count() > 1;
    }

    /** Whether the side of a block is whole, so that vines, buds, torches and the like can hold on to it. */
    public static boolean isWholeToward(NativeBlockState state, BlockFace side) {
        String name = nameOf(state);
        if (fillsBlock(state) || CLEAR_BLOCKS.stream().anyMatch(name::endsWith)) {
            return true;
        }
        boolean stairs = name.endsWith("_stairs");
        if (!stairs && !name.endsWith("_slab")) {
            return false;
        }
        if (side == BlockFace.UP || side == BlockFace.DOWN) {
            return (side == BlockFace.UP ? "top" : "bottom").equals(ProceduralBlocks.propertyValue(state, stairs ? "half" : "type"));
        }
        String facing = ProceduralBlocks.propertyValue(state, "facing");
        String corner = ProceduralBlocks.propertyValue(state, "shape");
        if (!stairs || facing == null || corner != null && corner.startsWith("outer")) {
            return false;
        }
        BlockFace back = BlockFace.valueOf(facing.toUpperCase(Locale.ROOT));
        return side == back || "inner_left".equals(corner) && side == back.turned(3) || "inner_right".equals(corner) && side == back.turned(1);
    }

    public static String nameOf(NativeBlockState state) {
        String name = state.materialKey();
        if (name != null) {
            return name;
        }
        int bracket = state.key().indexOf('[');
        return bracket < 0 ? state.key() : state.key().substring(0, bracket);
    }

    /** The names the form of a block may have, the closest first. */
    static List<String> candidates(String key, BlockForm form) {
        int colon = key.indexOf(':') + 1;
        String space = key.substring(0, colon);
        Set<String> candidates = new LinkedHashSet<>();
        String name = key.substring(colon);
        List<String> names = unfinished(name);
        if (NAMED_OTHERWISE.containsKey(name)) {
            names.add(NAMED_OTHERWISE.get(name));
        }
        for (String relative : names) {
            for (String stem : stems(relative)) {
                if (form == BlockForm.CARPET && stem.endsWith(WOOL)) {
                    candidates.add(space + stem.substring(0, stem.length() - WOOL.length()) + form.ending());
                }
                candidates.add(space + stem + form.ending());
                if (form == BlockForm.PANE) {
                    candidates.add(space + stem + "_bars");
                }
            }
        }
        return new ArrayList<>(candidates);
    }

    private static List<String> stems(String name) {
        List<String> stems = new ArrayList<>();
        String stem = name;
        for (BlockForm form : BlockForm.values()) {
            if (!form.ending().isEmpty() && stem.endsWith(form.ending())) {
                stem = stem.substring(0, stem.length() - form.ending().length());
                break;
            }
        }
        for (String word : FULL_BLOCK_WORDS) {
            if (stem.endsWith(word)) {
                stem = stem.substring(0, stem.length() - word.length());
                break;
            }
        }
        if (stem.endsWith("bricks") || stem.endsWith("tiles")) {
            stem = stem.substring(0, stem.length() - 1);
        }
        stems.add(stem);
        stems.add(stem + "_brick");
        int lastWord = stem.lastIndexOf('_') + 1;
        stems.add(stem.substring(0, lastWord) + "cut_" + stem.substring(lastWord));
        return stems;
    }

    /** The name, then what is left of it without one of its finishes, without two and so on, the first ones going first. */
    private static List<String> unfinished(String name) {
        Set<String> names = new LinkedHashSet<>(List.of(name));
        List<String> longer = List.of(name);
        while (!longer.isEmpty()) {
            Set<String> shorter = new LinkedHashSet<>();
            for (String finished : longer) {
                List<String> words = List.of(finished.split("_"));
                for (int index = 0; index < words.size(); index++) {
                    if (words.size() > 1 && FINISHES.contains(words.get(index))) {
                        List<String> left = new ArrayList<>(words);
                        left.remove(index);
                        shorter.add(String.join("_", left));
                    }
                }
            }
            names.addAll(shorter);
            longer = List.copyOf(shorter);
        }
        return new ArrayList<>(names);
    }

    private static NativeBlockState existing(String key) {
        NativeBlockState state = B.getStateOrNull(key, false);
        return state == null || state.isAir() ? null : state;
    }

    private static String axisOf(BlockShape shape) {
        return switch (shape.facing()) {
            case UP, DOWN -> "y";
            case EAST, WEST -> "x";
            case NORTH, SOUTH -> "z";
        };
    }
}
