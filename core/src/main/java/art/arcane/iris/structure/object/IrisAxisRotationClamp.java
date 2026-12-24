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

import art.arcane.iris.pack.schema.annotation.DependsOn;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.util.math.M;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Snippet("axis-rotation")
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@Description("Represents a rotation axis with intervals and maxes. The x and z axis values are defaulted to disabled. The Y axis defaults to on, rotating by 90 degree increments.")
@Data
public class IrisAxisRotationClamp {
    @Description("Should this axis be rotated at all?")
    private boolean enabled = false;

    private transient boolean forceLock = false;

    @Required
    @DependsOn({"max"})
    @MinNumber(-360)
    @MaxNumber(360)
    @Description("The minimum angle (from) or set this and max to zero for any angle degrees. Set both to the same non-zero value to force it to that angle only")
    private double min = 0;

    @Required
    @DependsOn({"min"})
    @MinNumber(-360)
    @MaxNumber(360)
    @Description("The maximum angle (to) or set this and min to zero for any angle degrees. Set both to the same non-zero value to force it to that angle only")
    private double max = 0;

    @Required
    @DependsOn({"min", "max"})
    @MinNumber(0)
    @MaxNumber(360)
    @Description("Iris spins the axis but not freely. For example an interval of 90 would mean 4 possible angles (right angles) degrees. \nA zero interval resolves to a one-degree rotation step. Unlimited rotation also resolves positive intervals below 1 to one degree.\n\nNote that a lot of structures can have issues with non 90 degree intervals because the minecraft block resolution is so low.")
    private double interval = 0;

    public void minMax(double fd) {
        min = fd;
        max = fd;
        forceLock = true;
    }

    public boolean isUnlimited() {
        return min == max && min == 0;
    }

    public boolean isLocked() {
        return min == max && !isUnlimited();
    }

    /** Whether every angle this axis can roll is a multiple of 90. */
    public boolean onlyQuarterTurns() {
        if (forceLock || isLocked()) {
            return isQuarter(max);
        }
        return interval >= 1 && isQuarter(interval) && (isUnlimited() || isQuarter(min) && isQuarter(max));
    }

    private static boolean isQuarter(double degrees) {
        return degrees % 90D == 0;
    }

    public double getRadians(int rng) {
        if (forceLock) {
            return Math.toRadians(max);
        }

        if (isUnlimited()) {
            double resolvedInterval = interval < 1 ? 1 : interval;
            return Math.toRadians((resolvedInterval * (Math.ceil(Math.abs((rng % 360D) / resolvedInterval)))) % 360D);
        }

        if (min == max && min != 0) {
            return Math.toRadians(max);
        }

        double resolvedInterval = interval <= 0 ? 1 : interval;
        return Math.toRadians(M.clip((resolvedInterval * (Math.ceil(Math.abs((rng % 360D) / resolvedInterval)))) % 360D, Math.min(min, max), Math.max(min, max)));
    }
}
