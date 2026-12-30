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
    public static final double MIN_LAND_BEND = 0D;
    public static final double MAX_LAND_BEND = 1D;
    public static final int MIN_LAND_BORDER = 16;
    public static final int MAX_LAND_BORDER = 512;
    public static final double MIN_STRUCTURE_FREQUENCY = 0.01D;
    public static final double MAX_STRUCTURE_FREQUENCY = 16D;
    public static final int MAX_STRUCTURE_Y_BAND = 4064;
    /** The whole height that a world can have, because FLOATING counts from its bottom. */
    public static final int MAX_OBJECT_Y_OFFSET = 4064;

    public static final int MIN_STRUCTURE_SIZE_CHUNKS = 1;
    public static final int MAX_STRUCTURE_SIZE_CHUNKS = 32;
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
    public static final int MAX_PROCEDURAL_WARPS = 8;
    public static final int MAX_PROCEDURAL_SHIFT = 32;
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
    public static final int MIN_PROCEDURAL_DECORATION_COUNT = 0;
    public static final int MAX_PROCEDURAL_DECORATION_COUNT = 4096;
    public static final int SIGN_LINES = 4;
    public static final int MIN_PROCEDURAL_COLONY_TAPER = 1;
    public static final int MAX_PROCEDURAL_COLONY_TAPER = 8;
    public static final int MAX_PROCEDURAL_COLONY_POINTS = 2_000;
    public static final int MAX_PROCEDURAL_COLONY_NODES = 8_192;
    public static final int MIN_PROCEDURAL_HAND_SIZE = 2;
    public static final int MAX_PROCEDURAL_HAND_SIZE = 128;
    public static final int MAX_PROCEDURAL_HAND_FINGERS = 8;
    public static final int MAX_PROCEDURAL_HAND_ELBOWS = 6;
    /** How often as long, wide or thick as usual a piece of a hand gets. */
    public static final int MAX_PROCEDURAL_HAND_SCALE = 4;
    /** How many hands long an arm gets. */
    public static final int MAX_PROCEDURAL_HAND_ARM = 8;
    public static final double MAX_PROCEDURAL_HAND_CURL = 1.5;
    public static final int MAX_PROCEDURAL_HAND_CLAWS = 4;
    public static final int MAX_PROCEDURAL_FIELD_STRETCH = 8;
    public static final int MAX_PROCEDURAL_FIELD_FACETS = 24;
    public static final int MAX_PROCEDURAL_FIELD_CRACKS = 12;
    public static final int MAX_PROCEDURAL_OBJECT_DEPTH = 4;
    public static final double MIN_PROCEDURAL_RADIUS = 0.5;
    /** How many times its radius a shape may be wide somewhere. */
    public static final int MAX_PROCEDURAL_PROFILE = 2;
    public static final int MAX_PROCEDURAL_COLONY_DROOP = 2;
    public static final int MIN_PROCEDURAL_FACING = -360;
    public static final int MAX_PROCEDURAL_FACING = 360;
    public static final int MIN_PROCEDURAL_PITCH = -90;
    public static final int MAX_PROCEDURAL_PITCH = 90;
    public static final int MIN_PROCEDURAL_DECAY = 0;
    public static final int MAX_PROCEDURAL_DECAY = 1;
    public static final int MIN_PROCEDURAL_RUBBLE = 0;
    public static final int MAX_PROCEDURAL_RUBBLE = 1;

    public static final int MIN_LAYOUT_DECAY = 0;
    public static final int MAX_LAYOUT_DECAY = 1;
    public static final int MIN_LAYOUT_APART = 0;
    public static final int MAX_LAYOUT_APART = 512;
    public static final int MIN_LAYOUT_SINK = 0;
    public static final int MAX_LAYOUT_SINK = 16;
    public static final int MIN_LAYOUT_CLEARANCE = 0;
    public static final int MAX_LAYOUT_CLEARANCE = 64;
    public static final int MAX_LAYOUT_COPIES = 256;
    public static final int MIN_DOOR_SIZE = 1;
    public static final int MAX_DOOR_SIZE = 32;
    public static final int MIN_FENCE_HEIGHT = 1;
    public static final int MAX_FENCE_HEIGHT = 8;
    public static final int MIN_FENCE_POST_SPACING = 2;
    public static final int MAX_FENCE_POST_SPACING = 32;
    public static final int MIN_FENCE_GATE = 0;
    public static final int MAX_FENCE_GATE = 16;
    public static final int MIN_SITE_OBJECTS = 1;
    public static final int MAX_SITE_OBJECTS = 256;
    public static final int MIN_SITE_RADIUS = 2;
    public static final int MAX_SITE_RADIUS = 256;
    public static final int MIN_SITE_RINGS = 1;
    public static final int MAX_SITE_RINGS = 8;
    public static final int MIN_SITE_SPACING = 0;
    public static final int MAX_SITE_SPACING = 64;
    public static final int MIN_SITE_STRAY = 0;
    public static final int MAX_SITE_STRAY = 16;
    public static final int MIN_SITE_GAPS = 0;
    public static final double MAX_SITE_GAPS = 0.95D;
    public static final int MIN_SITE_PATH_WIDTH = 1;
    public static final int MAX_SITE_PATH_WIDTH = 15;
    public static final int MIN_SITE_SLOPE = 0;
    public static final int MAX_SITE_SLOPE = 4;
    public static final int MIN_SITE_CUT = 1;
    public static final int MAX_SITE_CUT = 32;
    public static final int MIN_SITE_SHORE = -32;
    public static final int MAX_SITE_SHORE = 32;
    public static final int MIN_SITE_TERRACES = 1;
    public static final int MAX_SITE_TERRACES = 6;
    public static final int MIN_DUNGEON_ROOMS = 2;
    public static final int MAX_DUNGEON_ROOMS = 64;
    public static final int MIN_DUNGEON_LEVELS = 1;
    public static final int MAX_DUNGEON_LEVELS = 6;
    public static final int MIN_DUNGEON_ROOM_SIZE = 5;
    public static final int MAX_DUNGEON_ROOM_SIZE = 48;
    public static final int MIN_DUNGEON_ROOM_HEIGHT = 3;
    public static final int MAX_DUNGEON_ROOM_HEIGHT = 24;
    public static final int MIN_DUNGEON_PILLARS = 0;
    public static final int MAX_DUNGEON_PILLARS = 16;
    public static final int MIN_DUNGEON_DAIS = 0;
    public static final int MAX_DUNGEON_DAIS = 3;
    public static final int MIN_DUNGEON_BASIN_DEPTH = 1;
    public static final int MAX_DUNGEON_BASIN_DEPTH = 16;
    public static final int MIN_DUNGEON_BASIN_EDGE = 1;
    public static final int MAX_DUNGEON_BASIN_EDGE = 4;
    public static final int MIN_DUNGEON_CORRIDOR_WIDTH = 1;
    public static final int MAX_DUNGEON_CORRIDOR_WIDTH = 7;
    public static final int MIN_DUNGEON_CORRIDOR_HEIGHT = 3;
    public static final int MAX_DUNGEON_CORRIDOR_HEIGHT = 9;
    public static final int MIN_DUNGEON_SUPPORTS = 0;
    public static final int MAX_DUNGEON_SUPPORTS = 32;
    public static final int MIN_DUNGEON_SPACING = 4;
    public static final int MAX_DUNGEON_SPACING = 48;
    public static final int MIN_DUNGEON_DEPTH = 8;
    public static final int MAX_DUNGEON_DEPTH = 64;
    public static final int MIN_DUNGEON_COVER = 3;
    public static final int MAX_DUNGEON_COVER = 32;
    public static final int MIN_DUNGEON_CAVE_REACH = 0;
    public static final int MAX_DUNGEON_CAVE_REACH = 48;
    public static final int MIN_DUNGEON_CONTENT_COUNT = 0;
    public static final int MAX_DUNGEON_CONTENT_COUNT = 64;
    public static final int MIN_ASSEMBLY_PIECES = 1;
    public static final int MAX_ASSEMBLY_PIECES = 256;
    public static final int MIN_ASSEMBLY_DEPTH = 4;
    public static final int MAX_ASSEMBLY_DEPTH = 64;
    public static final int MIN_ASSEMBLY_COVER = 1;
    public static final int MAX_ASSEMBLY_COVER = 32;
    public static final int MIN_OPEN_CORNERS = 0;
    public static final int MAX_OPEN_CORNERS = 4;
    public static final int MIN_TOWN_BUILDINGS = 1;
    public static final int MAX_TOWN_BUILDINGS = 200;
    public static final int MIN_TOWN_ROADS = 1;
    public static final int MAX_TOWN_ROADS = 6;
    public static final int MIN_TOWN_SQUARE = 0;
    public static final int MAX_TOWN_SQUARE = 48;
    public static final int MIN_TOWN_SPACING = 0;
    public static final int MAX_TOWN_SPACING = 32;
    public static final int MIN_TOWN_SETBACK = 1;
    public static final int MAX_TOWN_SETBACK = 12;
    public static final int MIN_TOWN_ROAD_WIDTH = 1;
    public static final int MAX_TOWN_ROAD_WIDTH = 11;
    public static final int MIN_TOWN_FIELDS = 0;
    public static final int MAX_TOWN_FIELDS = 64;
    public static final int MIN_TOWN_FIELD_SIZE = 3;
    public static final int MAX_TOWN_FIELD_SIZE = 48;
    public static final int MIN_TOWN_FIELD_SPACING = 1;
    public static final int MAX_TOWN_FIELD_SPACING = 32;
    public static final int MIN_TOWN_FURNITURE_SPACING = 2;
    public static final int MAX_TOWN_FURNITURE_SPACING = 64;
    public static final int MIN_WALL_HEIGHT = 3;
    public static final int MAX_WALL_HEIGHT = 32;
    public static final int MIN_WALL_THICKNESS = 1;
    public static final int MAX_WALL_THICKNESS = 9;
    public static final int MIN_WALL_TOWER_WIDTH = 3;
    public static final int MAX_WALL_TOWER_WIDTH = 21;
    public static final int MIN_WALL_TOWER_RISE = 0;
    public static final int MAX_WALL_TOWER_RISE = 24;
    public static final int MIN_WALL_TOWER_SPACING = 8;
    public static final int MAX_WALL_TOWER_SPACING = 128;
    public static final int MIN_WALL_GATE_WIDTH = 1;
    public static final int MAX_WALL_GATE_WIDTH = 9;
    public static final int MIN_MOAT_WIDTH = 2;
    public static final int MAX_MOAT_WIDTH = 16;
    public static final int MIN_MOAT_DEPTH = 1;
    public static final int MAX_MOAT_DEPTH = 12;
    public static final int MIN_COMPOUND_BUILDINGS = 0;
    public static final int MAX_COMPOUND_BUILDINGS = 64;
    public static final int MIN_COMPOUND_SPACING = 0;
    public static final int MAX_COMPOUND_SPACING = 16;
    public static final int MIN_COMPOUND_SLOPE = 0;
    public static final int MAX_COMPOUND_SLOPE = 2;
    public static final int MIN_COMPOUND_ROAD = 0;
    public static final int MAX_COMPOUND_ROAD = 96;
    public static final int MIN_CLOISTER_GARDEN = 5;
    public static final int MAX_CLOISTER_GARDEN = 41;
    public static final int MIN_CLOISTER_WALK = 2;
    public static final int MAX_CLOISTER_WALK = 5;

    public static final int MIN_BUILDING_SIZE = 5;
    public static final int MAX_BUILDING_SIZE = 64;
    /** Blocks across, deep and high. */
    public static final int MAX_DRAWING_SIZE = 128;
    public static final int MIN_STOREYS = 1;
    public static final int MAX_STOREYS = 12;
    public static final int MIN_STOREY_HEIGHT = 4;
    public static final int MAX_STOREY_HEIGHT = 9;
    public static final int MAX_FLOOR_RAISE = 3;
    public static final int MAX_DOOR_WIDTH = 3;
    public static final int MAX_BAY = 9;
    public static final int MAX_BUILDING_TAPER = 1;
    /** Blocks a floor stands off the one below. */
    public static final int MAX_LEAN = 3;
    public static final int MAX_SWAY = 2;
    public static final int MAX_SWELL = 2;
    public static final int MAX_FOOT = 4;
    public static final int MAX_SKIRT = 3;
    public static final int MAX_CHIMNEY_WIDTH = 3;
    public static final int MAX_CHIMNEY_RISE = 12;
    public static final int MAX_BUILDING_ROOMS = 256;
    /** Blocks of floor. */
    public static final int MIN_ROOM_SIZE = 6;
    public static final int MAX_ROOM_SIZE = MAX_BUILDING_SIZE * MAX_BUILDING_SIZE;
    public static final int MIN_PILLAR_SPACING = 2;
    public static final double MIN_ROOF_PITCH = 0.25;
    public static final double MAX_ROOF_PITCH = 4;
    public static final int MAX_ROOF_OVERHANG = 3;
    public static final int MAX_ROOF_BEND = 12;
    public static final int MAX_ROOF_TILT = 8;
    public static final int MAX_ROOF_BULGE = 6;
    public static final int MAX_ROOF_SWEEP = 4;
    public static final int MAX_ROOF_SAG = 4;
    public static final int MAX_ROOF_RIBS = 24;
    public static final double MAX_ROOF_TWIST = 2;
    public static final int MAX_ROOF_TURRETS = 4;
    public static final int MAX_FINIAL_HEIGHT = 8;
    public static final int MAX_SPIRAL_STEPS = 6;

    private PackLimits() {
    }
}
