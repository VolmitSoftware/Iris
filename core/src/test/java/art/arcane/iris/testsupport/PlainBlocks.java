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

package art.arcane.iris.testsupport;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.lang.reflect.Proxy;
import java.util.Locale;
import java.util.Map;

/** Blocks that know their key and whether they are air. Not mocks, as scaling an object asks for its blocks millions of times. */
public final class PlainBlocks {
    private PlainBlocks() {
    }

    public static NativeBlockState of(String key) {
        String material = materialOf(key);
        boolean air = material.endsWith(":air") || material.endsWith("cave_air") || material.endsWith("void_air");
        Map<String, Object> answers = Map.of("key", key, "materialKey", material, "toString", key, "hashCode", key.hashCode(),
                "isAir", air, "isSolid", !air, "isOccluding", !air);
        return (NativeBlockState) Proxy.newProxyInstance(PlainBlocks.class.getClassLoader(), new Class<?>[]{NativeBlockState.class}, (state, method, given) -> {
            if (method.getName().equals("equals")) {
                return state == given[0];
            }
            Object answer = answers.get(method.getName());
            return answer != null || method.getReturnType() != boolean.class ? answer : Boolean.FALSE;
        });
    }

    private static String materialOf(String key) {
        String trimmed = key.trim().toLowerCase(Locale.ROOT);
        int properties = trimmed.indexOf('[');
        String head = properties < 0 ? trimmed : trimmed.substring(0, properties);
        return head.indexOf(':') < 0 ? "minecraft:" + head : head;
    }
}
