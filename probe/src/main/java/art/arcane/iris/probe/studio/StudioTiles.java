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

package art.arcane.iris.probe.studio;

import art.arcane.iris.pack.datapack.export.TileEntityNbt;
import art.arcane.iris.probe.BlockTable;
import art.arcane.volmlib.util.nbt.io.NBTUtil;
import art.arcane.volmlib.util.nbt.io.NamedTag;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.ToNumberPolicy;
import com.google.gson.reflect.TypeToken;
import org.bukkit.DyeColor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * What Studio needs to turn the tile data of an object file into block entities.
 */
final class StudioTiles {
    private static final Gson GSON = new Gson();
    // Reads whole numbers as TileData does.
    private static final Gson PROPERTIES = new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();
    private static final TypeToken<Map<String, Object>> PROPERTY_MAP = new TypeToken<>() {
    };
    private static final List<Sample> SAMPLES = List.of(
            new Sample("minecraft:chest", "{\"LootTable\":\"minecraft:chests/simple_dungeon\",\"LootTableSeed\":7,\"x\":4,\"y\":5,\"z\":6}"),
            new Sample("minecraft:barrel", "{\"Items\":[{\"Slot\":3,\"id\":\"minecraft:bread\",\"count\":2},{\"Slot\":4,\"id\":\"minecraft:apple\",\"count\":64}]}"),
            new Sample("minecraft:player_head", "{\"profile\":{\"id\":[1,2,3,-4],\"name\":\"Steve\",\"properties\":[]}}"),
            new Sample("minecraft:bee_nest", "{\"bees\":[{\"entity_data\":{\"id\":\"minecraft:bee\",\"Health\":10.0},\"min_ticks_in_hive\":600,\"ticks_in_hive\":0}]}"),
            new Sample("minecraft:spawner", "{\"Delay\":20,\"SpawnData\":{\"entity\":{\"id\":\"minecraft:zombie\",\"Pos\":[1.5,2,3],\"NoAI\":true}}}"),
            new Sample("minecraft:oak_wall_sign", "{\"front_text\":{\"messages\":[\"Gate\",3,\"\",null],\"has_glowing_text\":0},\"is_waxed\":false}"),
            new Sample("minecraft:furnace", "{\"stored\":[4294967296,1],\"Age\":3,\"empty\":[],\"none\":null}"),
            new Sample("minecraft:chest", "{\"x\":4}"),
            new Sample("minecraft:stone", "{\"Delay\":20}"));

    private StudioTiles() {
    }

    static JsonObject export(BlockTable blocks) {
        Map<String, List<String>> entities = new TreeMap<>();
        for (String block : blocks.names()) {
            TileEntityNbt.blockEntityId(block).ifPresent(id -> entities.computeIfAbsent(id, unused -> new ArrayList<>()).add(block));
        }
        JsonArray colours = new JsonArray();
        for (DyeColor colour : DyeColor.values()) {
            colours.add(colour.name().toLowerCase(Locale.ROOT));
        }
        JsonObject tiles = new JsonObject();
        tiles.add("blockEntities", GSON.toJsonTree(entities));
        tiles.add("numbers", GSON.toJsonTree(TileEntityNbt.numberTypes()));
        tiles.add("dyeColors", colours);
        return tiles;
    }

    /** Tile data with the block entity that Iris makes of it, or null where it makes none. */
    static JsonArray golden() throws IOException {
        JsonArray golden = new JsonArray();
        for (Sample sample : SAMPLES) {
            JsonObject described = new JsonObject();
            described.addProperty("block", sample.block());
            described.addProperty("properties", sample.properties());
            Optional<CompoundTag> nbt = TileEntityNbt.toNbt(sample.block(), PROPERTIES.fromJson(sample.properties(), PROPERTY_MAP));
            if (nbt.isEmpty()) {
                described.add("nbt", JsonNull.INSTANCE);
            } else {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                NBTUtil.write(new NamedTag("", nbt.get()), bytes, false);
                described.addProperty("nbt", Base64.getEncoder().encodeToString(bytes.toByteArray()));
            }
            golden.add(described);
        }
        return golden;
    }

    private record Sample(String block, String properties) {
    }
}
