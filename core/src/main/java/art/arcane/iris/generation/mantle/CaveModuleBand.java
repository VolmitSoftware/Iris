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

package art.arcane.iris.generation.mantle;

/**
 * The modules whose vertical range contains one height, with suffix sums of their smallest and largest possible
 * contributions so a classification can stop once the remaining modules cannot change its outcome.
 */
final class CaveModuleBand {
    CaveFieldModuleState[] modules = new CaveFieldModuleState[0];
    double[] remainingMin = new double[0];
    double[] remainingMax = new double[0];
    int count;
    private int selectedY = Integer.MIN_VALUE;

    int select(CaveFieldModuleState[] configured, int y) {
        int configuredCount = configured.length;
        if (configuredCount == 0) {
            return 0;
        }

        // The selection is a pure function of y and the carver's fixed module list, so it only changes when y does.
        if (selectedY == y) {
            return count;
        }

        if (modules.length < configuredCount) {
            modules = new CaveFieldModuleState[configuredCount];
        }

        int active = 0;
        for (CaveFieldModuleState module : configured) {
            if (y >= module.minY && y <= module.maxY) {
                modules[active++] = module;
            }
        }

        prepareRemainingContributions(active);
        selectedY = y;
        count = active;
        return active;
    }

    private void prepareRemainingContributions(int active) {
        if (remainingMin.length < active + 1) {
            remainingMin = new double[active + 1];
            remainingMax = new double[active + 1];
        }

        remainingMin[active] = 0D;
        remainingMax[active] = 0D;
        for (int index = active - 1; index >= 0; index--) {
            CaveFieldModuleState module = modules[index];
            remainingMin[index] = remainingMin[index + 1] + module.minContribution;
            remainingMax[index] = remainingMax[index + 1] + module.maxContribution;
        }
    }
}
