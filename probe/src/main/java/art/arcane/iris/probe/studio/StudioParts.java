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

import art.arcane.iris.generation.procedural.built.BuildRole;
import art.arcane.iris.generation.procedural.built.BuiltPart;
import art.arcane.iris.generation.procedural.part.ProceduralPart;
import art.arcane.iris.pack.schema.annotation.Required;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.FieldRefEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

/** The shapes a procedural part can have, and the roles built ones paint with. */
final class StudioParts {
    private static final String ROLE = internalName(BuildRole.class);
    private static final String PACKAGE = ROLE.substring(0, ROLE.lastIndexOf('/') + 1);

    private StudioParts() {
    }

    static JsonArray shapes(Gson gson) throws IOException {
        JsonArray shapes = new JsonArray();
        for (String name : ProceduralPart.shapeNames()) {
            ProceduralPart part = gson.fromJson(withShape(name), ProceduralPart.class);
            BuiltPart built = part.built();
            JsonObject shape = new JsonObject();
            shape.addProperty("id", name);
            shape.addProperty("built", built != null);
            shape.addProperty("copy", copyIn(ProceduralPart.class, name));
            JsonArray roles = new JsonArray();
            for (BuildRole role : built == null ? Set.<BuildRole>of() : rolesOf(built.getClass())) {
                roles.add(role.key());
            }
            shape.add("roles", roles);
            shapes.add(shape);
        }
        return shapes;
    }

    /** Whether a shape places copies of a part of its own: {@code required}, {@code optional} or null. */
    private static String copyIn(Class<?> part, String shape) {
        for (Field setting : field(part, shape).getType().getDeclaredFields()) {
            if (setting.getType() == part) {
                return setting.isAnnotationPresent(Required.class) ? "required" : "optional";
            }
        }
        return null;
    }

    private static Field field(Class<?> type, String name) {
        try {
            return type.getDeclaredField(name);
        } catch (NoSuchFieldException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static JsonObject withShape(String name) {
        JsonElement shape = new JsonObject();
        if (Collection.class.isAssignableFrom(field(ProceduralPart.class, name).getType())) {
            JsonArray entries = new JsonArray();
            entries.add(shape);
            shape = entries;
        }
        JsonObject part = new JsonObject();
        part.add(name, shape);
        return part;
    }

    static JsonArray roles() {
        JsonArray roles = new JsonArray();
        for (BuildRole role : BuildRole.values()) {
            JsonObject described = new JsonObject();
            described.addProperty("id", role.key());
            described.addProperty("next", role.next() == null ? null : role.next().key());
            described.addProperty("block", role.block());
            described.addProperty("protectsAccess", role.protectsAccess());
            roles.add(described);
        }
        return roles;
    }

    /** Every role named by the class of a built part or by the drawing classes it uses. */
    static Set<BuildRole> rolesOf(Class<?> part) throws IOException {
        Set<BuildRole> roles = EnumSet.noneOf(BuildRole.class);
        Set<String> seen = new HashSet<>(Set.of(ROLE));
        Deque<String> open = new ArrayDeque<>(Set.of(internalName(part)));
        while (!open.isEmpty()) {
            String name = open.pop();
            if (!seen.add(name)) {
                continue;
            }
            for (PoolEntry entry : ClassFile.of().parse(bytesOf(name)).constantPool()) {
                if (entry instanceof FieldRefEntry field && field.owner().asInternalName().equals(ROLE)) {
                    roles.add(BuildRole.valueOf(field.name().stringValue()));
                } else if (entry instanceof ClassEntry other && other.asInternalName().startsWith(PACKAGE)) {
                    open.add(other.asInternalName());
                }
            }
        }
        return roles;
    }

    private static byte[] bytesOf(String internalName) throws IOException {
        try (InputStream file = StudioParts.class.getClassLoader().getResourceAsStream(internalName + ".class")) {
            return file.readAllBytes();
        }
    }

    private static String internalName(Class<?> type) {
        return type.getName().replace('.', '/');
    }
}
