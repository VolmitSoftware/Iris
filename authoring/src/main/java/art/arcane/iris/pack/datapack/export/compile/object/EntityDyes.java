package art.arcane.iris.pack.datapack.export.compile.object;

import art.arcane.volmlib.util.nbt.tag.CompoundTag;

import java.util.List;

/** How the game saves the dye colour of an entity. */
final class EntityDyes {
    /** In the order of the numbers the game saves. */
    private static final List<String> NUMBERED = List.of("white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black");

    private EntityDyes() {
    }

    /** @param dye the colour as the game names it; null leaves the entity as it comes */
    static void put(CompoundTag nbt, String type, String dye) {
        if (dye == null) {
            return;
        }
        switch (type) {
            case Cushions.TYPE -> nbt.putString("color", dye);
            case "minecraft:sheep", "minecraft:shulker" -> nbt.putByte("Color", (byte) NUMBERED.indexOf(dye));
            case "minecraft:cat", "minecraft:wolf" -> nbt.putByte("CollarColor", (byte) NUMBERED.indexOf(dye));
            default -> {
            }
        }
    }
}
