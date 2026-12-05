/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;

import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.validation.MissingBlockState;
import art.arcane.iris.platform.bukkit.BukkitBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.IrisCustomData;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.Accessors;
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
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Snippet("object-rotator")
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("Configures rotation for iris")
@Data
public class IrisObjectRotation {
    private static volatile StateRotator PLATFORM_ROTATOR = null;
    private static final Object ROTATED_AWAY = new Object();
    private static final int SPIN_STEPS = 5;
    private static final int HEX_FACE_RADIUS = 2;

    public interface StateRotator {
        NativeBlockState rotate(IrisObjectRotation rotation, NativeBlockState state, int spinx, int spiny, int spinz);
    }

    public static synchronized StateRotator bindPlatformRotator(StateRotator rotator) {
        StateRotator previous = PLATFORM_ROTATOR;
        PLATFORM_ROTATOR = Objects.requireNonNull(rotator, "rotator");
        return previous;
    }

    public static synchronized void restorePlatformRotator(StateRotator rotator) {
        PLATFORM_ROTATOR = rotator;
    }

    private static final class Faces {
        private static final List<BlockFace> WALL_FACES = List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST);

    }

    @Description("If this rotator is enabled or not")
    private boolean enabled = true;

    @Description("The x axis rotation")
    private IrisAxisRotationClamp xAxis = new IrisAxisRotationClamp();

    @Description("The y axis rotation")
    private IrisAxisRotationClamp yAxis = new IrisAxisRotationClamp(true, false, 0, 0, 90);

    @Description("The z axis rotation")
    private IrisAxisRotationClamp zAxis = new IrisAxisRotationClamp();

    @Getter(AccessLevel.NONE)
    @ToString.Exclude
    private final transient ConcurrentHashMap<NativeBlockState, Object[]> stateRotations = new ConcurrentHashMap<>();

    public static IrisObjectRotation xFlip180() {
        IrisObjectRotation rt = new IrisObjectRotation();
        IrisAxisRotationClamp rtx = new IrisAxisRotationClamp();
        IrisAxisRotationClamp rty = new IrisAxisRotationClamp();
        IrisAxisRotationClamp rtz = new IrisAxisRotationClamp();
        rt.setEnabled(true);
        rt.setXAxis(rtx);
        rt.setYAxis(rty);
        rt.setZAxis(rtz);
        rtx.setEnabled(true);
        rtx.minMax(180);
        rty.setEnabled(false);
        rtz.setEnabled(false);
        return rt;
    }

    public static IrisObjectRotation xFlip180RandomY() {
        IrisObjectRotation rt = xFlip180();
        rt.setYAxis(new IrisAxisRotationClamp(true, false, 0, 0, 90));
        return rt;
    }

    public static IrisObjectRotation xFlip180WithY(double y) {
        IrisObjectRotation rt = xFlip180();
        IrisAxisRotationClamp rty = new IrisAxisRotationClamp();
        rty.setEnabled(true);
        rty.setInterval(90);
        rty.minMax(y);
        rt.setYAxis(rty);
        return rt;
    }

    public static IrisObjectRotation of(double x, double y, double z) {
        IrisObjectRotation rt = new IrisObjectRotation();
        IrisAxisRotationClamp rtx = new IrisAxisRotationClamp();
        IrisAxisRotationClamp rty = new IrisAxisRotationClamp();
        IrisAxisRotationClamp rtz = new IrisAxisRotationClamp();
        rt.setEnabled(x != 0 || y != 0 || z != 0);
        rt.setXAxis(rtx);
        rt.setYAxis(rty);
        rt.setZAxis(rtz);
        rtx.setEnabled(x != 0);
        rty.setEnabled(y != 0);
        rtz.setEnabled(z != 0);
        rtx.setInterval(90);
        rty.setInterval(90);
        rtz.setInterval(90);
        rtx.minMax(x);
        rty.minMax(y);
        rtz.minMax(z);

        return rt;
    }

    public double getYRotation(int spin) {
        return getRotation(spin, yAxis);
    }

    public double getXRotation(int spin) {
        return getRotation(spin, xAxis);
    }

    public double getZRotation(int spin) {
        return getRotation(spin, zAxis);
    }

    public IrisBlockVector rotate(IrisBlockVector direction) {
        return rotate(direction, 0, 0, 0);
    }

    public IrisDirection rotate(IrisDirection direction) {
        IrisBlockVector v = rotate(new IrisBlockVector(direction.x(), direction.y(), direction.z()));
        double m = Double.MAX_VALUE;
        IrisDirection s = null;

        for (IrisDirection i : IrisDirection.values()) {
            double g = new IrisBlockVector(i.x(), i.y(), i.z()).distance(v);

            if (g < m) {
                m = g;
                s = i;
            }
        }

        return s;
    }

    public double getRotation(int spin, IrisAxisRotationClamp clamp) {
        if (!enabled) {
            return 0;
        }

        if (!clamp.isEnabled()) {
            return 0;
        }

        return clamp.getRadians(spin);
    }

    public BlockFace getFace(IrisBlockVector v) {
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

    public BlockFace getHexFace(IrisBlockVector v) {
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

    private static BlockFace hexFace(int x, int z) {
        if (x < -HEX_FACE_RADIUS || x > HEX_FACE_RADIUS || z < -HEX_FACE_RADIUS || z > HEX_FACE_RADIUS) {
            return null;
        }
        return HexFaces.TABLE[x + HEX_FACE_RADIUS][z + HEX_FACE_RADIUS];
    }

    /** Holds the table apart so loading the rotation never loads Bukkit's BlockFace on platforms without it. */
    private static final class HexFaces {
        static final BlockFace[][] TABLE = hexFaceTable();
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

    public BlockFace faceForAxis(Axis axis) {
        return switch (axis) {
            case X -> BlockFace.EAST;
            case Y -> BlockFace.UP;
            case Z -> BlockFace.NORTH;
        };

    }

    public Axis axisFor(BlockFace f) {
        return switch (f) {
            case NORTH, SOUTH -> Axis.Z;
            case EAST, WEST -> Axis.X;
            default -> Axis.Y;
        };

    }

    public Axis axisFor2D(BlockFace f) {
        return switch (f) {
            case EAST, WEST, UP, DOWN -> Axis.X;
            default -> Axis.Z;
        };

    }

    public NativeBlockState rotate(NativeBlockState state, int spinx, int spiny, int spinz) {
        if (state == null) {
            return null;
        }
        if (MissingBlockState.isPlaceholder(state)) {
            return state;
        }

        StateRotator rotator = PLATFORM_ROTATOR;
        if (rotator != null) {
            return rotator.rotate(this, state, spinx, spiny, spinz);
        }

        BlockData original = (BlockData) state.nativeHandle();
        if (!canRotate()) {
            return state;
        }
        if (original instanceof IrisCustomData custom) {
            BlockData rotated = BukkitBlockState.rotateCustomData(this, custom, spinx, spiny, spinz);
            if (rotated != null) {
                return rotated == original ? state : BukkitBlockState.of(rotated);
            }
        }
        if (!canRotateBlockData(original)) {
            return state;
        }

        Object[] rotations = stateRotations.computeIfAbsent(state, (NativeBlockState ignored) -> new Object[SPIN_STEPS * SPIN_STEPS * SPIN_STEPS]);
        int index = (spinStep(spinx) * SPIN_STEPS + spinStep(spiny)) * SPIN_STEPS + spinStep(spinz);
        Object memo = rotations[index];
        if (memo == null) {
            BlockData rotated = rotate(original.clone(), spinx, spiny, spinz);
            memo = rotated == null ? ROTATED_AWAY : BukkitBlockState.of(rotated);
            rotations[index] = memo;
        }
        return memo == ROTATED_AWAY ? null : (NativeBlockState) memo;
    }

    private static int spinStep(int spin) {
        return (int) Math.ceil(Math.abs((spin % 360D) / 90D));
    }

    private static boolean canRotateBlockData(BlockData data) {
        return data instanceof Directional
                || data instanceof Rotatable
                || data instanceof Orientable
                || data instanceof MultipleFacing
                || data instanceof Wall
                || data instanceof RedstoneWire;
    }

    public BlockData rotate(BlockData dd, int spinxx, int spinyy, int spinzz) {
        if (canRotate() && dd instanceof IrisCustomData custom) {
            BlockData rotated = BukkitBlockState.rotateCustomData(this, custom, spinxx, spinyy, spinzz);
            if (rotated != null) {
                return rotated;
            }
        }
        if (!canRotate()) {
            return dd;
        }
        try {
            return rotateFacingData(dd, quarterTurnDegrees(spinxx), quarterTurnDegrees(spinyy), quarterTurnDegrees(spinzz));
        } catch (Exception e) {
            GenerationFailures.skipPlacement(e, "block rotation", String.valueOf(dd), spinxx, spinyy, spinzz, "none");
            return dd;
        }
    }

    private static int quarterTurnDegrees(int spin) {
        return 90 * spinStep(spin);
    }

    /** Turns whichever facing property the block carries; returns null when a facing block cannot survive the turn. */
    private BlockData rotateFacingData(BlockData data, int spinx, int spiny, int spinz) {
        if (data instanceof Directional directional) {
            return rotateDirectional(data, directional, spinx, spiny, spinz);
        }
        if (data instanceof Rotatable rotatable) {
            rotatable.setRotation(getHexFace(rotate(horizontalVector(rotatable.getRotation()), spinx, spiny, spinz)));
        } else if (data instanceof Orientable orientable) {
            rotateOrientable(orientable, spinx, spiny, spinz);
        } else if (data instanceof MultipleFacing multipleFacing) {
            rotateMultipleFacing(multipleFacing, spinx, spiny, spinz);
        } else if (data instanceof Wall wall) {
            rotateWall(wall, spinx, spiny, spinz);
        } else if (data instanceof RedstoneWire wire) {
            rotateRedstoneWire(wire, spinx, spiny, spinz);
        }
        return data;
    }

    /** Takes the block both as data and as directional so the bytecode never widens one Bukkit type to another. */
    private BlockData rotateDirectional(BlockData data, Directional directional, int spinx, int spiny, int spinz) {
        BlockFace turned = rotatedFace(directional.getFacing(), spinx, spiny, spinz);
        if (directional.getFaces().contains(turned)) {
            directional.setFacing(turned);
            return data;
        }
        return directional.getMaterial().isSolid() ? data : null;
    }

    private void rotateOrientable(Orientable orientable, int spinx, int spiny, int spinz) {
        Axis turned = getAxis(rotate(vector(getFace(orientable.getAxis())), spinx, spiny, spinz));
        if (!turned.equals(orientable.getAxis()) && orientable.getAxes().contains(turned)) {
            orientable.setAxis(turned);
        }
    }

    private void rotateMultipleFacing(MultipleFacing multipleFacing, int spinx, int spiny, int spinz) {
        List<BlockFace> faces = new KList<>();
        for (BlockFace face : multipleFacing.getFaces()) {
            BlockFace turned = rotatedFace(face, spinx, spiny, spinz);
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

    private void rotateWall(Wall wall, int spinx, int spiny, int spinz) {
        KMap<BlockFace, Wall.Height> heights = new KMap<>();
        for (BlockFace face : Faces.WALL_FACES) {
            Wall.Height height = wall.getHeight(face);
            BlockFace turned = rotatedFace(face, spinx, spiny, spinz);
            if (Faces.WALL_FACES.contains(turned)) {
                heights.put(turned, height);
            }
        }
        for (BlockFace face : Faces.WALL_FACES) {
            wall.setHeight(face, heights.getOrDefault(face, Wall.Height.NONE));
        }
    }

    private void rotateRedstoneWire(RedstoneWire wire, int spinx, int spiny, int spinz) {
        Map<BlockFace, RedstoneWire.Connection> connections = new HashMap<>();
        Set<BlockFace> allowed = wire.getAllowedFaces();
        for (BlockFace face : allowed) {
            RedstoneWire.Connection connection = wire.getFace(face);
            BlockFace turned = rotatedFace(face, spinx, spiny, spinz);
            if (allowed.contains(turned)) {
                connections.put(turned, connection);
            }
        }
        for (BlockFace face : allowed) {
            wire.setFace(face, connections.getOrDefault(face, RedstoneWire.Connection.NONE));
        }
    }

    private BlockFace rotatedFace(BlockFace face, int spinx, int spiny, int spinz) {
        return getFace(rotate(vector(face), spinx, spiny, spinz));
    }

    private static IrisBlockVector vector(BlockFace face) {
        return new IrisBlockVector(face.getModX(), face.getModY(), face.getModZ());
    }

    private static IrisBlockVector horizontalVector(BlockFace face) {
        return new IrisBlockVector(face.getModX(), 0, face.getModZ());
    }

    public Axis getAxis(IrisBlockVector v) {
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

    private BlockFace getFace(Axis axis) {
        return switch (axis) {
            case X -> BlockFace.EAST;
            case Y -> BlockFace.UP;
            case Z -> BlockFace.SOUTH;
        };
    }

    public IrisPosition rotate(IrisPosition b) {
        return rotate(b, 0, 0, 0);
    }

    public IrisPosition rotate(IrisPosition b, int spinx, int spiny, int spinz) {
        IrisBlockVector v = rotate(new IrisBlockVector(b.getX(), b.getY(), b.getZ()), spinx, spiny, spinz);
        return new IrisPosition(v.getBlockX(), v.getBlockY(), v.getBlockZ());
    }

    public IrisBlockVector rotate(IrisBlockVector b, int spinx, int spiny, int spinz) {
        if (!canRotate()) {
            return b;
        }

        IrisBlockVector v = b.clone();

        if (canRotateX()) {
            if (getXAxis().isLocked()) {
                if (Math.abs(getXAxis().getMax()) % 360D == 180D) {
                    v.setZ(-v.getZ());
                    v.setY(-v.getY());
                } else if (getXAxis().getMax() % 360D == 90D || getXAxis().getMax() % 360D == -270D) {
                    double z = v.getZ();
                    v.setZ(v.getY());
                    v.setY(-z);
                } else if (getXAxis().getMax() == -90D || getXAxis().getMax() % 360D == 270D) {
                    double z = v.getZ();
                    v.setZ(-v.getY());
                    v.setY(z);
                } else {
                    v.rotateAroundX(getXRotation(spinx));
                }
            } else {
                v.rotateAroundX(getXRotation(spinx));
            }
        }

        if (canRotateZ()) {
            if (getZAxis().isLocked()) {
                if (Math.abs(getZAxis().getMax()) % 360D == 180D) {
                    v.setY(-v.getY());
                    v.setX(-v.getX());
                } else if (getZAxis().getMax() % 360D == 90D || getZAxis().getMax() % 360D == -270D) {
                    double y = v.getY();
                    v.setY(v.getX());
                    v.setX(-y);
                } else if (getZAxis().getMax() == -90D || getZAxis().getMax() % 360D == 270D) {
                    double y = v.getY();
                    v.setY(-v.getX());
                    v.setX(y);
                } else {
                    v.rotateAroundZ(getZRotation(spinz));
                }
            } else {
                v.rotateAroundZ(getZRotation(spinz));
            }
        }

        if (canRotateY()) {
            if (getYAxis().isLocked()) {
                if (Math.abs(getYAxis().getMax()) % 360D == 180D) {
                    v.setX(-v.getX());
                    v.setZ(-v.getZ());
                } else if (getYAxis().getMax() % 360D == 90D || getYAxis().getMax() % 360D == -270D) {
                    double x = v.getX();
                    v.setX(v.getZ());
                    v.setZ(-x);
                } else if (getYAxis().getMax() == -90D || getYAxis().getMax() % 360D == 270D) {
                    double x = v.getX();
                    v.setX(-v.getZ());
                    v.setZ(x);
                } else {
                    v.rotateAroundY(getYRotation(spiny));
                }
            } else {
                v.rotateAroundY(getYRotation(spiny));
            }
        }

        return v;
    }

    public boolean canRotateX() {
        return enabled && xAxis.isEnabled();
    }

    public boolean canRotateY() {
        return enabled && yAxis.isEnabled();
    }

    public boolean canRotateZ() {
        return enabled && zAxis.isEnabled();
    }

    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    public boolean canRotate() {
        return canRotateX() || canRotateY() || canRotateZ();
    }
}
