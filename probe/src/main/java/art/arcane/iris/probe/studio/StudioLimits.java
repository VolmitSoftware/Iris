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

import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.generation.image.IrisImageMapCompiler;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.terrain.IrisDimensionType;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.StudioValidationCases;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.iris.structure.graph.PlanarJigsawWorkcellResolver;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectScale;
import art.arcane.iris.structure.object.IrisStaticObject;
import art.arcane.iris.structure.object.IrisStaticObjectRotation;
import art.arcane.iris.world.IrisWorldBoundary;
import art.arcane.iris.world.loot.IrisLoot;
import art.arcane.iris.world.loot.IrisLootReference;
import art.arcane.iris.world.loot.IrisLootTable;
import com.google.gson.JsonObject;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;

/**
 * The public number constants of the classes that validate a pack, under the names Iris gives them.
 */
final class StudioLimits {
    private static final List<Class<?>> OWNERS = List.of(PackLimits.class, IrisDimensionType.class, IrisWorldBoundary.class,
            HydrologySettings.class, IrisHydrologyPolicy.class, SubterrainPlanner.class, IrisGeneratorStyle.class,
            IrisImageMap.class, IrisImageMapCompiler.class, IrisObjectPlacement.class, IrisObjectScale.class, IrisStaticObject.class,
            IrisStaticObjectRotation.class, PlanarJigsawWorkcellResolver.class, IrisLootTable.class, IrisLoot.class,
            IrisLootReference.class, Weighted.class);

    private StudioLimits() {
    }

    static JsonObject export() {
        JsonObject limits = new JsonObject();
        for (Class<?> owner : OWNERS) {
            limits.add(owner.getSimpleName(), constants(owner));
        }
        limits.add("hydrologyRanges", StudioValidationCases.hydrologyRanges());
        return limits;
    }

    private static JsonObject constants(Class<?> owner) {
        JsonObject constants = new JsonObject();
        for (Field field : owner.getDeclaredFields()) {
            if (Modifier.isPublic(field.getModifiers()) && Modifier.isStatic(field.getModifiers()) && field.getType().isPrimitive()) {
                try {
                    constants.addProperty(field.getName(), (Number) field.get(null));
                } catch (IllegalAccessException failure) {
                    throw new IllegalStateException(failure);
                }
            }
        }
        if (constants.isEmpty()) {
            throw new IllegalStateException(owner.getName() + " names no limits");
        }
        return constants;
    }
}
