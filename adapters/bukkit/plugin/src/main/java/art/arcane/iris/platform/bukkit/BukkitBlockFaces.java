package art.arcane.iris.platform.bukkit;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import org.bukkit.Axis;
import org.bukkit.block.BlockFace;

/**
 * Maps rotated unit vectors back onto Bukkit faces and axes.
 */
final class BukkitBlockFaces {
    private static final int HEX_FACE_RADIUS = 2;
    private static final BlockFace[][] HEX_FACES = hexFaceTable();

    private BukkitBlockFaces() {
    }

    static IrisBlockVector vector(BlockFace face) {
        return new IrisBlockVector(face.getModX(), face.getModY(), face.getModZ());
    }

    static IrisBlockVector horizontalVector(BlockFace face) {
        return new IrisBlockVector(face.getModX(), 0, face.getModZ());
    }

    static BlockFace face(IrisBlockVector v) {
        int x = (int) Math.round(v.getX());
        int y = (int) Math.round(v.getY());
        int z = (int) Math.round(v.getZ());

        if (x == 0 && z == -1) {
            return BlockFace.NORTH;
        }
        if (x == 0 && z == 1) {
            return BlockFace.SOUTH;
        }
        if (x == 1 && z == 0) {
            return BlockFace.EAST;
        }
        if (x == -1 && z == 0) {
            return BlockFace.WEST;
        }
        if (y > 0) {
            return BlockFace.UP;
        }
        if (y < 0) {
            return BlockFace.DOWN;
        }
        return BlockFace.SOUTH;
    }

    static BlockFace hexFace(IrisBlockVector v) {
        BlockFace horizontal = hexFace(v.getBlockX(), v.getBlockZ());
        if (horizontal != null) {
            return horizontal;
        }
        int y = v.getBlockY();
        if (y > 0) {
            return BlockFace.UP;
        }
        if (y < 0) {
            return BlockFace.DOWN;
        }
        return BlockFace.SOUTH;
    }

    static Axis axis(IrisBlockVector v) {
        if (Math.abs(v.getBlockX()) > Math.max(Math.abs(v.getBlockY()), Math.abs(v.getBlockZ()))) {
            return Axis.X;
        }
        if (Math.abs(v.getBlockY()) > Math.max(Math.abs(v.getBlockX()), Math.abs(v.getBlockZ()))) {
            return Axis.Y;
        }
        if (Math.abs(v.getBlockZ()) > Math.max(Math.abs(v.getBlockX()), Math.abs(v.getBlockY()))) {
            return Axis.Z;
        }
        return Axis.Y;
    }

    /** The face a block axis points along; custom block properties measure the z axis from north. */
    static BlockFace customAxisFace(Axis axis) {
        return switch (axis) {
            case X -> BlockFace.EAST;
            case Y -> BlockFace.UP;
            case Z -> BlockFace.NORTH;
        };
    }

    /** The face a block axis points along; vanilla orientable blocks measure the z axis from south. */
    static BlockFace orientableAxisFace(Axis axis) {
        return switch (axis) {
            case X -> BlockFace.EAST;
            case Y -> BlockFace.UP;
            case Z -> BlockFace.SOUTH;
        };
    }

    private static BlockFace hexFace(int x, int z) {
        if (x < -HEX_FACE_RADIUS || x > HEX_FACE_RADIUS || z < -HEX_FACE_RADIUS || z > HEX_FACE_RADIUS) {
            return null;
        }
        return HEX_FACES[x + HEX_FACE_RADIUS][z + HEX_FACE_RADIUS];
    }

    /** The sixteen compass faces by their horizontal unit offset, indexed [x + radius][z + radius]. */
    private static BlockFace[][] hexFaceTable() {
        int size = HEX_FACE_RADIUS * 2 + 1;
        BlockFace[][] faces = new BlockFace[size][size];
        putHexFace(faces, 0, -1, BlockFace.NORTH);
        putHexFace(faces, 1, -2, BlockFace.NORTH_NORTH_EAST);
        putHexFace(faces, 1, -1, BlockFace.NORTH_EAST);
        putHexFace(faces, 2, -1, BlockFace.EAST_NORTH_EAST);
        putHexFace(faces, 1, 0, BlockFace.EAST);
        putHexFace(faces, 2, 1, BlockFace.EAST_SOUTH_EAST);
        putHexFace(faces, 1, 1, BlockFace.SOUTH_EAST);
        putHexFace(faces, 1, 2, BlockFace.SOUTH_SOUTH_EAST);
        putHexFace(faces, 0, 1, BlockFace.SOUTH);
        putHexFace(faces, -1, 2, BlockFace.SOUTH_SOUTH_WEST);
        putHexFace(faces, -1, 1, BlockFace.SOUTH_WEST);
        putHexFace(faces, -2, 1, BlockFace.WEST_SOUTH_WEST);
        putHexFace(faces, -1, 0, BlockFace.WEST);
        putHexFace(faces, -2, -1, BlockFace.WEST_NORTH_WEST);
        putHexFace(faces, -1, -1, BlockFace.NORTH_WEST);
        putHexFace(faces, -1, -2, BlockFace.NORTH_NORTH_WEST);
        return faces;
    }

    private static void putHexFace(BlockFace[][] faces, int x, int z, BlockFace face) {
        faces[x + HEX_FACE_RADIUS][z + HEX_FACE_RADIUS] = face;
    }
}
