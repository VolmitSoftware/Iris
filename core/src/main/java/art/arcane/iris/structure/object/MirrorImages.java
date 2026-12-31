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

package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.decoration.tree.TreeGrounding;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KMap;

import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Objects flipped across their middle from east to west, and blocks turned over from top to bottom. The image of an
 * object fills the same box, so whatever holds for how far an object reaches holds for its image.
 */
public final class MirrorImages {
    private static final String ROTATION = "rotation";
    private static final String FACING = "facing";
    private static final String ITEMS = "Items";
    private static final String TILE_TEXT = "nbt";
    private static final String SLOT_OF_ITEM = "Slot";
    private static final String SHERDS = "sherds";
    private static final int ROTATIONS = 16;
    private static final Map<String, String> SWAPS = Map.of("east", "west", "west", "east", "left", "right", "right", "left");
    /** A rail along the way it is flipped, which the game has no second name for. */
    private static final String ACROSS = "east_west";
    /** Slots in rows of three, the first on the left. */
    private static final int ROW = 3;
    private static final Pattern SLOT = Pattern.compile("slot_(\\d+)_occupied");
    /** How many quarters of its block a ground cover fills, counted around from its facing. */
    private static final Set<String> QUARTERS_FILLED = Set.of("flower_amount", "segment_amount");
    private static final Map<String, String> OVER = Map.of("up", "down", "down", "up", "top", "bottom", "bottom", "top",
            "upper", "lower", "lower", "upper", "floor", "ceiling", "ceiling", "floor");
    private static final String HANGING = "hanging";
    /** Redstone calls a side it climbs {@code up}. */
    private static final Set<String> SIDES = Set.of("north", "east", "south", "west");

    private MirrorImages() {
    }

    /** Direct edits through the block and tile maps also invalidate an image. */
    static final class CachedImage extends SoftReference<IrisObject> {
        private final long blocks;
        private final long tiles;

        private CachedImage(IrisObject image, long blocks, long tiles) {
            super(image);
            this.blocks = blocks;
            this.tiles = tiles;
        }

        IrisObject get(IrisObject source) {
            return blocks == source.blocks.modificationRevision() && tiles == source.states.modificationRevision()
                    ? get() : null;
        }
    }

    /** The mirror image of {@code object}, shared while the source is unchanged. */
    public static IrisObject of(IrisObject object) {
        // The image points back to its pack. Keep its soft reference on the source
        // so unloading the source releases the image without waiting for heap pressure.
        CachedImage ref = object.mirror;
        IrisObject image = ref == null ? null : ref.get(object);
        if (image != null) return image;
        object.readLock.lock();
        try {
            synchronized (object) {
                ref = object.mirror;
                image = ref == null ? null : ref.get(object);
                if (image == null) {
                    long blocks = object.blocks.modificationRevision();
                    long tiles = object.states.modificationRevision();
                    image = flipped(object);
                    object.mirror = new CachedImage(image, blocks, tiles);
                }
                return image;
            }
        } finally {
            object.readLock.unlock();
        }
    }

    private static IrisObject flipped(IrisObject object) {
        IrisObject source = object.copy();
        IrisObject image = new IrisObject(source.getW(), source.getH(), source.getD());
        image.setLoadKey(source.getLoadKey());
        image.setLoader(source.getLoader());
        image.setLoadFile(source.getLoadFile());
        image.setCenter(source.getCenter());
        image.setRecipe(source.getRecipe());
        // An even width has no middle column, so its box sits one block further west than east.
        int acrossX = source.getW() - 1 - 2 * source.getCenter().getBlockX();
        Map<NativeBlockState, NativeBlockState> states = new HashMap<>();
        source.getBlocks().forEach((position, state) ->
                image.getBlocks().put(flipped(position, acrossX), states.computeIfAbsent(state, MirrorImages::flipped)));
        source.getStates().forEach((position, tile) ->
                image.getStates().put(flipped(position, acrossX), flipped(tile, source.getBlocks().get(position))));
        Map<IrisBlockVector, IrisBlockVector> supports = new LinkedHashMap<>();
        source.getAttachmentSupports().forEach((position, support) -> supports.put(flipped(position, acrossX), flipped(support, acrossX)));
        image.setAttachmentSupports(supports);
        Map<IrisBlockVector, Integer> stands = new HashMap<>();
        source.getStands().forEach((position, stand) -> stands.put(flipped(position, acrossX), stand));
        image.setStands(stands);
        image.setTreeGrounding(flipped(source.getTreeGrounding(), acrossX));
        image.setDetails(flipped(source.getDetails(), acrossX));
        return image;
    }

    private static IrisBlockVector flipped(IrisBlockVector position, int acrossX) {
        return new IrisBlockVector(acrossX - position.getBlockX(), position.getBlockY(), position.getBlockZ());
    }

    private static TreeGrounding flipped(TreeGrounding grounding, int acrossX) {
        if (grounding == null) {
            return null;
        }
        List<TreeGrounding.Root> roots = new ArrayList<>();
        for (TreeGrounding.Root root : grounding.roots()) {
            roots.add(new TreeGrounding.Root(acrossX - root.x(), root.y(), root.z(), flipped(root.state())));
        }
        Set<TreeGrounding.Cell> canopy = new HashSet<>();
        for (TreeGrounding.Cell leaf : grounding.canopy()) {
            canopy.add(new TreeGrounding.Cell(acrossX - leaf.x(), leaf.y(), leaf.z()));
        }
        return TreeGrounding.create(roots, grounding.maxExtension(), canopy);
    }

    private static ObjectDetails flipped(ObjectDetails details, int acrossX) {
        if (details == null) {
            return null;
        }
        Map<IrisBlockVector, ObjectFixture> fixtures = new HashMap<>();
        details.fixtures().forEach((position, fixture) -> fixtures.put(flipped(position, acrossX), fixture));
        List<IrisBlockVector> cleared = details.cleared().stream().map(position -> flipped(position, acrossX)).toList();
        List<ObjectAnchor> anchors = details.anchors().stream()
                .map(anchor -> new ObjectAnchor(anchor.name(), flipped(anchor.position(), acrossX), flipped(anchor.facing()))).toList();
        return ObjectDetails.baked(details.origin() == null ? null : flipped(details.origin(), acrossX), fixtures, cleared, anchors, details.shaped());
    }

    private static BlockFace flipped(BlockFace facing) {
        return facing == BlockFace.EAST || facing == BlockFace.WEST ? facing.opposite() : facing;
    }

    /**
     * The state facing, joined and hinged the other way. Works on property names and values alone, so every platform's
     * blocks flip alike.
     */
    static NativeBlockState flipped(NativeBlockState state) {
        Map<String, String> properties = properties(state.key());
        NativeBlockState image = state;
        for (Map.Entry<String, String> property : properties.entrySet()) {
            String name = property.getKey();
            String from = properties.getOrDefault(source(name), property.getValue());
            String value = name.equals(ROTATION) ? flippedRotation(from) : flippedWords(from);
            if (name.equals(FACING)) {
                value = startOfCover(value, properties);
            }
            if (!value.equals(property.getValue())) {
                image = with(image, name, value);
            }
        }
        return image;
    }

    /** The state of the block when its top becomes its bottom, as in an object that hangs from a ceiling. */
    static NativeBlockState turnedOver(NativeBlockState state) {
        Map<String, String> properties = properties(state.key());
        NativeBlockState over = state;
        for (Map.Entry<String, String> property : turnedOver(properties).entrySet()) {
            if (!property.getValue().equals(properties.get(property.getKey()))) {
                over = with(over, property.getKey(), property.getValue());
            }
        }
        return over;
    }

    /** What the properties of a block become when its top becomes its bottom. */
    public static Map<String, String> turnedOver(Map<String, String> properties) {
        Map<String, String> over = new LinkedHashMap<>();
        properties.forEach((name, value) -> {
            if (name.equals(HANGING)) {
                over.put(name, Boolean.toString(!Boolean.parseBoolean(value)));
            } else if (OVER.containsKey(name)) {
                // The post of a wall and the top of a vine have no side below to change with.
                over.put(name, properties.getOrDefault(OVER.get(name), value));
            } else {
                over.put(name, SIDES.contains(name) ? value : turnedOverWord(value));
            }
        });
        return over;
    }

    /** Turns {@code top} into {@code bottom} and {@code up_north} into {@code down_north}. */
    private static String turnedOverWord(String value) {
        int end = value.indexOf('_');
        String word = end < 0 ? value : value.substring(0, end);
        return OVER.getOrDefault(word, word) + value.substring(word.length());
    }

    /** The property an image takes its value for {@code name} from: the side or slot across. */
    private static String source(String name) {
        Matcher slot = SLOT.matcher(name);
        return slot.matches() ? "slot_" + acrossRow(Integer.parseInt(slot.group(1))) + "_occupied" : SWAPS.getOrDefault(name, name);
    }

    private static int acrossRow(int slot) {
        return slot - slot % ROW + ROW - 1 - slot % ROW;
    }

    /** Petals and leaves fill their block one way around, so the image starts from where the last of them lay. */
    private static String startOfCover(String facing, Map<String, String> properties) {
        for (String amount : QUARTERS_FILLED) {
            if (properties.containsKey(amount)) {
                return BlockFace.valueOf(facing.toUpperCase(Locale.ROOT)).turned(Integer.parseInt(properties.get(amount))).key();
            }
        }
        return facing;
    }

    /** What a block holds, with whatever stands to its left on its right. */
    private static TileData flipped(TileData tile, NativeBlockState state) {
        if (tile == null || state == null || tile.getProperties() == null) {
            return tile;
        }
        Map<String, String> properties = properties(state.key());
        if ((properties.containsKey("slot_0_occupied") || properties.containsKey("side_chain")) && tile.getProperties().get(ITEMS) instanceof List<?> items) {
            return with(tile, ITEMS, items.stream().map(MirrorImages::acrossRow).toList());
        }
        // A pot lists its sherds from the back over the left and the right to the front.
        if (tile.getProperties().get(SHERDS) instanceof List<?> sherds && sherds.size() == 4) {
            return with(tile, SHERDS, List.of(sherds.get(0), sherds.get(2), sherds.get(1), sherds.get(3)));
        }
        return tile;
    }

    private static Object acrossRow(Object item) {
        if (!(item instanceof Map<?, ?> stack) || !(stack.get(SLOT_OF_ITEM) instanceof Number slot)) {
            return item;
        }
        KMap<String, Object> moved = new KMap<>();
        stack.forEach((name, value) -> moved.put((String) name, value));
        moved.put(SLOT_OF_ITEM, (long) acrossRow(slot.intValue()));
        return moved;
    }

    private static TileData with(TileData tile, String name, Object value) {
        TileData changed = tile.clone();
        changed.getProperties().put(name, value);
        // The text of the whole tile still has the old order, and it would win.
        changed.getProperties().remove(TILE_TEXT);
        return changed;
    }

    private static Map<String, String> properties(String key) {
        int open = key.indexOf('[');
        int close = key.indexOf(']', open + 1);
        Map<String, String> properties = new LinkedHashMap<>();
        if (open >= 0 && close > open) {
            for (String property : key.substring(open + 1, close).split(",")) {
                int equals = property.indexOf('=');
                if (equals > 0) {
                    properties.put(property.substring(0, equals).trim(), property.substring(equals + 1).trim());
                }
            }
        }
        return properties;
    }

    /** Turns {@code outer_left} into {@code outer_right} and {@code ascending_east} into {@code ascending_west}. */
    private static String flippedWords(String value) {
        if (value.equals(ACROSS)) {
            return value;
        }
        String[] words = value.split("_");
        for (int index = 0; index < words.length; index++) {
            words[index] = SWAPS.getOrDefault(words[index], words[index]);
        }
        return String.join("_", words);
    }

    private static String flippedRotation(String value) {
        try {
            return Integer.toString(Math.floorMod(-Integer.parseInt(value), ROTATIONS));
        } catch (NumberFormatException notASixteenth) {
            return value;
        }
    }

    private static NativeBlockState with(NativeBlockState state, String name, String value) {
        try {
            NativeBlockState changed = state.withProperty(name, value);
            return changed == null ? state : changed;
        } catch (IllegalArgumentException notAccepted) {
            return state;
        }
    }
}
