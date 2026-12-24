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
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.pack.PackLimits;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class StudioLimitsTest {
    private final JsonObject limits = StudioDataFixture.json("limits.json").getAsJsonObject();

    @Test
    public void everyPublicValidationConstantIsExported() throws IllegalAccessException {
        for (Class<?> type : new Class<?>[]{PackLimits.class, HydrologySettings.class, IrisBiome.class}) {
            JsonObject exported = limits.getAsJsonObject(type.getSimpleName());
            int constants = 0;
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isPublic(field.getModifiers()) && Modifier.isStatic(field.getModifiers()) && field.getType().isPrimitive()) {
                    assertEquals(field.getName(), ((Number) field.get(null)).doubleValue(), exported.get(field.getName()).getAsDouble(), 0D);
                    constants++;
                }
            }
            assertEquals(type.getSimpleName(), constants, exported.size());
            assertTrue(type.getSimpleName(), constants > 0);
        }
    }

    @Test
    public void theLimitsStudioRepeatsTodayKeepTheirValues() {
        assertLimits("IrisDimensionType", Map.of("MIN_HEIGHT", 16, "MAX_HEIGHT", 4064, "MIN_MIN_Y", -2032, "MAX_MIN_Y", 2031,
                "HEIGHT_STEP", 16, "MIN_LOGICAL_HEIGHT", 0));
        assertEquals(16D, limit("IrisHydrologyPolicy", "MAX_MULTIPLIER"), 0D);
        assertEquals(4194304D, limit("HydrologySettings", "MAX_LAKE_AREA"), 0D);
        assertEquals(1000D, limit("Weighted", "MAX_WEIGHT"), 0D);
    }

    @Test
    public void limitsTheSchemaCannotStateAreExported() {
        assertLimits("IrisImageMapCompiler", Map.of("MINIMUM_DIMENSION", 1, "MAXIMUM_DIMENSION", 16384, "MAXIMUM_PIXELS", 16777216,
                "MINIMUM_SMOOTHING_RADIUS", 0, "MAXIMUM_SMOOTHING_RADIUS", 32));
        assertLimits("PlanarJigsawWorkcellResolver", Map.of("DEFAULT_SIZE", 16, "MIN_WIDTH", 3, "MAX_WIDTH", 128, "MIN_HEIGHT", 1,
                "MAX_HEIGHT", 192, "MIN_DEPTH", 3, "MAX_DEPTH", 128, "MAX_VOLUME", 2097152));
        assertLimits("WaterHeads", Map.of("STANDING_STEP", 2));
        assertEquals(64D, limit("SubterrainPlanner", "MAX_FEATURES"), 0D);
        assertEquals(200D, limit("SubterrainPlanner", "MIN_FAULT_LENGTH"), 0D);
        assertEquals(8D, limit("SubterrainPlanner", "SPACING_CLEARANCE"), 0D);
        assertEquals(3D, limit("SubterrainPlanner", "MIN_HEIGHT_PER_FLUID_DEPTH"), 0D);
        assertEquals(8D, limit("IrisLandmark", "MAX_RADIUS_PER_SPACING"), 0D);
        assertEquals(512D, limit("StructureGraphCompiler", "ASSEMBLY_PIECE_CAP"), 0D);
        assertEquals(64D, limit("PackLimits", "MAX_PROCEDURAL_VARIANTS"), 0D);
        assertEquals(16D, limit("PackLimits", "MAX_PROCEDURAL_ROOT_EXTENSION"), 0D);
        assertEquals(24D, limit("PackLimits", "MAX_PROCEDURAL_PART_DEPTH"), 0D);
        assertEquals(16384D, limit("PackLimits", "MAX_PROCEDURAL_PARTS"), 0D);
        assertEquals(256D, limit("PackLimits", "MAX_PROCEDURAL_COPIES"), 0D);
        assertEquals(1499999D, limit("PackLimits", "MAX_PROCEDURAL_BLOCKS"), 0D);
        assertEquals(32000000D, limit("PackLimits", "MAX_PROCEDURAL_SAMPLES"), 0D);
        assertEquals(256D, limit("PackLimits", "MAX_PROCEDURAL_STEM_LENGTH"), 0D);
        assertEquals(96D, limit("PackLimits", "MAX_PROCEDURAL_BLOB_RADIUS"), 0D);
        assertEquals(256D, limit("PackLimits", "MAX_PROCEDURAL_REACH"), 0D);
        assertEquals(64D, limit("PackLimits", "MAX_PROCEDURAL_GROUND_RADIUS"), 0D);
        assertLimits("LootResolver", Map.of("MAX_SCALED_SOURCE_COUNT", 256));
        assertEquals(2048D, limit("HydrologySettings", "MAX_LAKE_SPAN"), 0D);
        assertEquals(512D, limit("HydrologySettings", "MAX_REACH_EXTENT"), 0D);
    }

    @Test
    public void theWidestBanksOfATierCanBeComputedFromTheLimits() {
        double floodplain = 16D * (1D + limit("HydrologyTier", "FLOODPLAIN_SWING"));
        assertEquals(40D, limit("HydrologySettings", "MAX_BANK_BAND") - floodplain, 0D);
        assertTrue(verdict("valid banks and floodplain at their widest"));
        assertFalse(verdict("banks and floodplain past their widest"));
        assertFalse(verdict("banks and floodplain widened past their widest by bends"));
    }

    @Test
    public void theReachOfASeaInletCanBeComputedFromTheLimits() {
        JsonObject inlets = StudioDataFixture.json("defaults.json").getAsJsonObject().getAsJsonObject("IrisSeaInlets");
        double meander = Math.ceil(Math.min(limit("HydrologySettings", "INLET_MEANDER_MAX"),
                limit("HydrologySettings", "INLET_MEANDER_SCALE") * (inlets.get("meanderWidth").getAsDouble() + 1)));
        double beyondLength = limit("HydrologySettings", "INLET_LAST_STEP") + meander
                + Math.ceil(inlets.getAsJsonArray("mouthHalfWidth").get(1).getAsDouble()) + inlets.get("bankBand").getAsDouble();
        double longest = limit("HydrologySettings", "MAX_REACH_EXTENT") - beyondLength;
        assertTrue(goldenVerdict("valid inlets at their longest reach", longest));
        assertFalse(goldenVerdict("inlets past their reach", longest + 1));
    }

    private static JsonObject golden(String name) {
        return StudioDataFixture.json("golden/validation.json").getAsJsonArray().asList().stream()
                .map(JsonElement::getAsJsonObject).filter(entry -> entry.get("name").getAsString().equals(name)).findFirst().orElseThrow();
    }

    private static boolean verdict(String name) {
        return golden(name).get("valid").getAsBoolean();
    }

    private static boolean goldenVerdict(String name, double length) {
        JsonObject golden = golden(name);
        JsonObject hydrology = golden.getAsJsonObject("dimension").getAsJsonObject("hydrology");
        assertEquals(name, length, hydrology.getAsJsonObject("underground").getAsJsonObject("seaInlets")
                .getAsJsonArray("length").get(1).getAsDouble(), 0D);
        return golden.get("valid").getAsBoolean();
    }

    @Test
    public void theEndsOfACaveRangeHaveTheirLimits() {
        assertEquals("{\"MIN_FADE\":0.0,\"MAX_FADE\":128.0,\"MIN_SURFACE_CLEARANCE\":0.0,\"MAX_SURFACE_CLEARANCE\":128.0,"
                + "\"MIN_CEILING_FADE\":0.0,\"MAX_CEILING_FADE\":128.0,\"MIN_FLUID_MIN_DEPTH_BELOW_SURFACE\":0,"
                + "\"MAX_FLUID_MIN_DEPTH_BELOW_SURFACE\":64}", limits.get("IrisCave").toString());
        assertEquals(0.6D, limit("CaveCavern", "MAX_COVERAGE"), 0D);
        for (String owner : new String[]{"CaveTunnel", "CaveTunnelSpacing", "CaveTunnelCoverage", "CavePillars"}) {
            assertTrue(owner, limits.has(owner));
        }
    }

    @Test
    public void everySchemaBoundIsTheLimitIrisEnforces() {
        JsonObject schemas = StudioDataFixture.json("schemas.json").getAsJsonObject();
        for (String row : """
                generation-hydrology-config-irishydrology density HydrologySettings.MIN_DENSITY HydrologySettings.MAX_DENSITY
                generation-hydrology-config-irishydrology prefetchRings HydrologySettings.MIN_PREFETCH_RINGS HydrologySettings.MAX_PREFETCH_RINGS
                generation-hydrology-config-irishydrologytier stepHeight HydrologySettings.MIN_STEP_HEIGHT WaterHeads.STANDING_STEP
                generation-hydrology-config-irishydrologytier widthFactor HydrologySettings.MIN_WIDTH_FACTOR -
                generation-hydrology-config-irishydrologytier bankBand HydrologySettings.MIN_BANK_BAND HydrologySettings.MAX_BANK_BAND
                generation-hydrology-config-irishydrologytier waterfallMinDrop HydrologySettings.MIN_WATERFALL_DROP -
                generation-hydrology-config-irishydrologymaterials shoreDepth HydrologySettings.MIN_SHORE_DEPTH -
                generation-hydrology-config-irishydrologydeformation maxFill HydrologySettings.MIN_FILL -
                generation-hydrology-config-irishydrologyestuary length HydrologySettings.MIN_ESTUARY_LENGTH HydrologySettings.MAX_ESTUARY_LENGTH
                generation-hydrology-config-irishydrologyestuary flare HydrologySettings.MIN_ESTUARY_FLARE HydrologySettings.MAX_ESTUARY_FLARE
                generation-hydrology-config-irishydrologyclimate dryness HydrologySettings.MIN_CLIMATE_SHARE HydrologySettings.MAX_CLIMATE_SHARE
                generation-hydrology-config-irishydrologyclimate transition HydrologySettings.MIN_CLIMATE_SHARE HydrologySettings.MAX_CLIMATE_SHARE
                generation-hydrology-config-irishydrologyclimate dryRainfall HydrologySettings.MIN_CLIMATE_SHARE HydrologySettings.MAX_CLIMATE_SHARE
                generation-hydrology-config-irishydrologydelta channels - HydrologySettings.MAX_DELTA_CHANNELS
                generation-hydrology-config-irishydrologydelta length HydrologySettings.MIN_DELTA_LENGTH HydrologySettings.MAX_DELTA_LENGTH
                generation-hydrology-config-irishydrologydelta spreadDegrees HydrologySettings.MIN_DELTA_SPREAD HydrologySettings.MAX_DELTA_SPREAD
                generation-hydrology-config-irishydrologylakes maxArea - HydrologySettings.MAX_LAKE_AREA
                generation-hydrology-config-irispondseeded density HydrologySettings.MIN_SEEDED_DENSITY HydrologySettings.MAX_SEEDED_DENSITY
                generation-hydrology-config-iriscavepools radius HydrologySettings.MIN_CAVE_POOL_RADIUS HydrologySettings.MAX_CAVE_POOL_RADIUS
                generation-hydrology-config-iriscavepools maxDepth HydrologySettings.MIN_CAVE_POOL_DEPTH -
                generation-hydrology-config-iriscavepools maxArea - HydrologySettings.MAX_CAVE_POOL_AREA
                generation-hydrology-config-iriscavepools deepFluidMaxY HydrologySettings.MIN_DEEP_FLUID_Y HydrologySettings.MAX_DEEP_FLUID_Y
                generation-hydrology-config-iriscavepools streamChance HydrologySettings.MIN_CAVE_POOL_CHANCE HydrologySettings.MAX_CAVE_POOL_CHANCE
                generation-hydrology-config-iriscavepools inletChance HydrologySettings.MIN_CAVE_POOL_CHANCE HydrologySettings.MAX_CAVE_POOL_CHANCE
                generation-hydrology-config-iriscavesprings density HydrologySettings.MIN_SPRING_DENSITY HydrologySettings.MAX_SPRING_DENSITY
                generation-hydrology-config-iriscavesprings minDepthBelowSurface HydrologySettings.MIN_SPRING_DEPTH HydrologySettings.MAX_SPRING_DEPTH
                generation-hydrology-config-irisseainlets taper HydrologySettings.MIN_INLET_TAPER HydrologySettings.MAX_INLET_TAPER
                generation-hydrology-config-irisseainlets bankBand HydrologySettings.MIN_INLET_BANK_BAND HydrologySettings.MAX_INLET_BANK_BAND
                generation-hydrology-config-irisseainlets maximumBankHeight HydrologySettings.MIN_INLET_BANK_HEIGHT HydrologySettings.MAX_INLET_BANK_HEIGHT
                generation-hydrology-config-irisseainlets widthVariation HydrologySettings.MIN_INLET_WIDTH_VARIATION HydrologySettings.MAX_INLET_WIDTH_VARIATION
                generation-hydrology-config-irisseainlets meanderWidth HydrologySettings.MIN_INLET_MEANDER_WIDTH HydrologySettings.MAX_INLET_MEANDER_WIDTH
                generation-hydrology-config-irisgrottos spacing HydrologySettings.MIN_GROTTO_SPACING -
                generation-hydrology-config-irisgrottos roughness HydrologySettings.MIN_GROTTO_ROUGHNESS HydrologySettings.MAX_GROTTO_ROUGHNESS
                generation-hydrology-config-irisgrottos arms HydrologySettings.MIN_GROTTO_ARMS HydrologySettings.MAX_GROTTO_ARMS
                generation-hydrology-config-irisgrottos linkChance HydrologySettings.MIN_LINK_CHANCE HydrologySettings.MAX_LINK_CHANCE
                generation-hydrology-config-irissinkingrivers chance HydrologySettings.MIN_SINK_CHANCE HydrologySettings.MAX_SINK_CHANCE
                generation-hydrology-config-irissinkingrivers lowestY HydrologySettings.MIN_SINK_LOWEST_Y HydrologySettings.MAX_SINK_LOWEST_Y
                generation-hydrology-config-irissinkingrivers linkChance HydrologySettings.MIN_LINK_CHANCE HydrologySettings.MAX_LINK_CHANCE
                generation-hydrology-config-irissinkingrivers roughness HydrologySettings.MIN_SINK_ROUGHNESS HydrologySettings.MAX_SINK_ROUGHNESS
                generation-hydrology-config-irishydrologywetness min IrisHydrologyWetness.MIN_WETNESS IrisHydrologyWetness.MAX_WETNESS
                generation-hydrology-config-irishydrologypolicy rainfall IrisHydrologyPolicy.MIN_MULTIPLIER IrisHydrologyPolicy.MAX_MULTIPLIER
                generation-hydrology-config-irishydrologypolicy pondDensity IrisHydrologyPolicy.MIN_MULTIPLIER IrisHydrologyPolicy.MAX_MULTIPLIER
                generation-hydrology-config-iriscavepoolpolicy density IrisCavePoolPolicy.MIN_DENSITY IrisCavePoolPolicy.MAX_DENSITY
                generation-hydrology-config-iriscavepoolpolicy maxArea - HydrologySettings.MAX_CAVE_POOL_AREA
                generation-hydrology-config-iriscavepoolpolicy maxDepth HydrologySettings.MIN_CAVE_POOL_DEPTH IrisCavePoolPolicy.MAX_DEPTH
                generation-hydrology-config-iriscavepoolpolicy cut IrisCavePoolPolicy.MIN_CUT IrisCavePoolPolicy.MAX_CUT
                generation-hydrology-config-iriscavepoolpolicy steps IrisCavePoolPolicy.MIN_STEPS IrisCavePoolPolicy.MAX_STEPS
                generation-hydrology-config-iriscavepoolpolicy rimWidth IrisCavePoolPolicy.MIN_RIM_WIDTH IrisCavePoolPolicy.MAX_RIM_WIDTH
                generation-hydrology-config-iriscavepoolpolicy crustCover IrisCavePoolPolicy.MIN_COVER IrisCavePoolPolicy.MAX_COVER
                generation-hydrology-config-iriscrevasses chance IrisCrevasses.MIN_CHANCE IrisCrevasses.MAX_CHANCE
                generation-hydrology-config-iriscrevasses lidCover IrisCrevasses.MIN_CHANCE IrisCrevasses.MAX_CHANCE
                generators surfaceDetail IrisGenerator.MIN_SURFACE_DETAIL IrisGenerator.MAX_SURFACE_DETAIL
                generation-noise-irisgeneratorstyle cellularFrequency IrisGeneratorStyle.MIN_CELLULAR_FREQUENCY -
                generation-noise-irisgeneratorstyle zoom IrisGeneratorStyle.MIN_SCALE -
                generation-noise-irisgeneratorstyle exponent IrisGeneratorStyle.MIN_EXPONENT IrisGeneratorStyle.MAX_EXPONENT
                generation-noise-irisgeneratorstyle cacheSize IrisGeneratorStyle.MIN_CACHE_SIZE IrisGeneratorStyle.MAX_CACHE_SIZE
                dimensions logicalHeight IrisDimensionType.MIN_LOGICAL_HEIGHT IrisDimensionType.MAX_HEIGHT
                generation-terrain-iristerrain3d amplitude IrisTerrain3D.MIN_AMPLITUDE IrisTerrain3D.MAX_AMPLITUDE
                generation-terrain-iristerrain3d crackWidth IrisTerrain3D.MIN_CRACK_WIDTH IrisTerrain3D.MAX_CRACK_WIDTH
                generation-terrain-irisdimensiontypeoptions coordinateScale IrisDimensionTypeOptions.MIN_COORDINATE_SCALE IrisDimensionTypeOptions.MAX_COORDINATE_SCALE
                generation-terrain-irisdimensiontypeoptions cloudHeight IrisDimensionTypeOptions.MIN_CLOUD_HEIGHT IrisDimensionTypeOptions.MAX_CLOUD_HEIGHT
                generation-terrain-irisdimensionstack spacer PackLimits.MIN_STACK_SPACER PackLimits.MAX_STACK_SPACER
                generation-terrain-irisdimensionstackblend amplitude PackLimits.MIN_STACK_BLEND_AMPLITUDE PackLimits.MAX_STACK_BLEND_AMPLITUDE
                generation-image-irislandmark spacing IrisLandmark.MIN_SPACING IrisLandmark.MAX_SPACING
                generation-image-irislandmark attempts IrisLandmark.MIN_ATTEMPTS IrisLandmark.MAX_ATTEMPTS
                generation-image-irisimagemapmask threshold IrisImageMap.MINIMUM_SAMPLE IrisImageMap.MAXIMUM_SAMPLE
                generation-subterrain-irissubterrainfeature length SubterrainPlanner.MIN_LENGTH SubterrainPlanner.MAX_LENGTH
                generation-subterrain-irissubterrainfeature formationFraction SubterrainPlanner.MIN_FORMATION_FRACTION SubterrainPlanner.MAX_FORMATION_FRACTION
                procedural variants PackLimits.MIN_PROCEDURAL_VARIANTS PackLimits.MAX_PROCEDURAL_VARIANTS
                procedural sink PackLimits.MIN_PROCEDURAL_SINK PackLimits.MAX_PROCEDURAL_SINK
                procedural rootExtension PackLimits.MIN_PROCEDURAL_ROOT_EXTENSION PackLimits.MAX_PROCEDURAL_ROOT_EXTENSION
                generation-procedural-part-proceduralpart density PackLimits.MIN_PROCEDURAL_DENSITY PackLimits.MAX_PROCEDURAL_DENSITY
                structures maxDepth StructureGraphCompiler.MIN_DEPTH StructureGraphCompiler.MAX_DEPTH
                structures maxSizeChunks StructureGraphCompiler.MIN_SIZE_CHUNKS StructureGraphCompiler.MAX_SIZE_CHUNKS
                structure-jigsaw-irisjigsawthemeset weight StructureGraphCompiler.MIN_WEIGHT -
                structure-jigsaw-irisjigsawpieceentry weight StructureGraphCompiler.MIN_WEIGHT -
                structure-jigsaw-irisjigsawpieceentry chance StructureGraphCompiler.MIN_CHANCE StructureGraphCompiler.MAX_CHANCE
                structure-jigsaw-irisjigsawpiecerules maximumDepth StructureGraphCompiler.MIN_PIECE_DEPTH StructureGraphCompiler.MAX_DEPTH
                structure-jigsaw-irisjigsawworkcell height PlanarJigsawWorkcellResolver.MIN_HEIGHT PlanarJigsawWorkcellResolver.MAX_HEIGHT
                structure-jigsaw-irisjigsawconfiguration maxDepth PackLimits.MIN_JIGSAW_DEPTH PackLimits.MAX_JIGSAW_DEPTH
                structure-jigsaw-irisjigsawconfiguration maxDistanceHorizontal PackLimits.MIN_JIGSAW_DISTANCE PackLimits.MAX_JIGSAW_HORIZONTAL_DISTANCE
                structure-jigsaw-irisjigsawconfiguration maxDistanceVertical PackLimits.MIN_JIGSAW_DISTANCE PackLimits.MAX_JIGSAW_VERTICAL_DISTANCE
                structure-jigsaw-irisjigsawconfiguration dimensionPaddingBottom PackLimits.MIN_JIGSAW_DIMENSION_PADDING -
                structure-nativegen-irisnativestructure weight PackLimits.MIN_NATIVE_STRUCTURE_WEIGHT -
                structure-placement-irisstructureplacement spacing PackLimits.MIN_STRUCTURE_SPACING PackLimits.MAX_STRUCTURE_SPACING
                structure-placement-irisstructureplacement separation PackLimits.MIN_STRUCTURE_SEPARATION -
                structure-placement-irisstructureplacement density PackLimits.MIN_STRUCTURE_DENSITY PackLimits.MAX_STRUCTURE_DENSITY
                structure-placement-irisstructureplacement ringCount PackLimits.MIN_RING_COUNT -
                structure-placement-irisstructureplacement ringDistance PackLimits.MIN_RING_DISTANCE -
                structure-placement-irisstructureplacement ringSpread PackLimits.MIN_RING_SPREAD -
                structure-placement-irisstructuresetfrequencyoverride multiplier PackLimits.MIN_STRUCTURE_FREQUENCY PackLimits.MAX_STRUCTURE_FREQUENCY
                structure-placement-irisstructurestiltsettings maxDepth PackLimits.MIN_STILT_DEPTH PackLimits.MAX_STILT_DEPTH
                structure-placement-irisstructurestiltsettings spacing PackLimits.MIN_STILT_SPACING PackLimits.MAX_STILT_SPACING
                structure-placement-irisstructureyband max - PackLimits.MAX_STRUCTURE_Y_BAND
                structure-placement-irisstructureterrain horizontalPadding PackLimits.MIN_TERRAIN_PADDING PackLimits.MAX_TERRAIN_PADDING
                structure-placement-irisstructureterrain floorPadding PackLimits.MIN_TERRAIN_PADDING PackLimits.MAX_TERRAIN_FLOOR_PADDING
                structure-placement-irisstructureterrain erosionStrength PackLimits.MIN_TERRAIN_EROSION_STRENGTH PackLimits.MAX_TERRAIN_EROSION_STRENGTH
                structure-placement-irisstructureterrain erosionFrequency PackLimits.MIN_TERRAIN_EROSION_FREQUENCY PackLimits.MAX_TERRAIN_EROSION_FREQUENCY
                structure-placement-irisstructureterrain lobeFrequency PackLimits.MIN_TERRAIN_LOBE_FREQUENCY PackLimits.MAX_TERRAIN_LOBE_FREQUENCY
                structure-placement-irisstructureterrain lobeStrength PackLimits.MIN_TERRAIN_LOBE_STRENGTH PackLimits.MAX_TERRAIN_LOBE_STRENGTH
                structure-object-irisobjectplacement surfaceSupportBuffer PackLimits.MIN_SURFACE_SUPPORT_BUFFER PackLimits.MAX_SURFACE_SUPPORT_BUFFER
                structure-object-irisobjectplacement surfaceSupportDepth PackLimits.MIN_SURFACE_SUPPORT_DEPTH PackLimits.MAX_SURFACE_SUPPORT_DEPTH
                structure-object-irisobjectplacement separation IrisObjectPlacement.MIN_SEPARATION IrisObjectPlacement.MAX_SEPARATION
                structure-object-irisobjectreplace chance IrisObjectReplace.MIN_CHANCE IrisObjectReplace.MAX_CHANCE
                structure-object-irisstaticobjectrotation x - IrisStaticObjectRotation.MAXIMUM_ANGLE
                world-irisworldboundary size PackLimits.MIN_WORLD_BOUNDARY_SIZE IrisWorldBoundary.MAXIMUM_SIZE
                world-irisworldboundarycenter x - IrisWorldBoundary.MAXIMUM_CENTER
                world-irisworldboundarycenter z - IrisWorldBoundary.MAXIMUM_CENTER
                world-irisworldboundary damageBuffer IrisWorldBoundary.MINIMUM_DAMAGE_BUFFER -
                world-loot-irisloot maxAmount IrisLoot.MIN_AMOUNT IrisLoot.MAX_AMOUNT
                world-loot-irislootreference multiplier IrisLootReference.MIN_MULTIPLIER IrisLootReference.MAX_MULTIPLIER
                world-entity-irisenchantment chance IrisEnchantment.MIN_CHANCE IrisEnchantment.MAX_CHANCE
                """.lines().toList()) {
            String[] cells = row.split(" ");
            JsonObject types = schemas.getAsJsonObject("types");
            JsonObject schema = types.has(cells[0]) ? types.getAsJsonObject(cells[0])
                    : schemas.getAsJsonObject("definitions").getAsJsonObject("obj-art-arcane-iris-" + cells[0]);
            JsonObject property = properties(schema).getAsJsonObject(cells[1]);
            assertBound(row, property, "minimum", cells[2]);
            assertBound(row, property, "maximum", cells[3]);
        }
    }

    private void assertBound(String row, JsonObject property, String bound, String constant) {
        if (!constant.equals("-")) {
            String[] name = constant.split("\\.");
            assertTrue(row + " has no " + bound, property.has(bound));
            assertEquals(row, limit(name[0], name[1]), property.get(bound).getAsDouble(), 0D);
        }
    }

    private double limit(String owner, String constant) {
        return limits.getAsJsonObject(owner).get(constant).getAsDouble();
    }

    private void assertLimits(String owner, Map<String, Integer> expected) {
        JsonObject exported = limits.getAsJsonObject(owner);
        assertEquals(owner, expected.keySet(), exported.keySet());
        expected.forEach((String constant, Integer value) -> assertEquals(constant, value, exported.get(constant).getAsDouble(), 0D));
    }

    private static JsonObject properties(JsonObject definition) {
        return (definition.has("anyOf") ? definition.getAsJsonArray("anyOf").get(0).getAsJsonObject() : definition)
                .getAsJsonObject("properties");
    }

    @Test
    public void theRangesOfACrevasseHaveTheirLimits() {
        assertLimits("IrisCrevasses", Map.of("MIN_CHANCE", 0, "MAX_CHANCE", 1, "MIN_LENGTH", 8, "MAX_LENGTH", 40, "MIN_WIDTH", 2, "MAX_WIDTH", 8,
                "MIN_DEPTH", 3, "MAX_DEPTH", 24));
        assertLimits("IrisCrevasseBottom", Map.of("MIN_DEPTH", 1, "MAX_DEPTH", 6));
        assertEquals(22D, limit("HydrologySettings", "MAX_CAVE_POOL_RADIUS"), 0D);
    }

    @Test
    public void hydrologyRangesSayWhichNumbersTheyTake() {
        JsonObject ranges = limits.getAsJsonObject("hydrologyRanges");
        assertEquals("{\"whole\":true,\"allowsZero\":true}", ranges.get("ponds.freeboard").toString());
        assertEquals("{\"whole\":false,\"allowsZero\":false}", ranges.get("underground.grottos.radius").toString());
        assertEquals("{\"whole\":true,\"allowsZero\":false}", ranges.get("underground.sinkingRivers.drop").toString());
    }
}
