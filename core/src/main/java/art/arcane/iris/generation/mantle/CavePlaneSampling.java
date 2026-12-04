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
 * How a plane pass classifies each height: exactly per column, or adaptively from anchors every {@code step}
 * blocks with {@code thresholdMargin} of slack before an interpolated column is trusted.
 */
record CavePlaneSampling(int step, double thresholdMargin) {
    static final CavePlaneSampling EXACT = new CavePlaneSampling(0, 0D);
    private static final int MINIMUM_ADAPTIVE_STEP = 2;
    private static final double MARGIN_PER_DEEPENED_BLOCK = 0.015D;

    /**
     * Adaptive steps below the deep step are raised to it, and the margin widens with every block the step was
     * raised by, so the coarser anchors are trusted no further than the profile's own step would have been.
     */
    static CavePlaneSampling adaptive(int profileStep, double profileMargin) {
        int requestedStep = Math.max(MINIMUM_ADAPTIVE_STEP, profileStep);
        double requestedMargin = Math.max(0D, profileMargin);
        int step = Math.max(requestedStep, CavePlaneClassifier.DEEP_SAMPLE_STEP);
        if (step <= requestedStep) {
            return new CavePlaneSampling(step, requestedMargin);
        }
        return new CavePlaneSampling(step, requestedMargin + ((step - requestedStep) * MARGIN_PER_DEEPENED_BLOCK));
    }
}
