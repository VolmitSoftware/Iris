package art.arcane.iris.platform.bukkit;

import art.arcane.iris.generation.block.IrisCustomData;
import art.arcane.iris.integration.BlockStateIdentifiers;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.collection.Pair;
import org.bukkit.Axis;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns the facing, axis, rotation and connection properties of an external plugin's custom block.
 */
final class BukkitCustomDataRotator {
    private static final Map<String, BlockFace> NAMED_FACES = Map.of(
            "north", BlockFace.NORTH, "south", BlockFace.SOUTH,
            "east", BlockFace.EAST, "west", BlockFace.WEST,
            "up", BlockFace.UP, "down", BlockFace.DOWN);
    private static final List<BlockFace> ROTATION_FACES = List.of(
            BlockFace.SOUTH, BlockFace.SOUTH_SOUTH_WEST, BlockFace.SOUTH_WEST, BlockFace.WEST_SOUTH_WEST,
            BlockFace.WEST, BlockFace.WEST_NORTH_WEST, BlockFace.NORTH_WEST, BlockFace.NORTH_NORTH_WEST,
            BlockFace.NORTH, BlockFace.NORTH_NORTH_EAST, BlockFace.NORTH_EAST, BlockFace.EAST_NORTH_EAST,
            BlockFace.EAST, BlockFace.EAST_SOUTH_EAST, BlockFace.SOUTH_EAST, BlockFace.SOUTH_SOUTH_EAST);

    private BukkitCustomDataRotator() {
    }

    /** Returns null when the block carries no orientation, and the block itself when the turn leaves it unchanged or unresolvable. */
    static BlockData rotate(IrisObjectRotation rotation, IrisCustomData custom, int spinx, int spiny, int spinz) {
        Pair<Identifier, KMap<String, String>> parsed = BlockStateIdentifiers.parseState(custom.getCustom());
        KMap<String, String> original = parsed.getB();
        if (original.isEmpty()) {
            return null;
        }
        BukkitQuarterTurn turn = BukkitQuarterTurn.of(rotation, spinx, spiny, spinz);
        KMap<String, String> rotated = new KMap<>(original);
        boolean oriented = turnFacing(turn, original, rotated);
        oriented |= turnAxis(turn, original, rotated);
        oriented |= turnRotation(turn, original, rotated);
        oriented |= moveConnections(turn, original, rotated);
        if (!oriented) {
            return null;
        }
        if (rotated.equals(original)) {
            return custom;
        }
        BlockData resolved = BukkitBlockResolution.resolveOrNull(BlockStateIdentifiers.buildState(parsed.getA(), rotated).toString());
        return resolved instanceof IrisCustomData ? resolved : custom;
    }

    private static boolean turnFacing(BukkitQuarterTurn turn, Map<String, String> original, Map<String, String> rotated) {
        String facing = original.get("facing");
        if (facing == null || !NAMED_FACES.containsKey(facing)) {
            return false;
        }
        rotated.put("facing", propertyName(turn.face(NAMED_FACES.get(facing))));
        return true;
    }

    private static boolean turnAxis(BukkitQuarterTurn turn, Map<String, String> original, Map<String, String> rotated) {
        Axis axis = switch (original.getOrDefault("axis", "")) {
            case "x" -> Axis.X;
            case "y" -> Axis.Y;
            case "z" -> Axis.Z;
            default -> null;
        };
        if (axis == null) {
            return false;
        }
        Axis result = BukkitBlockFaces.axis(turn.apply(BukkitBlockFaces.customAxisFace(axis)));
        rotated.put("axis", result.name().toLowerCase(Locale.ROOT));
        return true;
    }

    private static boolean turnRotation(BukkitQuarterTurn turn, Map<String, String> original, Map<String, String> rotated) {
        int rotation = rotationIndex(original.get("rotation"));
        if (rotation < 0) {
            return false;
        }
        BlockFace face = BukkitBlockFaces.hexFace(turn.apply(ROTATION_FACES.get(rotation)));
        int result = ROTATION_FACES.indexOf(face);
        if (result >= 0) {
            rotated.put("rotation", Integer.toString(result));
        }
        return true;
    }

    private static boolean moveConnections(BukkitQuarterTurn turn, Map<String, String> original, Map<String, String> rotated) {
        boolean moved = false;
        for (Map.Entry<String, BlockFace> entry : NAMED_FACES.entrySet()) {
            String value = original.get(entry.getKey());
            if (value == null) {
                continue;
            }
            String destination = propertyName(turn.face(entry.getValue()));
            if (original.containsKey(destination)) {
                rotated.put(destination, value);
            }
            moved = true;
        }
        return moved;
    }

    private static String propertyName(BlockFace face) {
        return face.name().toLowerCase(Locale.ROOT);
    }

    private static int rotationIndex(String value) {
        if (value == null) {
            return -1;
        }
        try {
            int rotation = Integer.parseInt(value);
            return rotation >= 0 && rotation < ROTATION_FACES.size() ? rotation : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }
}
