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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.lang.reflect.Proxy;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Registries whose blocks carry properties the way the game's do: a key gets Minecraft's namespace, logs and stems an
 * axis, leaves their distance, persistence and waterlogging, cut blocks and furniture their shape and direction, and setting a property gives the state with it. A key
 * naming {@code minecraft:missing_*} is a block the platform lacks.
 */
public final class GameLikeBlocks {
    private static final String NAMESPACE = "minecraft:";
    private static final String MISSING = NAMESPACE + "missing_";

    private static final Set<String> CHESTS = Set.of("minecraft:chest", "minecraft:trapped_chest", "minecraft:barrel");

    private static final Pattern OCCLUDING = Pattern.compile(".*(_block|bricks|_planks|_log|_wood|bookshelf|stone|deepslate|andesite|diorite|granite|calcite|_tiles"
            + "|terracotta|_wool|cut_copper|prismarine|mud|sand|gravel|dirt|quartz|melon|pumpkin|target|_table|furnace|smoker|barrel|loom)");

    /** Block states by the end of the block's name, the first match winning. */
    private static final Map<String, String> SHAPED = shaped();

    private final Map<String, NativeBlockState> states = new ConcurrentHashMap<>();
    private final PlatformRegistries registries = mock(PlatformRegistries.class, withSettings().stubOnly());
    private final IrisPlatform platform = mock(IrisPlatform.class, withSettings().stubOnly());

    /** The names of the blocks the platform has, without their namespace; null when it has every block asked for. */
    private final Set<String> known;

    public GameLikeBlocks() {
        this(null);
    }

    /** A platform that has only the {@code known} blocks. */
    public GameLikeBlocks(Set<String> known) {
        this.known = known;
        when(registries.block(anyString())).thenAnswer(invocation -> {
            NativeBlockState state = orNull(invocation.getArgument(0));
            return state == null ? state("minecraft:air") : state;
        });
        when(registries.blockOrNull(anyString())).thenAnswer(invocation -> orNull(invocation.getArgument(0)));
        when(registries.blockOrNull(anyString(), anyBoolean())).thenAnswer(invocation -> orNull(invocation.getArgument(0)));
        when(registries.decodeBlockState(anyString())).thenAnswer(invocation -> orNull(invocation.getArgument(0)));
        when(registries.air()).thenAnswer(invocation -> state("minecraft:air"));
        when(platform.registries()).thenReturn(registries);
    }

    public void bind() {
        IrisPlatforms.unbind();
        IrisPlatforms.bind(platform);
    }

    private NativeBlockState orNull(String key) {
        String canonical = canonical(key);
        boolean missing = known == null ? canonical.startsWith(MISSING) : !known.contains(material(canonical).substring(NAMESPACE.length()));
        return missing ? null : state(canonical);
    }

    private NativeBlockState state(String canonical) {
        return states.computeIfAbsent(canonical, this::create);
    }

    /** A plain proxy, as a test may ask for millions of them. */
    private NativeBlockState create(String key) {
        String material = material(key);
        boolean air = material.endsWith("air");
        Map<String, Object> answers = Map.of("key", key, "materialKey", material, "toString", key, "hashCode", key.hashCode(),
                "isAir", air, "isAirOrFluid", air || material.endsWith(":water") || material.endsWith(":lava"),
                "isStorageChest", CHESTS.contains(material), "isStorage", CHESTS.contains(material), "isWater", material.equals("minecraft:water"),
                "isOccluding", OCCLUDING.matcher(material).matches());
        return (NativeBlockState) Proxy.newProxyInstance(GameLikeBlocks.class.getClassLoader(), new Class<?>[]{NativeBlockState.class}, (state, method, given) -> {
            if (method.getName().equals("withProperty")) {
                Map<String, String> properties = properties(key);
                properties.put((String) given[0], (String) given[1]);
                return state(write(material, properties));
            }
            if (method.getName().equals("equals")) {
                return state == given[0];
            }
            Object answer = answers.get(method.getName());
            return answer != null || method.getReturnType() != boolean.class ? answer : Boolean.FALSE;
        });
    }

    private static String canonical(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        String namespaced = lower.contains(":") ? lower : NAMESPACE + lower;
        String material = material(namespaced);
        Map<String, String> properties = defaults(material);
        properties.putAll(properties(namespaced));
        return write(material, properties);
    }

    private static Map<String, String> defaults(String material) {
        Map<String, String> properties = new TreeMap<>();
        if (material.endsWith("_leaves")) {
            properties.put("distance", "7");
            properties.put("persistent", "false");
            properties.put("waterlogged", "false");
        } else if (material.endsWith("_log") || material.endsWith("_wood") || material.endsWith("_stem")
                || material.endsWith("_hyphae")) {
            properties.put("axis", "y");
        }
        SHAPED.entrySet().stream().filter(entry -> material.endsWith(entry.getKey())).findFirst()
                .ifPresent(entry -> properties.putAll(properties(entry.getValue())));
        return properties;
    }

    private static Map<String, String> shaped() {
        Map<String, String> shaped = new LinkedHashMap<>();
        shaped.put("_stairs", "x[facing=north,half=bottom,shape=straight,waterlogged=false]");
        shaped.put("_slab", "x[type=bottom,waterlogged=false]");
        shaped.put("_wall", "x[east=none,north=none,south=none,up=true,waterlogged=false,west=none]");
        shaped.put("_fence_gate", "x[facing=north,in_wall=false,open=false,powered=false]");
        shaped.put("_fence", "x[east=false,north=false,south=false,waterlogged=false,west=false]");
        shaped.put("_pane", "x[east=false,north=false,south=false,waterlogged=false,west=false]");
        shaped.put("iron_bars", "x[east=false,north=false,south=false,waterlogged=false,west=false]");
        shaped.put("_trapdoor", "x[facing=north,half=bottom,open=false,powered=false,waterlogged=false]");
        shaped.put("_door", "x[facing=north,half=lower,hinge=left,open=false,powered=false]");
        shaped.put("_button", "x[face=floor,facing=north,powered=false]");
        shaped.put("_pressure_plate", "x[powered=false]");
        shaped.put("_bed", "x[facing=north,occupied=false,part=foot]");
        shaped.put(":chest", "x[facing=north,type=single,waterlogged=false]");
        shaped.put(":barrel", "x[facing=north,open=false]");
        shaped.put(":furnace", "x[facing=north,lit=false]");
        shaped.put(":lectern", "x[facing=north,has_book=false,powered=false]");
        shaped.put(":ladder", "x[facing=north,waterlogged=false]");
        shaped.put("wall_torch", "x[facing=north]");
        shaped.put("lantern", "x[hanging=false,waterlogged=false]");
        return shaped;
    }

    private static String material(String key) {
        int bracket = key.indexOf('[');
        return bracket < 0 ? key : key.substring(0, bracket);
    }

    private static Map<String, String> properties(String key) {
        Map<String, String> properties = new TreeMap<>();
        int bracket = key.indexOf('[');
        if (bracket < 0 || !key.endsWith("]")) {
            return properties;
        }
        for (String property : key.substring(bracket + 1, key.length() - 1).split(",")) {
            int equals = property.indexOf('=');
            if (equals > 0) {
                properties.put(property.substring(0, equals), property.substring(equals + 1));
            }
        }
        return properties;
    }

    private static String write(String material, Map<String, String> properties) {
        if (properties.isEmpty()) {
            return material;
        }
        return material + properties.entrySet().stream().map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining(",", "[", "]"));
    }
}
