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
import art.arcane.iris.generation.procedural.built.PartRoof;
import art.arcane.iris.structure.layout.IrisAssemblyLayout;
import art.arcane.iris.structure.layout.IrisDungeonLayout;
import art.arcane.iris.structure.layout.IrisLayoutWall;
import art.arcane.iris.structure.layout.IrisStructureLayout;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;

/** What the layouts of a structure build themselves. */
final class StudioLayouts {
    private StudioLayouts() {
    }

    /** The roles of a theme that layouts paint with, by the setting that brings them. Those of a wall follow the role it is given. */
    static JsonArray roles() throws IOException {
        JsonArray roles = new JsonArray();
        addRoles("", IrisStructureLayout.class, roles);
        return roles;
    }

    private static void addRoles(String path, Class<?> settings, JsonArray roles) throws IOException {
        if (settings == IrisLayoutWall.class) {
            roles.add(painted(path + "role", new IrisLayoutWall().setRole("").roles()));
            roles.add(painted(path + "towers.roofs", roofRoles()));
            return;
        }
        if (settings == IrisDungeonLayout.class) {
            roles.add(painted(path.substring(0, path.length() - 1), new IrisDungeonLayout().roles()));
        }
        if (settings == IrisAssemblyLayout.class) {
            roles.add(painted(path.substring(0, path.length() - 1), new IrisAssemblyLayout().roles()));
        }
        for (Field setting : settings.getDeclaredFields()) {
            if (!Modifier.isStatic(setting.getModifiers()) && setting.getType().getPackage() == IrisStructureLayout.class.getPackage()
                    && !setting.getType().isEnum()) {
                addRoles(path + setting.getName() + ".", setting.getType(), roles);
            }
        }
    }

    /** What a roof paints with by its own names. The walls under it are those of the tower. */
    private static List<String> roofRoles() throws IOException {
        return StudioParts.rolesOf(PartRoof.class).stream().filter(role -> role != BuildRole.WALL && role != BuildRole.UPPER).map(BuildRole::key).toList();
    }

    private static JsonObject painted(String setting, List<String> roles) {
        JsonArray names = new JsonArray();
        roles.forEach(names::add);
        JsonObject painted = new JsonObject();
        painted.addProperty("setting", setting);
        painted.add("roles", names);
        return painted;
    }
}
