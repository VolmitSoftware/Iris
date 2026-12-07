package art.arcane.iris.platform.bukkit;

import art.arcane.iris.generation.block.IrisCustomData;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import org.bukkit.Axis;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.data.type.RedstoneWire;
import org.bukkit.block.data.type.Wall;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns Bukkit block data the way an object rotation turns the object around it.
 */
public final class BukkitStateRotator implements IrisObjectRotation.StateRotator {
    private static final List<BlockFace> WALL_FACES = List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST);

    @Override
    public NativeBlockState rotate(IrisObjectRotation rotation, NativeBlockState state, int spinx, int spiny, int spinz) {
        BlockData original = (BlockData) state.nativeHandle();
        if (!rotation.canRotate()) {
            return state;
        }
        if (original instanceof IrisCustomData custom) {
            BlockData rotated = BukkitCustomDataRotator.rotate(rotation, custom, spinx, spiny, spinz);
            if (rotated != null) {
                return rotated == original ? state : BukkitBlockState.of(rotated);
            }
        }
        if (!carriesOrientation(original)) {
            return state;
        }
        return rotation.memoizedRotation(state, spinx, spiny, spinz, () -> {
            BlockData rotated = rotate(rotation, original.clone(), spinx, spiny, spinz);
            return rotated == null ? null : BukkitBlockState.of(rotated);
        });
    }

    /** Turns the data in place where it can; returns null when a facing block cannot survive the turn. */
    public BlockData rotate(IrisObjectRotation rotation, BlockData data, int spinx, int spiny, int spinz) {
        if (rotation.canRotate() && data instanceof IrisCustomData custom) {
            BlockData rotated = BukkitCustomDataRotator.rotate(rotation, custom, spinx, spiny, spinz);
            if (rotated != null) {
                return rotated;
            }
        }
        if (!rotation.canRotate()) {
            return data;
        }
        try {
            return rotateFacingData(data, BukkitQuarterTurn.of(rotation, spinx, spiny, spinz));
        } catch (Exception e) {
            GenerationFailures.skipPlacement(e, "block rotation", String.valueOf(data), spinx, spiny, spinz, "none");
            return data;
        }
    }

    private static boolean carriesOrientation(BlockData data) {
        return data instanceof Directional
                || data instanceof Rotatable
                || data instanceof Orientable
                || data instanceof MultipleFacing
                || data instanceof Wall
                || data instanceof RedstoneWire;
    }

    private static BlockData rotateFacingData(BlockData data, BukkitQuarterTurn turn) {
        if (data instanceof Directional directional) {
            return rotateDirectional(data, directional, turn);
        }
        if (data instanceof Rotatable rotatable) {
            rotatable.setRotation(BukkitBlockFaces.hexFace(turn.apply(BukkitBlockFaces.horizontalVector(rotatable.getRotation()))));
        } else if (data instanceof Orientable orientable) {
            rotateOrientable(orientable, turn);
        } else if (data instanceof MultipleFacing multipleFacing) {
            rotateMultipleFacing(multipleFacing, turn);
        } else if (data instanceof Wall wall) {
            rotateWall(wall, turn);
        } else if (data instanceof RedstoneWire wire) {
            rotateRedstoneWire(wire, turn);
        }
        return data;
    }

    /** Takes the block both as data and as directional so the bytecode never widens one Bukkit type to another. */
    private static BlockData rotateDirectional(BlockData data, Directional directional, BukkitQuarterTurn turn) {
        BlockFace turned = turn.face(directional.getFacing());
        if (directional.getFaces().contains(turned)) {
            directional.setFacing(turned);
            return data;
        }
        return directional.getMaterial().isSolid() ? data : null;
    }

    private static void rotateOrientable(Orientable orientable, BukkitQuarterTurn turn) {
        Axis turned = BukkitBlockFaces.axis(turn.apply(BukkitBlockFaces.orientableAxisFace(orientable.getAxis())));
        if (!turned.equals(orientable.getAxis()) && orientable.getAxes().contains(turned)) {
            orientable.setAxis(turned);
        }
    }

    private static void rotateMultipleFacing(MultipleFacing multipleFacing, BukkitQuarterTurn turn) {
        List<BlockFace> faces = new KList<>();
        for (BlockFace face : multipleFacing.getFaces()) {
            BlockFace turned = turn.face(face);
            if (multipleFacing.getAllowedFaces().contains(turned)) {
                faces.add(turned);
            }
        }
        for (BlockFace face : multipleFacing.getFaces()) {
            multipleFacing.setFace(face, false);
        }
        for (BlockFace face : faces) {
            multipleFacing.setFace(face, true);
        }
    }

    private static void rotateWall(Wall wall, BukkitQuarterTurn turn) {
        KMap<BlockFace, Wall.Height> heights = new KMap<>();
        for (BlockFace face : WALL_FACES) {
            Wall.Height height = wall.getHeight(face);
            BlockFace turned = turn.face(face);
            if (WALL_FACES.contains(turned)) {
                heights.put(turned, height);
            }
        }
        for (BlockFace face : WALL_FACES) {
            wall.setHeight(face, heights.getOrDefault(face, Wall.Height.NONE));
        }
    }

    private static void rotateRedstoneWire(RedstoneWire wire, BukkitQuarterTurn turn) {
        Map<BlockFace, RedstoneWire.Connection> connections = new HashMap<>();
        Set<BlockFace> allowed = wire.getAllowedFaces();
        for (BlockFace face : allowed) {
            RedstoneWire.Connection connection = wire.getFace(face);
            BlockFace turned = turn.face(face);
            if (allowed.contains(turned)) {
                connections.put(turned, connection);
            }
        }
        for (BlockFace face : allowed) {
            wire.setFace(face, connections.getOrDefault(face, RedstoneWire.Connection.NONE));
        }
    }
}
