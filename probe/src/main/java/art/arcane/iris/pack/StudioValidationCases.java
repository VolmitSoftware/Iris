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

package art.arcane.iris.pack;

import art.arcane.volmlib.util.json.JSONObject;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runs Iris's dimension checks over the bundled cases, for Studio's tests to agree with.
 */
public final class StudioValidationCases {
    private static final String CASES = "/studio/validation-cases.json";
    private static final String DIMENSION = "golden";

    private StudioValidationCases() {
    }

    public static JsonArray export(Path work) throws IOException {
        JsonArray cases = cases();
        for (int index = 0; index < cases.size(); index++) {
            JsonObject entry = cases.get(index).getAsJsonObject();
            JsonArray errors = new JsonArray();
            errors(entry, work.resolve(Integer.toString(index))).forEach(errors::add);
            entry.addProperty("valid", errors.isEmpty());
            entry.add("errors", errors);
        }
        return cases;
    }

    public static JsonObject hydrologyRanges() {
        JsonObject ranges = new JsonObject();
        for (PackHydrologyValidator.RangeField range : PackHydrologyValidator.RANGES) {
            JsonObject described = new JsonObject();
            described.addProperty("whole", range.whole());
            described.addProperty("allowsZero", range.floor() == PackHydrologyValidator.Floor.NON_NEGATIVE);
            ranges.add(range.path(), described);
        }
        return ranges;
    }

    /** The settings of a region that have to be empty once it takes its land from elsewhere. */
    public static JsonArray replacedByLand() {
        return settings(PackDimensionValidator.REPLACED_BY_LAND);
    }

    /** The settings of a dimension that no region with land from elsewhere goes with, also not in one of its layers. */
    public static JsonArray refusedBesideLand() {
        return settings(PackDimensionValidator.REFUSED_BESIDE_LAND);
    }

    /** The settings of a site that ground KEEP refuses. */
    public static JsonArray laidOnLand() {
        return settings(PackLayoutValidator.LAID_ON_LAND);
    }

    private static JsonArray settings(List<String> names) {
        JsonArray settings = new JsonArray();
        names.forEach(settings::add);
        return settings;
    }

    private static JsonArray cases() throws IOException {
        try (InputStream input = Objects.requireNonNull(StudioValidationCases.class.getResourceAsStream(CASES), CASES);
             Reader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            return new Gson().fromJson(reader, JsonArray.class);
        }
    }

    private static List<String> errors(JsonObject entry, Path pack) throws IOException {
        JsonElement dimension = entry.get("dimension");
        String check = entry.get("check").getAsString();
        return switch (check) {
            case "height" -> {
                List<String> errors = new ArrayList<>();
                PackDimensionValidator.validateDimensionHeights(pack.toFile(), DIMENSION, new JSONObject(dimension.toString()), errors);
                yield errors;
            }
            case "hydrology" -> {
                Path file = pack.resolve(PackValidator.DIMENSIONS_FOLDER).resolve(DIMENSION + ".json");
                Files.createDirectories(file.getParent());
                Files.writeString(file, dimension.toString(), StandardCharsets.UTF_8);
                yield PackHydrologyValidator.validate(pack.toFile(), new File[]{file.toFile()}).errors();
            }
            default -> throw new IllegalArgumentException("Unknown check " + check);
        };
    }
}
