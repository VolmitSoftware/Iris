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

import art.arcane.volmlib.util.function.NoiseProvider;

import java.util.List;

/** One entry of the noise explorer's source list, and the factory that loads its sampler. */
record NoiseSource(String id, String text, String rawName, NoiseCategory category, boolean usesSeed, Factory factory) {
    private static final String PALETTE_SEPARATOR = " · ";

    static NoiseSource findById(String id, List<NoiseSource> sources) {
        for (NoiseSource source : sources) {
            if (source.id().equals(id)) {
                return source;
            }
        }
        return null;
    }

    static NoiseSource firstPaletteOf(String biomeKey, List<NoiseSource> sources) {
        return sources.stream().filter(source -> BiomePalette.belongsTo(source.id(), biomeKey)).findFirst().orElse(null);
    }

    BiomePalette palette() {
        return BiomePalette.fromId(id);
    }

    boolean isPalette() {
        return category == NoiseCategory.PACK_PALETTES;
    }

    String title() {
        return isPalette() ? rawName + PALETTE_SEPARATOR + palette().lowercaseLabel() : text;
    }

    String selectionLabel() {
        return isPalette() ? rawName : text;
    }

    @FunctionalInterface
    interface Factory {
        Loaded create(long seed, int paletteDepth);
    }

    /**
     * @param blockRange the heights in blocks the noise spans, or null when its values aren't heights
     */
    record Loaded(NoiseProvider sampler, PaletteLayerPreview palettePreview, BlockRange blockRange) {
        static Loaded of(NoiseProvider sampler) {
            return new Loaded(sampler, null, null);
        }
    }

    record BlockRange(double lowest, double highest) {
    }
}
