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

package art.arcane.iris.pack.schema;

import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.spi.PlatformStructureHooks;
import art.arcane.volmlib.nativelib.terrain.NativeBlockProperty;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Every id a platform can name, by Minecraft registry name. A paired Iris Studio reads {@link #contents()} from the server.
 */
public record RegistryCatalog(Map<String, List<NativeBlockProperty>> blocks, Map<String, List<String>> keys) {
    /**
     * Copies the current keys. Custom content providers are plugin code, so call this on the server thread.
     */
    public static RegistryCatalog read(IrisPlatform platform) {
        PlatformRegistries registries = platform.registries();
        PlatformStructureHooks structures = platform.structureHooks();
        Map<String, List<String>> keys = new LinkedHashMap<>();
        keys.put("item", copy(registries.itemKeys()));
        keys.put("entity_type", copy(registries.entityKeys()));
        keys.put("mob_effect", copy(registries.potionEffectKeys()));
        keys.put("attribute", copy(registries.attributeKeys()));
        keys.put("particle_type", copy(registries.particleKeys()));
        keys.put("sound_event", copy(registries.soundKeys()));
        keys.put("enchantment", copy(registries.enchantmentKeys()));
        keys.put("loot_table", copy(registries.lootTableKeys()));
        keys.put("dimension_type", copy(registries.dimensionTypeKeys()));
        keys.put("worldgen/biome", copy(registries.biomeKeys()));
        keys.put("worldgen/structure", copy(registries.structureKeys()));
        keys.put("worldgen/structure_set", structures == null ? List.of() : copy(structures.structureSetKeys()));
        keys.put("worldgen/template_pool", structures == null ? List.of() : copy(structures.templatePoolKeys()));
        keys.put("worldgen/placed_feature", copy(registries.placedFeatureKeys()));
        keys.put("tags/block", copy(registries.blockTagKeys()));
        keys.put("tags/worldgen/biome", copy(registries.biomeTagKeys()));
        return new RegistryCatalog(new LinkedHashMap<>(registries.blockStateProperties()), keys);
    }

    private static List<String> copy(List<String> keys) {
        return keys == null ? List.of() : new ArrayList<>(keys);
    }

    /**
     * The catalog in the order and shape Iris Studio reads: maps, lists and text only, since the Gson of core and the
     * Gson of the Bukkit plugin are different classes in the released jar.
     */
    public Map<String, Object> contents() {
        Map<String, Object> contents = new LinkedHashMap<>();
        Map<String, Map<String, List<String>>> block = new TreeMap<>();
        blocks.forEach((key, properties) -> block.put(key, states(properties)));
        contents.put("block", block);
        keys.forEach((registry, ids) -> contents.put(registry, sorted(ids)));
        return contents;
    }

    // A property that takes a number range instead of listed values has an empty list.
    private static Map<String, List<String>> states(List<NativeBlockProperty> properties) {
        Map<String, List<String>> states = new TreeMap<>();
        for (NativeBlockProperty property : properties) {
            states.put(property.name(), property.allowedValues().stream().map(String::valueOf).toList());
        }
        return states;
    }

    private static List<String> sorted(List<String> ids) {
        return ids.stream().filter(id -> id != null && !id.isBlank()).distinct().sorted().toList();
    }
}
