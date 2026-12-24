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
import java.util.concurrent.atomic.AtomicReferenceArray;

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
    private static final int QUARTERS = 4;
    /** Takes 45 degrees that went through radians for exactly 45. */
    private static final double ANGLE_PRECISION = 1.0E6D;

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

    @Getter(AccessLevel.NONE)
    @ToString.Exclude
    private final transient AtomicReferenceArray<IrisObjectRotation> quarterTurns = new AtomicReferenceArray<>(QUARTERS);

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

    /**
     * This rotation for an object that only turns by quarters: the angle rolled around y goes to the nearest one, and an
     * axis that could tilt the object by anything else is left out. Itself when it makes no other turns.
     */
    public IrisObjectRotation quarterTurns(int spinY) {
        boolean x = !canRotateX() || xAxis.onlyQuarterTurns();
        boolean z = !canRotateZ() || zAxis.onlyQuarterTurns();
        if (x && z && (!canRotateY() || yAxis.onlyQuarterTurns())) {
            return this;
        }
        int quarter = nearestQuarter(Math.toDegrees(getYRotation(spinY)));
        IrisObjectRotation turned = quarterTurns.get(quarter);
        if (turned == null) {
            turned = of(0, quarter * 90D, 0);
            if (canRotateX() && x) {
                turned.setXAxis(xAxis).setEnabled(true);
            }
            if (canRotateZ() && z) {
                turned.setZAxis(zAxis).setEnabled(true);
            }
            quarterTurns.set(quarter, turned);
        }
        return turned;
    }

    /** How many quarter turns come closest to an angle, halfway counting as the next one. */
    public static int nearestQuarter(double degrees) {
        return (int) Math.floorMod(Math.round(Math.round(degrees * ANGLE_PRECISION) / ANGLE_PRECISION / 90D), (long) QUARTERS);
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
        int x = v.getBlockX();
        int y = v.getBlockY();
        int z = v.getBlockZ();

        if (x == 0 && z == -1) return BlockFace.NORTH;
        if (x == 1 && z == -2) return BlockFace.NORTH_NORTH_EAST;
        if (x == 1 && z == -1) return BlockFace.NORTH_EAST;
        if (x == 2 && z == -1) return BlockFace.EAST_NORTH_EAST;
        if (x == 1 && z == 0) return BlockFace.EAST;
        if (x == 2 && z == 1) return BlockFace.EAST_SOUTH_EAST;
        if (x == 1 && z == 1) return BlockFace.SOUTH_EAST;
        if (x == 1 && z == 2) return BlockFace.SOUTH_SOUTH_EAST;
        if (x == 0 && z == 1) return BlockFace.SOUTH;
        if (x == -1 && z == 2) return BlockFace.SOUTH_SOUTH_WEST;
        if (x == -1 && z == 1) return BlockFace.SOUTH_WEST;
        if (x == -2 && z == 1) return BlockFace.WEST_SOUTH_WEST;
        if (x == -1 && z == 0) return BlockFace.WEST;
        if (x == -2 && z == -1) return BlockFace.WEST_NORTH_WEST;
        if (x == -1 && z == -1) return BlockFace.NORTH_WEST;
        if (x == -1 && z == -2) return BlockFace.NORTH_NORTH_WEST;

        if (y > 0) {
            return BlockFace.UP;
        }

        if (y < 0) {
            return BlockFace.DOWN;
        }

        return BlockFace.SOUTH;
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
        BlockData d = dd;
        try {
            int spinx = (int) (90D * (Math.ceil(Math.abs((spinxx % 360D) / 90D))));
            int spiny = (int) (90D * (Math.ceil(Math.abs((spinyy % 360D) / 90D))));
            int spinz = (int) (90D * (Math.ceil(Math.abs((spinzz % 360D) / 90D))));

            if (!canRotate()) {
                return d;
            }

            if (d instanceof Directional g) {
                BlockFace f = g.getFacing();
                IrisBlockVector bv = new IrisBlockVector(f.getModX(), f.getModY(), f.getModZ());
                bv = rotate(bv.clone(), spinx, spiny, spinz);
                BlockFace t = getFace(bv);

                if (g.getFaces().contains(t)) {
                    g.setFacing(t);
                } else if (!g.getMaterial().isSolid()) {
                    d = null;
                }
            } else if (d instanceof Rotatable g) {
                BlockFace f = g.getRotation();

                IrisBlockVector bv = new IrisBlockVector(f.getModX(), 0, f.getModZ());
                bv = rotate(bv.clone(), spinx, spiny, spinz);
                BlockFace face = getHexFace(bv);

                g.setRotation(face);

            } else if (d instanceof Orientable g) {
                BlockFace f = getFace(g.getAxis());
                IrisBlockVector bv = new IrisBlockVector(f.getModX(), f.getModY(), f.getModZ());
                bv = rotate(bv.clone(), spinx, spiny, spinz);
                Axis a = getAxis(bv);

                if (!a.equals(g.getAxis()) && g.getAxes().contains(a)) {
                    g.setAxis(a);
                }
            } else if (d instanceof MultipleFacing g) {
                List<BlockFace> faces = new KList<>();

                for (BlockFace i : g.getFaces()) {
                    IrisBlockVector bv = new IrisBlockVector(i.getModX(), i.getModY(), i.getModZ());
                    bv = rotate(bv.clone(), spinx, spiny, spinz);
                    BlockFace r = getFace(bv);

                    if (g.getAllowedFaces().contains(r)) {
                        faces.add(r);
                    }
                }

                for (BlockFace i : g.getFaces()) {
                    g.setFace(i, false);
                }

                for (BlockFace i : faces) {
                    g.setFace(i, true);
                }
            } else if (d instanceof Wall wall) {
                KMap<BlockFace, Wall.Height> faces = new KMap<>();

                for (BlockFace i : Faces.WALL_FACES) {
                    Wall.Height h = wall.getHeight(i);
                    IrisBlockVector bv = new IrisBlockVector(i.getModX(), i.getModY(), i.getModZ());
                    bv = rotate(bv.clone(), spinx, spiny, spinz);
                    BlockFace r = getFace(bv);
                    if (Faces.WALL_FACES.contains(r)) {
                        faces.put(r, h);
                    }
                }

                for (BlockFace i : Faces.WALL_FACES) {
                    wall.setHeight(i, faces.getOrDefault(i, Wall.Height.NONE));
                }
            } else if (d instanceof RedstoneWire wire) {
                Map<BlockFace, RedstoneWire.Connection> faces = new HashMap<>();

                Set<BlockFace> allowed = wire.getAllowedFaces();
                for (BlockFace i : allowed) {
                    RedstoneWire.Connection connection = wire.getFace(i);
                    IrisBlockVector bv = new IrisBlockVector(i.getModX(), i.getModY(), i.getModZ());
                    bv = rotate(bv.clone(), spinx, spiny, spinz);
                    BlockFace r = getFace(bv);
                    if (allowed.contains(r))
                        faces.put(r, connection);
                }

                for (BlockFace i : allowed) {
                    wire.setFace(i, faces.getOrDefault(i, RedstoneWire.Connection.NONE));
                }
            }
        } catch (Throwable e) {
            GenerationFailures.skipPlacement(e, "block rotation", String.valueOf(dd), spinxx, spinyy, spinzz, "none");
        }

        return d;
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
