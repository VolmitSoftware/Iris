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

import art.arcane.iris.generation.cave.CavePillarShape;
import art.arcane.iris.generation.cave.field.PillarSamples;
import art.arcane.iris.generation.decoration.IrisHeadroom;
import art.arcane.iris.generation.decoration.IrisWallBand;
import art.arcane.iris.generation.hydrology.underground.CaveWaterParts;
import art.arcane.iris.generation.hydrology.water.SpringProfile;
import art.arcane.iris.generation.mantle.MantleObjectComponent;
import art.arcane.iris.generation.procedural.part.FormRules;
import art.arcane.iris.generation.procedural.part.MaterialSite;
import art.arcane.iris.generation.procedural.part.WarpStep;
import art.arcane.iris.generation.procedural.part.WarpMode;
import art.arcane.iris.generation.procedural.part.WarpRegion;
import art.arcane.iris.generation.procedural.part.ModifierMath;
import art.arcane.iris.generation.procedural.part.CrownInfluence;
import art.arcane.iris.generation.procedural.part.ParamOperation;
import art.arcane.iris.generation.procedural.part.ParamMath;
import art.arcane.iris.generation.stage.IrisCarveModifier;
import art.arcane.iris.structure.object.IrisObjectIO;
import art.arcane.iris.structure.object.PlacementModuleStilt;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The parts of the engine Studio calculates with itself, as Dart, and values to compare that Dart with.
 */
final class StudioEngine {
    private static final String IMPORTS = """
            import 'dart:math' as math;
            import 'dart:typed_data';

            import 'java_numbers.dart';
            """;

    private StudioEngine() {
    }

    static String dart(Path coreSources) throws IOException {
        List<String> parts = new ArrayList<>();
        parts.add(IMPORTS);
        parts.add(StudioDart.of(CavePillarShape.class));
        parts.add(StudioDart.of(WarpMode.class));
        parts.add(StudioDart.of(MaterialSite.class));
        parts.add(StudioDart.of(WarpRegion.class));
        parts.add(StudioDart.of(ParamOperation.class));
        for (Class<?> owner : List.of(PillarSamples.STAND, IrisWallBand.class, IrisHeadroom.class, WarpStep.class, ModifierMath.class,
                ParamMath.class, FormRules.class, CrownInfluence.class, SpringProfile.class)) {
            parts.add(StudioDart.of(Files.readString(coreSources.resolve(owner.getName().replace('.', '/') + ".java"))));
        }
        parts.add(StudioDart.constants(PillarSamples.PLACING, "UNEVENNESS_BLOCKS"));
        parts.add(StudioDart.constants(CaveWaterParts.UNSET));
        parts.add(StudioDart.constants(CaveWaterParts.CUTTER, "SMALLEST_IN_FLIGHT", "SHORE_WOBBLE", "MOST_STRETCH", "BED_SCALE"));
        parts.add(StudioDart.constants(CaveWaterParts.DRESSER, "CRUST_SCALE", "RIM_SCALE", "RIM_WOBBLE"));
        parts.add(StudioDart.constants(CaveWaterParts.CREVASSES, "OPEN_ABOVE_FILL", "RUN_PER_DEPTH", "ROCK_BELOW", "LEAST_DEPTH", "LEAST_FORK", "TIP"));
        parts.add(StudioDart.constants(IrisCarveModifier.class, "CAVE_LAYERS"));
        parts.add(StudioDart.constants(MantleObjectComponent.class, "ANCHOR_REACH"));
        parts.add(StudioDart.constants(PlacementModuleStilt.class, "CAVE_SEAT_REACH", "CAVE_FILL_REACH"));
        parts.add(StudioDart.constants(IrisObjectIO.class, "MAX_PALETTE_ENTRIES"));
        return String.join("\n", parts);
    }

    static JsonObject golden() {
        JsonObject golden = new JsonObject();
        golden.add("pillars", PillarSamples.export());
        return golden;
    }
}
