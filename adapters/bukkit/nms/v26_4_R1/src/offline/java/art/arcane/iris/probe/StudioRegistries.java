package art.arcane.iris.probe;

import art.arcane.iris.generation.decoration.StudioPlacedBlocks;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Writes the ids of the Minecraft registries a pack can refer to, how Iris turns the blocks it places and which blocks
 * fences, walls and chorus plants join, for the Studio data archive.
 */
public final class StudioRegistries {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final List<ResourceKey<? extends Registry<?>>> REGISTRIES = List.of(
            Registries.ITEM, Registries.ENTITY_TYPE, Registries.MOB_EFFECT, Registries.ATTRIBUTE, Registries.PARTICLE_TYPE,
            Registries.SOUND_EVENT, Registries.ENCHANTMENT, Registries.DIMENSION_TYPE, Registries.BIOME, Registries.STRUCTURE,
            Registries.STRUCTURE_SET, Registries.TEMPLATE_POOL, Registries.PLACED_FEATURE);
    private static final List<String> RESOURCES = List.of("loot_table", "tags/block", "tags/worldgen/biome");

    private StudioRegistries() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            throw new IllegalArgumentException("Expected output folder and Minecraft version");
        }
        SharedConstants.tryDetectVersion();
        requireVersion(args[1]);
        Path output = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(output);
        try (HeadlessNativeRegistries registries = HeadlessNativeRegistries.load(Map.of())) {
            Files.writeString(output.resolve("registries.json"), GSON.toJson(export(registries)), StandardCharsets.UTF_8);
            Files.writeString(output.resolve("placed-blocks.json"), GSON.toJson(StudioPlacedBlocks.export()), StandardCharsets.UTF_8);
            Files.writeString(output.resolve("block-joins.json"), GSON.toJson(blockJoins(registries)), StandardCharsets.UTF_8);
        }
    }

    static void requireVersion(String expected) {
        String actual = SharedConstants.getCurrentVersion().name();
        if (!actual.equals(expected)) {
            throw new IllegalStateException("The registries come from Minecraft " + actual + ", but Iris is built for " + expected);
        }
    }

    static JsonObject export(HeadlessNativeRegistries registries) {
        JsonObject exported = new JsonObject();
        Registry<Block> blocks = registries.registries().lookupOrThrow(Registries.BLOCK);
        exported.add("block", blocks(blocks));
        exported.add("default_state", defaultStates(blocks));
        exported.add("occluding_block", sorted("occluding_block", blocks.keySet().stream().filter(id -> isOccluding(blocks.getValue(id))).toList()));
        exported.add("stack_size", stackSizes(registries.registries().lookupOrThrow(Registries.ITEM)));
        for (ResourceKey<? extends Registry<?>> key : REGISTRIES) {
            String name = key.identifier().getPath();
            exported.add(name, sorted(name, registries.registries().lookupOrThrow(key).keySet()));
        }
        for (String folder : RESOURCES) {
            FileToIdConverter files = FileToIdConverter.json(folder);
            exported.add(folder, sorted(folder, files.listMatchingResources(registries.resources()).keySet().stream()
                    .map(files::fileToId).toList()));
        }
        return exported;
    }

    /** The lists Studio joins fences, walls, panes and chorus plants by, under the names it reads them. */
    static JsonObject blockJoins(HeadlessNativeRegistries registries) {
        Registry<Block> blocks = registries.registries().lookupOrThrow(Registries.BLOCK);
        JsonObject joins = new JsonObject();
        joins.add("joinRefusingBlocks", usually(blocks, Block::isExceptionForConnection));
        joins.add("wallPostBlocks", usually(blocks, state -> state.is(BlockTags.WALL_POST_OVERRIDE)));
        joins.add("wallSideBlocks", usually(blocks, state -> state.is(BlockTags.WALL_SIDE_SHAPE_OVERRIDE)));
        joins.add("chorusSoilBlocks", usually(blocks, state -> state.is(BlockTags.SUPPORTS_CHORUS_PLANT)));
        joins.add("woodenFences", usually(blocks, state -> state.is(BlockTags.WOODEN_FENCES)));
        return joins;
    }

    private static JsonArray usually(Registry<Block> blocks, Predicate<BlockState> holds) {
        JsonArray found = new JsonArray();
        ids(blocks.keySet()).stream().filter(id -> holds.test(blocks.getValue(Identifier.parse(id)).defaultBlockState())).forEach(found::add);
        return found;
    }

    private static JsonObject blocks(Registry<Block> registry) {
        JsonObject blocks = new JsonObject();
        for (String id : ids(registry.keySet())) {
            JsonObject properties = new JsonObject();
            for (Property<?> property : registry.getValue(Identifier.parse(id)).getStateDefinition().getProperties()) {
                properties.add(property.getName(), values(property));
            }
            blocks.add(id, properties);
        }
        return blocks;
    }

    /** The value of every property when nothing else is said. */
    private static JsonObject defaultStates(Registry<Block> registry) {
        JsonObject states = new JsonObject();
        for (String id : ids(registry.keySet())) {
            BlockState usual = registry.getValue(Identifier.parse(id)).defaultBlockState();
            if (!usual.getProperties().isEmpty()) {
                JsonObject state = new JsonObject();
                usual.getProperties().forEach(property -> state.addProperty(property.getName(), valueName(usual, property)));
                states.add(id, state);
            }
        }
        return states;
    }

    /** How many of an item one slot holds, for those that do not go by 64. */
    private static JsonObject stackSizes(Registry<Item> registry) {
        JsonObject sizes = new JsonObject();
        for (String id : ids(registry.keySet())) {
            int size = registry.getValue(Identifier.parse(id)).getDefaultMaxStackSize();
            if (size != Item.DEFAULT_MAX_STACK_SIZE) {
                sizes.addProperty(id, size);
            }
        }
        return sizes;
    }

    private static <T extends Comparable<T>> String valueName(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }

    /** As the servers and mod loaders Iris runs on answer it, from the default state alone. */
    private static boolean isOccluding(Block block) {
        return block.defaultBlockState().isRedstoneConductor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    private static <T extends Comparable<T>> JsonArray values(Property<T> property) {
        JsonArray values = new JsonArray();
        for (T value : property.getPossibleValues()) {
            values.add(property.getName(value));
        }
        return values;
    }

    private static JsonArray sorted(String name, Collection<Identifier> identifiers) {
        if (identifiers.isEmpty()) {
            throw new IllegalStateException("Minecraft registry " + name + " has no entries");
        }
        JsonArray ids = new JsonArray();
        ids(identifiers).forEach(ids::add);
        return ids;
    }

    private static TreeSet<String> ids(Collection<Identifier> identifiers) {
        TreeSet<String> ids = new TreeSet<>();
        for (Identifier identifier : identifiers) {
            ids.add(identifier.toString());
        }
        return ids;
    }
}
