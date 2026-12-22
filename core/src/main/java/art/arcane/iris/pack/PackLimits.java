/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

package art.arcane.iris.pack;

/**
 * The numbers pack validation compares against that belong to no single pack type.
 */
public final class PackLimits {
    public static final int DEFAULT_MIN_Y = -64;
    public static final int DEFAULT_MAX_Y = 320;
    public static final double DEFAULT_RANGE_MIN = 16D;
    public static final double DEFAULT_RANGE_MAX = 32D;
    public static final double DEFAULT_LOGICAL_HEIGHT = 256D;
    public static final double MIN_WORLD_BOUNDARY_SIZE = 1D;
    public static final int MIN_STACK_DIMENSIONS = 2;
    public static final int MIN_STACK_SPACER = 0;
    public static final int MAX_STACK_SPACER = 256;
    public static final int MIN_STACK_BLEND_AMPLITUDE = 0;
    public static final int MAX_STACK_BLEND_AMPLITUDE = 256;
    public static final double MIN_STRUCTURE_FREQUENCY = 0.01D;
    public static final double MAX_STRUCTURE_FREQUENCY = 16D;
    public static final int MAX_STRUCTURE_Y_BAND = 4064;

    public static final int MIN_STRUCTURE_SPACING = 1;
    public static final int MAX_STRUCTURE_SPACING = 4096;
    public static final int MIN_STRUCTURE_SEPARATION = 0;
    public static final double MIN_STRUCTURE_DENSITY = 0D;
    public static final double MAX_STRUCTURE_DENSITY = 1D;
    public static final int MIN_NATIVE_STRUCTURE_WEIGHT = 1;
    public static final int DEFAULT_STRUCTURE_SPACING = 32;
    public static final int DEFAULT_STRUCTURE_SEPARATION = 8;
    public static final int DEFAULT_STRUCTURE_MIN_HEIGHT = -2032;
    public static final int DEFAULT_STRUCTURE_MAX_HEIGHT = 2032;
    public static final int MIN_RING_COUNT = 1;
    public static final int MIN_RING_DISTANCE = 1;
    public static final int MIN_RING_SPREAD = 1;
    public static final int DEFAULT_RING_COUNT = 128;
    public static final int DEFAULT_RING_DISTANCE = 32;
    public static final int DEFAULT_RING_SPREAD = 3;
    public static final int MIN_STILT_DEPTH = 1;
    public static final int MAX_STILT_DEPTH = 4064;
    public static final int MIN_STILT_SPACING = 1;
    public static final int MAX_STILT_SPACING = 64;
    public static final int MIN_JIGSAW_DEPTH = 0;
    public static final int MAX_JIGSAW_DEPTH = 20;
    public static final int MIN_JIGSAW_DISTANCE = 1;
    public static final int MAX_JIGSAW_HORIZONTAL_DISTANCE = 128;
    public static final int MAX_JIGSAW_VERTICAL_DISTANCE = 4064;
    public static final int MIN_JIGSAW_DIMENSION_PADDING = 0;
    public static final int MIN_TERRAIN_PADDING = 0;
    public static final int MAX_TERRAIN_PADDING = 128;
    public static final int MAX_TERRAIN_FLOOR_PADDING = 64;
    public static final double MIN_TERRAIN_EROSION_STRENGTH = 0D;
    public static final double MAX_TERRAIN_EROSION_STRENGTH = 1D;
    public static final double MIN_TERRAIN_EROSION_FREQUENCY = 0.001D;
    public static final double MAX_TERRAIN_EROSION_FREQUENCY = 1D;
    public static final double MIN_TERRAIN_LOBE_FREQUENCY = 0D;
    public static final double MAX_TERRAIN_LOBE_FREQUENCY = 1D;
    public static final double MIN_TERRAIN_LOBE_STRENGTH = 0D;
    public static final double MAX_TERRAIN_LOBE_STRENGTH = 1D;

    public static final int MIN_SURFACE_SUPPORT_BUFFER = 0;
    public static final int MAX_SURFACE_SUPPORT_BUFFER = 16;
    public static final int MIN_SURFACE_SUPPORT_DEPTH = 1;
    public static final int MAX_SURFACE_SUPPORT_DEPTH = 16;

    public static final int MIN_PROCEDURAL_VARIANTS = 1;
    public static final int MAX_PROCEDURAL_VARIANTS = 64;
    public static final int MIN_PROCEDURAL_SINK = 0;
    public static final int MAX_PROCEDURAL_SINK = 1;
    public static final int MIN_PROCEDURAL_DENSITY = 0;
    public static final int MAX_PROCEDURAL_DENSITY = 1;
    public static final int MIN_PROCEDURAL_ROOT_EXTENSION = 0;
    public static final int MAX_PROCEDURAL_ROOT_EXTENSION = 16;
    public static final int MAX_PROCEDURAL_PART_DEPTH = 24;
    // Enough for any sensible object. A typo asking for more is refused instead of baking for minutes.
    public static final int MAX_PROCEDURAL_PARTS = 16_384;
    public static final int MAX_PROCEDURAL_COPIES = 256;
    public static final int MAX_PROCEDURAL_BLOCKS = 1_499_999;
    public static final int MAX_PROCEDURAL_SAMPLES = 32_000_000;
    public static final int MAX_PROCEDURAL_STEM_LENGTH = 256;
    public static final int MAX_PROCEDURAL_BLOB_RADIUS = 96;
    public static final int MAX_PROCEDURAL_REACH = 256;
    public static final int MAX_PROCEDURAL_GROUND_RADIUS = 64;

    private PackLimits() {
    }
}
