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

import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.pack.value.IrisPosition;

import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.validation.MissingBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.Accessors;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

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

    public NativeBlockState rotate(NativeBlockState state, int spinx, int spiny, int spinz) {
        if (state == null) {
            return null;
        }
        if (MissingBlockState.isPlaceholder(state)) {
            return state;
        }
        StateRotator rotator = PLATFORM_ROTATOR;
        if (rotator == null) {
            return state;
        }
        return rotator.rotate(this, state, spinx, spiny, spinz);
    }

    /** Computes a state's rotation once per quarter-turn spin and reuses it, including a rotation that removes the block. */
    public NativeBlockState memoizedRotation(NativeBlockState state, int spinx, int spiny, int spinz, Supplier<NativeBlockState> rotation) {
        Object[] rotations = stateRotations.computeIfAbsent(state, (NativeBlockState ignored) -> new Object[SPIN_STEPS * SPIN_STEPS * SPIN_STEPS]);
        int index = (spinStep(spinx) * SPIN_STEPS + spinStep(spiny)) * SPIN_STEPS + spinStep(spinz);
        Object memo = rotations[index];
        if (memo == null) {
            NativeBlockState rotated = rotation.get();
            memo = rotated == null ? ROTATED_AWAY : rotated;
            rotations[index] = memo;
        }
        return memo == ROTATED_AWAY ? null : (NativeBlockState) memo;
    }

    public static int quarterTurnDegrees(int spin) {
        return 90 * spinStep(spin);
    }

    private static int spinStep(int spin) {
        return (int) Math.ceil(Math.abs((spin % 360D) / 90D));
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
