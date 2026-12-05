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

package art.arcane.iris.studio.map;

import java.awt.image.BufferedImage;

/** Sizes each render pass of the noise explorer from how fast the last frame sampled, so passes finish near a target time. */
final class NoiseSampleBudget {
    private static final long COARSE_SAMPLE_BUDGET = 4_096L;
    private static final double REFINEMENT_TARGET_MILLIS = 250D;
    private static final double PALETTE_REFINEMENT_TARGET_MILLIS = 2_000D;
    private static final double INTERACTIVE_FRAME_TARGET_MILLIS = 33D;

    private final double refinementTargetMillis;

    private NoiseSampleBudget(double refinementTargetMillis) {
        this.refinementTargetMillis = refinementTargetMillis;
    }

    static NoiseSampleBudget forNoise() {
        return new NoiseSampleBudget(REFINEMENT_TARGET_MILLIS);
    }

    // Blocks and their textures are slower to sample, so palettes get longer refinement passes than plain noise.
    static NoiseSampleBudget forPalettes() {
        return new NoiseSampleBudget(PALETTE_REFINEMENT_TARGET_MILLIS);
    }

    // The last frame's speed predicts this one, so cheap views draw sharp straight away instead of starting blocky. It
    // outlives a switch to another source, which samples about as fast.
    long interactive(NoiseRenderCoordinator.Result lastTimedFrame, int width, int renderHeight) {
        if (lastTimedFrame == null) {
            return COARSE_SAMPLE_BUDGET;
        }
        return timed(lastTimedFrame, INTERACTIVE_FRAME_TARGET_MILLIS, width, renderHeight);
    }

    long refined(NoiseRenderCoordinator.Result currentResult, int width, int renderHeight) {
        return timed(currentResult, refinementTargetMillis, width, renderHeight);
    }

    private static long timed(NoiseRenderCoordinator.Result lastResult, double targetMilliseconds, int width, int renderHeight) {
        BufferedImage lastImage = lastResult.image();
        long renderedPixels = (long) lastImage.getWidth() * lastImage.getHeight();
        if (lastResult.milliseconds() <= 0D) {
            return maximum(width, renderHeight);
        }
        return NoiseRenderCoordinator.timeBoundSampleBudget(
                renderedPixels,
                lastResult.milliseconds(),
                targetMilliseconds,
                COARSE_SAMPLE_BUDGET,
                maximum(width, renderHeight)
        );
    }

    private static long maximum(int width, int renderHeight) {
        return Math.max(COARSE_SAMPLE_BUDGET, (long) width * renderHeight);
    }
}
