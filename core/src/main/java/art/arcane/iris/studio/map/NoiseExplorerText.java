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

import java.util.Locale;

/** The noise explorer's number and message formatting for its status bar and legend. */
final class NoiseExplorerText {
    private static final String UNAVAILABLE = "n/a";
    private static final String NO_SOURCE = "No source";
    private static final String PART_SEPARATOR = " · ";
    private static final int FULL_DETAIL_STEP = 1;
    private static final int NOT_SAMPLED_STEP = 0;

    private NoiseExplorerText() {
    }

    static String formatScale(double blocksPerPixel) {
        if (blocksPerPixel >= 1D) {
            return String.format(Locale.ROOT, "%.2f", blocksPerPixel);
        }
        return "1/" + String.format(Locale.ROOT, "%.0f", 1D / blocksPerPixel);
    }

    static String formatNumber(double value) {
        if (!Double.isFinite(value)) {
            return UNAVAILABLE;
        }
        return String.format(Locale.ROOT, "%.4f", value);
    }

    static String readableError(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) {
            return error.getClass().getSimpleName();
        }
        return message;
    }

    static String flatSummary(NoiseSource source, long seed, boolean sourceLoading, boolean rendering,
                              NoiseRenderCoordinator.Result result) {
        String sourceName = sourceName(source);
        if (sourceLoading) {
            return sourceName + PART_SEPARATOR + "loading";
        }
        if (result == null) {
            return rendering ? sourceName + PART_SEPARATOR + "rendering" : sourceName;
        }
        int sampleStep = result.request().sampleStep();
        String quality = sampleStep == FULL_DETAIL_STEP ? "full detail" : "1 sample per " + sampleStep + " px";
        return sourceName + seedText(source, seed) + PART_SEPARATOR + quality + PART_SEPARATOR
                + String.format(Locale.ROOT, "%.0f ms", result.milliseconds());
    }

    static String terrainSummary(NoiseSource source, long seed, boolean sourceLoading, int detailStep) {
        String sourceName = sourceName(source);
        if (sourceLoading) {
            return sourceName + PART_SEPARATOR + "loading";
        }
        if (detailStep == NOT_SAMPLED_STEP) {
            return sourceName + PART_SEPARATOR + "sampling";
        }
        String detail = detailStep == FULL_DETAIL_STEP ? "full detail" : "1 column per " + detailStep + " blocks";
        return sourceName + seedText(source, seed) + PART_SEPARATOR + detail;
    }

    static String terrainActivity(int pendingTiles) {
        return pendingTiles == 0 ? "" : "Sampling " + pendingTiles + (pendingTiles == 1 ? " tile" : " tiles");
    }

    static String flatPointerDetail(NoiseRenderCoordinator.Result result, PaletteLayerPreview preview,
                                    double worldX, double worldZ) {
        if (result == null) {
            return "";
        }
        if (preview != null) {
            return describePaletteAt(preview, worldX, worldZ);
        }
        long clipped = result.underflow() + result.overflow();
        return "range " + formatNumber(result.minimum()) + " to " + formatNumber(result.maximum())
                + "   clipped " + clipped + "   invalid " + result.invalid();
    }

    private static String sourceName(NoiseSource source) {
        return source == null ? NO_SOURCE : source.title();
    }

    private static String seedText(NoiseSource source, long seed) {
        return source != null && source.usesSeed() ? " · seed " + seed : "";
    }

    private static String describePaletteAt(PaletteLayerPreview preview, double worldX, double worldZ) {
        double noise = preview.sample(worldX, worldZ);
        if (Double.isNaN(noise)) {
            return preview.palette().kind() == BiomePalette.Kind.DECORATOR
                    ? "The decorator places nothing here"
                    : "The layer doesn't reach this depth here";
        }
        return preview.entryForNoise(noise).block() + "   noise " + formatNumber(noise);
    }
}
