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

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.CaveCavern;
import art.arcane.iris.generation.cave.CavePillars;
import art.arcane.iris.generation.cave.CaveTunnel;
import art.arcane.iris.generation.cave.CaveTunnelCoverage;
import art.arcane.iris.generation.cave.CaveTunnelSpacing;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.hydrology.config.IrisCavePoolPolicy;
import art.arcane.iris.generation.hydrology.config.IrisCrevasseBottom;
import art.arcane.iris.generation.hydrology.config.IrisCrevasses;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyWetness;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.hydrology.raster.WaterHeads;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.generation.image.IrisImageMapCompiler;
import art.arcane.iris.generation.image.IrisLandmark;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.terrain.IrisDimensionType;
import art.arcane.iris.generation.terrain.IrisDimensionTypeOptions;
import art.arcane.iris.generation.terrain.IrisTerrain3D;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.StudioValidationCases;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.iris.structure.graph.PlanarJigsawWorkcellResolver;
import art.arcane.iris.structure.graph.StructureGraphCompiler;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectReplace;
import art.arcane.iris.structure.object.IrisObjectScale;
import art.arcane.iris.structure.object.IrisStaticObject;
import art.arcane.iris.structure.object.IrisStaticObjectRotation;
import art.arcane.iris.structure.placement.LootResolver;
import art.arcane.iris.world.IrisWorldBoundary;
import art.arcane.iris.world.entity.IrisEnchantment;
import art.arcane.iris.world.loot.IrisLoot;
import art.arcane.iris.world.loot.IrisLootReference;
import art.arcane.iris.world.loot.IrisLootTable;
import com.google.gson.JsonObject;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Locale;

/**
 * The public number constants of the classes that validate a pack, under the names Iris gives them.
 */
final class StudioLimits {
    private static final List<Class<?>> OWNERS = List.of(PackLimits.class, IrisDimensionType.class, IrisDimensionTypeOptions.class,
            IrisWorldBoundary.class, IrisTerrain3D.class, HydrologySettings.class, HydrologyTier.class, WaterHeads.class, IrisHydrologyPolicy.class,
            IrisHydrologyWetness.class, IrisCavePoolPolicy.class, IrisCrevasses.class, IrisCrevasseBottom.class, SubterrainPlanner.class,
            IrisGenerator.class, IrisGeneratorStyle.class, IrisImageMap.class,
            IrisImageMapCompiler.class, IrisLandmark.class, IrisObjectPlacement.class, IrisObjectReplace.class, IrisObjectScale.class,
            IrisStaticObject.class, IrisStaticObjectRotation.class, StructureGraphCompiler.class, PlanarJigsawWorkcellResolver.class,
            IrisLootTable.class, IrisLoot.class, IrisLootReference.class, LootResolver.class, IrisEnchantment.class,
            Weighted.class, IrisBiome.class);
    // CaveBounds reads its limits from the annotations of these settings.
    private static final List<Class<?>> ANNOTATED = List.of(IrisCave.class, CaveTunnel.class, CaveTunnelSpacing.class,
            CaveTunnelCoverage.class, CaveCavern.class, CavePillars.class);

    private StudioLimits() {
    }

    static JsonObject export() {
        JsonObject limits = new JsonObject();
        for (Class<?> owner : OWNERS) {
            limits.add(owner.getSimpleName(), constants(owner));
        }
        for (Class<?> owner : ANNOTATED) {
            limits.add(owner.getSimpleName(), annotated(owner));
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
        return named(owner, constants);
    }

    private static JsonObject annotated(Class<?> owner) {
        JsonObject constants = new JsonObject();
        for (Field field : owner.getDeclaredFields()) {
            String name = field.getName().replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase(Locale.ROOT);
            MinNumber least = field.getAnnotation(MinNumber.class);
            MaxNumber most = field.getAnnotation(MaxNumber.class);
            if (least != null) {
                constants.addProperty("MIN_" + name, number(field, least.value()));
            }
            if (most != null) {
                constants.addProperty("MAX_" + name, number(field, most.value()));
            }
        }
        return named(owner, constants);
    }

    private static Number number(Field field, double value) {
        return field.getType() == int.class ? (Number) (int) value : (Number) value;
    }

    private static JsonObject named(Class<?> owner, JsonObject constants) {
        if (constants.isEmpty()) {
            throw new IllegalStateException(owner.getName() + " names no limits");
        }
        return constants;
    }
}
