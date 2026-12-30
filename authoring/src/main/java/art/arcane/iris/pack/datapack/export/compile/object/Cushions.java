package art.arcane.iris.pack.datapack.export.compile.object;

import art.arcane.iris.pack.datapack.export.VanillaBlockState;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;
import art.arcane.volmlib.util.nbt.tag.IntArrayTag;

/** Where the entities of a template start. A cushion does not fall, so it has to lie on its block. */
public final class Cushions {
    static final String TYPE = "minecraft:cushion";
    private static final double CARPET = 1D / 16D;

    private Cushions() {
    }

    /** How high above the bottom of a block an entity starts. */
    public static double height(CompoundTag entity, VanillaBlockState block) {
        if (!TYPE.equals(entity.getString("id"))) {
            return 1;
        }
        if (block.name().endsWith("_carpet")) {
            return CARPET;
        }
        boolean low = "bottom".equals(block.properties().get(block.name().endsWith("_stairs") ? "half" : "type"));
        return low ? 0.5 : 1;
    }

    /** Names the block it is attached to. The game writes the real one when it places a template, but only over one that is there. */
    static void attach(CompoundTag nbt, String type) {
        if (TYPE.equals(type)) {
            nbt.put("block_pos", new IntArrayTag(new int[3]));
        }
    }
}
