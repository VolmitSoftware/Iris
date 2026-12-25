package art.arcane.iris.pack.datapack.export.ir;

/**
 * Something that a world from a datapack does differently, with one sentence about it for the reader of an export.
 */
public enum ExportLimit {
    IMAGE_MAP(ExportTopic.TERRAIN, "Image maps are left out, so the land follows its noise alone"),
    DIMENSION_HEIGHT(ExportTopic.WORLD, "The world height changes to one that Minecraft can have"),
    NOISE_STYLE(ExportTopic.TERRAIN, "Some noise styles lose part of their shape"),
    LAVA_HEIGHT(ExportTopic.CAVES, "Caves hold no lava"),
    BIOME_VARIANT(ExportTopic.BIOMES, "Biomes keep their first variant only"),
    SHORE_WIDTH(ExportTopic.BIOMES, "Shores follow the height of the land, without a minimum width"),
    VANILLA_BIOME_DATA(ExportTopic.BIOMES, "Biomes have no music, ambience, mob spawns or structure tags of their Minecraft biome"),
    FLOATING_ISLAND(ExportTopic.TERRAIN, "Floating islands are simpler"),
    BLOCK_STATE(ExportTopic.SURFACE, "Blocks that Minecraft does not have in this version are replaced or left out, and unknown states are reset"),
    LAYER_THICKNESS(ExportTopic.SURFACE, "The layers of a biome get thicker and thinner together"),
    SLOPE(ExportTopic.SURFACE, "Slopes are measured from the nearest blocks"),
    SEA_LAYER(ExportTopic.SURFACE, "Sea layers are left out"),
    WALL_PALETTE(ExportTopic.CAVES, "Cave walls keep their most common blocks"),
    DECORATOR_STYLE(ExportTopic.DECORATION, "Plant patches cover as much ground in other shapes"),
    CAVE_DECORATOR(ExportTopic.DECORATION, "Plants on cave ceilings are placed by an estimate, and plants on cave walls are left out"),
    SCALE_STACK(ExportTopic.DECORATION, "Stacked plants do not grow to the height of their cave"),
    DEPOSIT_SCOPE(ExportTopic.DECORATION, "Deposits above ground also appear in overhangs and floating land"),
    DEPOSIT_SIZE(ExportTopic.DECORATION, "Large deposits are smaller"),
    TILE_ENTITY(ExportTopic.OBJECTS, "Some blocks lose what they hold"),
    OBJECT_PLACEMENT(ExportTopic.OBJECTS, "Objects with a chance style or a separation are left out"),
    OBJECT_VARIANT(ExportTopic.OBJECTS, "Turned, scaled and generated objects have a fixed number of shapes"),
    WIDE_OBJECT(ExportTopic.OBJECTS, "Wide objects appear once in a chunk at most"),
    OBJECT_VACUUM(ExportTopic.OBJECTS, "The land is not shaped around objects"),
    OBJECT_GROUND_FILTER(ExportTopic.OBJECTS, "Ground filters check one column, and Minecraft blocks only"),
    STRUCTURE_AVOIDANCE(ExportTopic.OBJECTS, "Objects can stand in Minecraft structures"),
    CUSTOM_ENTITY(ExportTopic.OBJECTS, "Markers and spawners of objects are left out, apart from the first mobs of a building"),
    CUSTOM_BLOCK(ExportTopic.OBJECTS, "Blocks of plugins and mods are replaced or left out"),
    LOOT_RARITY(ExportTopic.LOOT, "The rarity of loot becomes a weight"),
    CUSTOM_ITEM(ExportTopic.LOOT, "Items of plugins and mods are left out"),
    OBJECT_CONTENTS(ExportTopic.OBJECTS, "Some containers stay empty"),
    RIVER_DRAINAGE(ExportTopic.RIVERS, "Rivers cross instead of joining, and their width follows the height of the land"),
    ELEVATED_WATER(ExportTopic.WATER, "Water reaches sea level only: higher valleys are dry, and there are no ponds, lakes or waterfalls"),
    RIVER_FLUID(ExportTopic.RIVERS, "Rivers hold the fluid of the dimension, without seams"),
    RIVER_POLICY(ExportTopic.RIVERS, "Rivers are as common in every region and biome"),
    RIVER_CLIMATE(ExportTopic.RIVERS, "Rivers start in dry zones too"),
    RIVER_SHORE_BIOME(ExportTopic.RIVERS, "Riverbanks keep the biome around them"),
    RIVER_DECORATOR(ExportTopic.RIVERS, "Rivers have no water plants"),
    SEA_INLET(ExportTopic.WATER, "Low coasts have no sea inlets"),
    GROTTO(ExportTopic.WATER, "Tall coasts have no sea caves"),
    SINKING_RIVER(ExportTopic.WATER, "Rivers do not sink into the ground"),
    CAVE_POOL(ExportTopic.WATER, "Caves have no pools"),
    CAVE_SHAPES(ExportTopic.CAVES, "Tunnels and caverns are left out, noise caves stay"),
    CAVE_BIOME(ExportTopic.CAVES, "Caves have the biome above them instead of one of their own"),
    CAVE_NOISE(ExportTopic.CAVES, "Noise caves of a surface biome or a single region are left out"),
    STRUCTURE_ADJUSTMENT(ExportTopic.STRUCTURES, "Some changes to Minecraft structures are left out"),
    STRUCTURE_PLACEMENT(ExportTopic.STRUCTURES, "Structures are placed by the rules of Minecraft"),
    VANILLA_STRUCTURE_DATA(ExportTopic.STRUCTURES, "Structures that Minecraft does not have in this version are left out"),
    LAYOUT_STRUCTURE(ExportTopic.STRUCTURES, "Each structure has a few fixed sites that repeat across the world"),
    TRIMMED_CONTENT(ExportTopic.EXPORT, "Content that nothing in the world uses is left out"),
    DEEP_CAVE_LAYERS(ExportTopic.CAVES, "Deep caves have no floor or ceiling layers"),
    GENERATION_COST(ExportTopic.EXPORT, "Minecraft needs long for a part of the world"),
    SUBTERRAIN_BIOME(ExportTopic.CAVES, "Underground rooms keep the biome around them"),
    SUBTERRAIN_VARIANT(ExportTopic.CAVES, "Each underground room has a few fixed shapes"),
    SUBTERRAIN_TERRAIN(ExportTopic.CAVES, "Caves and water that cross an underground room stay open"),
    SUBTERRAIN_BOUNDS(ExportTopic.CAVES, "Underground rooms end 128 blocks from their center");

    private final ExportTopic topic;
    private final String text;

    ExportLimit(ExportTopic topic, String text) {
        this.topic = topic;
        this.text = text;
    }

    public ExportTopic topic() {
        return topic;
    }

    public String text() {
        return text;
    }
}
