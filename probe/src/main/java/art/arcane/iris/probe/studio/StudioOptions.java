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

import art.arcane.iris.generation.mantle.ComponentFlag;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.pack.StudioValidationCases;
import art.arcane.iris.pack.datapack.DataVersion;
import art.arcane.iris.pack.datapack.export.WorldgenExportMode;
import art.arcane.iris.pack.datapack.export.WorldgenExportRequest;
import art.arcane.iris.pack.datapack.export.WorldgenExportTargets;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.value.IrisDirection;
import art.arcane.iris.studio.map.NoiseCategory;
import art.arcane.iris.studio.map.StudioMapOptions;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.interpolation.InterpolationMethod;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Every list of choices Iris declares in code.
 */
final class StudioOptions {
    private StudioOptions() {
    }

    static JsonObject export(IrisData pack, StudioModel model) throws IOException {
        JsonObject options = new JsonObject();
        JsonObject enums = new JsonObject();
        for (Map.Entry<String, Class<?>> type : model.enums().entrySet()) {
            enums.add(type.getKey(), values(type.getValue()));
        }
        options.add("enums", enums);
        options.add("noiseStyles", noiseStyles());
        options.add("interpolators", values(InterpolationMethod.class));
        options.add("curveShapes", curveShapes());
        options.add("partShapes", StudioParts.shapes(pack.getGson()));
        options.add("handPoses", StudioHands.poses(pack.getGson()));
        options.add("buildRoles", StudioParts.roles());
        options.add("layoutRoles", StudioLayouts.roles());
        options.add("componentFlags", componentFlags());
        options.add("mapTileTypes", StudioMapOptions.tileTypes());
        options.add("hydrologyFeatures", StudioMapOptions.hydrologyFeatures());
        options.add("noisePalettes", StudioMapOptions.noisePalettes());
        options.add("directions", directions());
        options.add("expressionFunctions", StudioExpressions.functions());
        options.add("expressionConstants", StudioExpressions.constants());
        options.add("exportTargets", exportTargets());
        options.add("exportModes", exportModes());
        options.addProperty("exportMode", WorldgenExportRequest.DEFAULT_MODE);
        options.addProperty("exportNamespace", WorldgenExportRequest.DEFAULT_NAMESPACE);
        options.add("resourceTypes", resourceTypes(pack));
        options.add("replacedByLand", StudioValidationCases.replacedByLand());
        options.add("refusedBesideLand", StudioValidationCases.refusedBesideLand());
        options.add("laidOnLand", StudioValidationCases.laidOnLand());
        return options;
    }

    private static JsonArray values(Class<?> type) {
        JsonArray values = new JsonArray();
        for (Field constant : type.getDeclaredFields()) {
            if (constant.isEnumConstant()) {
                JsonObject value = new JsonObject();
                value.addProperty("id", constant.getName());
                Description description = constant.getAnnotation(Description.class);
                if (description != null) {
                    value.addProperty("description", description.value());
                }
                values.add(value);
            }
        }
        return values;
    }

    private static JsonArray noiseStyles() {
        JsonArray styles = values(NoiseStyle.class);
        for (int index = 0; index < styles.size(); index++) {
            JsonObject style = styles.get(index).getAsJsonObject();
            if (!style.has("description")) {
                throw new IllegalStateException("Noise style " + style.get("id").getAsString() + " has no description");
            }
            style.addProperty("family", NoiseCategory.of(NoiseStyle.values()[index]).label());
        }
        return styles;
    }

    private static JsonArray curveShapes() {
        JsonArray shapes = new JsonArray();
        for (ProceduralValue.CurveShape shape : ProceduralValue.CurveShape.values()) {
            JsonArray parameters = new JsonArray();
            for (ProceduralValue.CurveShape.Parameter parameter : shape.parameters()) {
                JsonObject described = new JsonObject();
                described.addProperty("name", parameter.name());
                described.addProperty("default", parameter.fallback());
                parameters.add(described);
            }
            JsonObject described = new JsonObject();
            described.addProperty("id", shape.key());
            described.add("parameters", parameters);
            shapes.add(described);
        }
        return shapes;
    }

    private static JsonArray componentFlags() throws IOException {
        String folder = ComponentFlag.class.getPackageName().replace('.', '/') + "/";
        TreeSet<String> flags = new TreeSet<>();
        try (JarFile core = new JarFile(new File(ComponentFlag.class.getProtectionDomain().getCodeSource().getLocation().toURI()))) {
            for (JarEntry entry : (Iterable<JarEntry>) core.stream()::iterator) {
                String name = entry.getName();
                if (name.startsWith(folder) && name.endsWith(".class")) {
                    ComponentFlag flag = Class.forName(name.substring(0, name.length() - ".class".length()).replace('/', '.'),
                            false, ComponentFlag.class.getClassLoader()).getAnnotation(ComponentFlag.class);
                    if (flag != null) {
                        flags.add(flag.value().toString());
                    }
                }
            }
        } catch (ClassNotFoundException | URISyntaxException failure) {
            throw new IllegalStateException(failure);
        }
        JsonArray names = new JsonArray();
        flags.forEach(names::add);
        return names;
    }

    private static JsonArray directions() {
        JsonArray directions = new JsonArray();
        for (IrisDirection direction : IrisDirection.values()) {
            JsonObject described = new JsonObject();
            described.addProperty("id", direction.name());
            described.addProperty("x", direction.x());
            described.addProperty("y", direction.y());
            described.addProperty("z", direction.z());
            directions.add(described);
        }
        return directions;
    }

    private static JsonArray exportTargets() {
        JsonArray targets = new JsonArray();
        for (DataVersion version : WorldgenExportTargets.SUPPORTED) {
            targets.add(version.getVersion());
        }
        return targets;
    }

    private static JsonArray exportModes() {
        JsonArray modes = new JsonArray();
        for (WorldgenExportMode mode : WorldgenExportMode.values()) {
            modes.add(mode.name().toLowerCase(Locale.ROOT));
        }
        return modes;
    }

    private static JsonArray resourceTypes(IrisData pack) {
        JsonArray types = new JsonArray();
        for (ResourceLoader<?> loader : StudioModel.loaders(pack)) {
            JsonObject described = new JsonObject();
            described.addProperty("folder", loader.getFolderName());
            described.addProperty("extension", loader.fileExtension().substring(1));
            described.addProperty("class", loader.getObjectClass().getSimpleName());
            types.add(described);
        }
        return types;
    }
}
