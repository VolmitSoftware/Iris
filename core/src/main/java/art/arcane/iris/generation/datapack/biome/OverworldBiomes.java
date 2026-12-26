package art.arcane.iris.generation.datapack.biome;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The biomes of the overworld by climate. The game keeps this list in its code: files only name it. Between versions it
 * differs by the biomes that were new, so the ones that the files have decide which list it is.
 */
final class OverworldBiomes {
    private static final Span[] TEMPERATURES = steps(-1F, -0.45F, -0.15F, 0.2F, 0.55F, 1F);
    private static final Span[] HUMIDITIES = steps(-1F, -0.35F, -0.1F, 0.1F, 0.3F, 1F);
    private static final Span[] EROSIONS = steps(-1F, -0.78F, -0.375F, -0.2225F, 0.05F, 0.45F, 0.55F, 1F);
    private static final Span[] WEIRDNESSES = steps(-1F, -0.93333334F, -0.7666667F, -0.56666666F, -0.4F, -0.26666668F, -0.05F, 0.05F,
            0.26666668F, 0.4F, 0.56666666F, 0.7666667F, 0.93333334F, 1F);
    private static final Span FROZEN = TEMPERATURES[0];
    private static final Span UNFROZEN = Span.of(TEMPERATURES[1], TEMPERATURES[4]);
    private static final Span MILD = Span.of(TEMPERATURES[1], TEMPERATURES[2]);
    private static final Span WARM = Span.of(TEMPERATURES[3], TEMPERATURES[4]);
    private static final Span DEEP_OCEAN = Span.of(-1.05F, -0.455F);
    private static final Span OCEAN = Span.of(-0.455F, -0.19F);
    private static final Span COAST = Span.of(-0.19F, -0.11F);
    private static final Span INLAND = Span.of(-0.11F, 0.55F);
    private static final Span NEAR = Span.of(-0.11F, 0.03F);
    private static final Span MID = Span.of(0.03F, 0.3F);
    private static final Span FAR = Span.of(0.3F, 1F);
    private static final Span MID_TO_FAR = Span.of(MID, FAR);
    private static final Span NEAR_TO_FAR = Span.of(NEAR, FAR);
    private static final Span COAST_TO_NEAR = Span.of(COAST, NEAR);
    private static final Span COAST_TO_FAR = Span.of(COAST, FAR);
    private static final Span UNDERGROUND = Span.of(0.2F, 0.9F);

    private static final String[][] OCEANS = {
            {"deep_frozen_ocean", "deep_cold_ocean", "deep_ocean", "deep_lukewarm_ocean", "warm_ocean"},
            {"frozen_ocean", "cold_ocean", "ocean", "lukewarm_ocean", "warm_ocean"}};
    private static final String[][] MIDDLE = {
            {"snowy_plains", "snowy_plains", "snowy_plains", "snowy_taiga", "taiga"},
            {"plains", "plains", "forest", "taiga", "old_growth_spruce_taiga"},
            {"flower_forest", "plains", "forest", "birch_forest", "dark_forest"},
            {"savanna", "savanna", "forest", "jungle", "jungle"},
            {"desert", "desert", "desert", "desert", "desert"}};
    private static final String[][] MIDDLE_VARIANT = {
            {"ice_spikes", null, "snowy_taiga", null, null},
            {"dappled_forest", null, null, null, "old_growth_pine_taiga"},
            {"sunflower_plains", null, null, "old_growth_birch_forest", null},
            {null, null, "plains", "sparse_jungle", "bamboo_jungle"},
            {null, null, null, null, null}};
    private static final String[][] PLATEAU = {
            {"snowy_plains", "snowy_plains", "snowy_plains", "snowy_taiga", "snowy_taiga"},
            {"meadow", "meadow", "forest", "taiga", "old_growth_spruce_taiga"},
            {"meadow", "meadow", "meadow", "meadow", "pale_garden"},
            {"savanna_plateau", "savanna_plateau", "forest", "forest", "jungle"},
            {"badlands", "badlands", "badlands", "wooded_badlands", "wooded_badlands"}};
    private static final String[][] PLATEAU_VARIANT = {
            {"ice_spikes", null, null, null, null},
            {"cherry_grove", null, "meadow", "meadow", "old_growth_pine_taiga"},
            {"cherry_grove", "cherry_grove", "forest", "birch_forest", null},
            {null, null, null, null, null},
            {"eroded_badlands", "eroded_badlands", null, null, null}};
    private static final String[] SHATTERED = {"windswept_gravelly_hills", "windswept_gravelly_hills", "windswept_hills",
            "windswept_forest", "windswept_forest"};

    private final Predicate<String> exists;
    private final List<ClimatePoint> points = new ArrayList<>();

    private OverworldBiomes(Predicate<String> exists) {
        this.exists = exists;
    }

    /** @param exists whether the files have a biome, by its full id */
    static List<ClimatePoint> list(Predicate<String> exists) {
        OverworldBiomes biomes = new OverworldBiomes(exists);
        biomes.addOceans();
        biomes.addLand();
        biomes.addUnderground();
        return biomes.points;
    }

    private static Span[] steps(float... ends) {
        Span[] steps = new Span[ends.length - 1];
        for (int i = 0; i < steps.length; i++) {
            steps[i] = Span.of(ends[i], ends[i + 1]);
        }
        return steps;
    }

    private boolean has(String biome) {
        return exists.test("minecraft:" + biome);
    }

    private void add(Span temperature, Span humidity, Span continentalness, Span erosion, Span weirdness, String biome) {
        points.add(new ClimatePoint(temperature, humidity, continentalness, erosion, Span.at(0F), weirdness, 0, "minecraft:" + biome));
        points.add(new ClimatePoint(temperature, humidity, continentalness, erosion, Span.at(1F), weirdness, 0, "minecraft:" + biome));
    }

    private void addOceans() {
        add(Span.FULL, Span.FULL, Span.of(-1.2F, -1.05F), Span.FULL, Span.FULL, "mushroom_fields");
        for (int t = 0; t < TEMPERATURES.length; t++) {
            add(TEMPERATURES[t], Span.FULL, DEEP_OCEAN, Span.FULL, Span.FULL, OCEANS[0][t]);
            add(TEMPERATURES[t], Span.FULL, OCEAN, Span.FULL, Span.FULL, OCEANS[1][t]);
        }
    }

    private void addLand() {
        // From low to high to low again: valleys lie in the middle, peaks between two high slices.
        addMid(WEIRDNESSES[0]);
        addHigh(WEIRDNESSES[1]);
        addPeaks(WEIRDNESSES[2]);
        addHigh(WEIRDNESSES[3]);
        addMid(WEIRDNESSES[4]);
        addLow(WEIRDNESSES[5]);
        addValleys(WEIRDNESSES[6]);
        addLow(WEIRDNESSES[7]);
        addMid(WEIRDNESSES[8]);
        addHigh(WEIRDNESSES[9]);
        addPeaks(WEIRDNESSES[10]);
        addHigh(WEIRDNESSES[11]);
        addMid(WEIRDNESSES[12]);
    }

    private void addPeaks(Span weirdness) {
        for (int t = 0; t < TEMPERATURES.length; t++) {
            for (int h = 0; h < HUMIDITIES.length; h++) {
                Picks pick = new Picks(t, h, weirdness);
                Span temperature = TEMPERATURES[t];
                Span humidity = HUMIDITIES[h];
                add(temperature, humidity, COAST_TO_FAR, EROSIONS[0], weirdness, pick.peak());
                add(temperature, humidity, COAST_TO_NEAR, EROSIONS[1], weirdness, pick.middleOrBadlandsOrSlope());
                add(temperature, humidity, MID_TO_FAR, EROSIONS[1], weirdness, pick.peak());
                add(temperature, humidity, COAST_TO_NEAR, Span.of(EROSIONS[2], EROSIONS[3]), weirdness, pick.middle());
                add(temperature, humidity, MID_TO_FAR, EROSIONS[2], weirdness, pick.plateau());
                add(temperature, humidity, MID, EROSIONS[3], weirdness, pick.middleOrBadlands());
                add(temperature, humidity, FAR, EROSIONS[3], weirdness, pick.plateau());
                add(temperature, humidity, COAST_TO_FAR, EROSIONS[4], weirdness, pick.middle());
                add(temperature, humidity, COAST_TO_NEAR, EROSIONS[5], weirdness, pick.windsweptOr(pick.shattered()));
                add(temperature, humidity, MID_TO_FAR, EROSIONS[5], weirdness, pick.shattered());
                add(temperature, humidity, COAST_TO_FAR, EROSIONS[6], weirdness, pick.middle());
            }
        }
    }

    private void addHigh(Span weirdness) {
        for (int t = 0; t < TEMPERATURES.length; t++) {
            for (int h = 0; h < HUMIDITIES.length; h++) {
                Picks pick = new Picks(t, h, weirdness);
                Span temperature = TEMPERATURES[t];
                Span humidity = HUMIDITIES[h];
                add(temperature, humidity, COAST, Span.of(EROSIONS[0], EROSIONS[1]), weirdness, pick.middle());
                add(temperature, humidity, NEAR, EROSIONS[0], weirdness, pick.slope());
                add(temperature, humidity, MID_TO_FAR, EROSIONS[0], weirdness, pick.peak());
                add(temperature, humidity, NEAR, EROSIONS[1], weirdness, pick.middleOrBadlandsOrSlope());
                add(temperature, humidity, MID_TO_FAR, EROSIONS[1], weirdness, pick.slope());
                add(temperature, humidity, COAST_TO_NEAR, Span.of(EROSIONS[2], EROSIONS[3]), weirdness, pick.middle());
                add(temperature, humidity, MID_TO_FAR, EROSIONS[2], weirdness, pick.plateau());
                add(temperature, humidity, MID, EROSIONS[3], weirdness, pick.middleOrBadlands());
                add(temperature, humidity, FAR, EROSIONS[3], weirdness, pick.plateau());
                add(temperature, humidity, COAST_TO_FAR, EROSIONS[4], weirdness, pick.middle());
                add(temperature, humidity, COAST_TO_NEAR, EROSIONS[5], weirdness, pick.windsweptOr(pick.middle()));
                add(temperature, humidity, MID_TO_FAR, EROSIONS[5], weirdness, pick.shattered());
                add(temperature, humidity, COAST_TO_FAR, EROSIONS[6], weirdness, pick.middle());
            }
        }
    }

    private void addShoresAndSwamps(Span weirdness) {
        add(Span.FULL, Span.FULL, COAST, Span.of(EROSIONS[0], EROSIONS[2]), weirdness, "stony_shore");
        add(MILD, Span.FULL, NEAR_TO_FAR, EROSIONS[6], weirdness, "swamp");
        add(WARM, Span.FULL, NEAR_TO_FAR, EROSIONS[6], weirdness, "mangrove_swamp");
    }

    private void addMid(Span weirdness) {
        addShoresAndSwamps(weirdness);
        for (int t = 0; t < TEMPERATURES.length; t++) {
            for (int h = 0; h < HUMIDITIES.length; h++) {
                Picks pick = new Picks(t, h, weirdness);
                Span temperature = TEMPERATURES[t];
                Span humidity = HUMIDITIES[h];
                add(temperature, humidity, NEAR_TO_FAR, EROSIONS[0], weirdness, pick.slope());
                add(temperature, humidity, Span.of(NEAR, MID), EROSIONS[1], weirdness, pick.middleOrBadlandsOrSlope());
                add(temperature, humidity, FAR, EROSIONS[1], weirdness, t == 0 ? pick.slope() : pick.plateau());
                add(temperature, humidity, NEAR, EROSIONS[2], weirdness, pick.middle());
                add(temperature, humidity, MID, EROSIONS[2], weirdness, pick.middleOrBadlands());
                add(temperature, humidity, FAR, EROSIONS[2], weirdness, pick.plateau());
                add(temperature, humidity, COAST_TO_NEAR, EROSIONS[3], weirdness, pick.middle());
                add(temperature, humidity, MID_TO_FAR, EROSIONS[3], weirdness, pick.middleOrBadlands());
                if (weirdness.max() < 0) {
                    add(temperature, humidity, COAST, EROSIONS[4], weirdness, pick.beach());
                    add(temperature, humidity, NEAR_TO_FAR, EROSIONS[4], weirdness, pick.middle());
                } else {
                    add(temperature, humidity, COAST_TO_FAR, EROSIONS[4], weirdness, pick.middle());
                }
                add(temperature, humidity, COAST, EROSIONS[5], weirdness, pick.shatteredCoast());
                add(temperature, humidity, NEAR, EROSIONS[5], weirdness, pick.windsweptOr(pick.middle()));
                add(temperature, humidity, MID_TO_FAR, EROSIONS[5], weirdness, pick.shattered());
                add(temperature, humidity, COAST, EROSIONS[6], weirdness, weirdness.max() < 0 ? pick.beach() : pick.middle());
                if (t == 0) {
                    add(temperature, humidity, NEAR_TO_FAR, EROSIONS[6], weirdness, pick.middle());
                }
            }
        }
    }

    private void addLow(Span weirdness) {
        addShoresAndSwamps(weirdness);
        for (int t = 0; t < TEMPERATURES.length; t++) {
            for (int h = 0; h < HUMIDITIES.length; h++) {
                Picks pick = new Picks(t, h, weirdness);
                Span temperature = TEMPERATURES[t];
                Span humidity = HUMIDITIES[h];
                add(temperature, humidity, NEAR, Span.of(EROSIONS[0], EROSIONS[1]), weirdness, pick.middleOrBadlands());
                add(temperature, humidity, MID_TO_FAR, Span.of(EROSIONS[0], EROSIONS[1]), weirdness, pick.middleOrBadlandsOrSlope());
                add(temperature, humidity, NEAR, Span.of(EROSIONS[2], EROSIONS[3]), weirdness, pick.middle());
                add(temperature, humidity, MID_TO_FAR, Span.of(EROSIONS[2], EROSIONS[3]), weirdness, pick.middleOrBadlands());
                add(temperature, humidity, COAST, Span.of(EROSIONS[3], EROSIONS[4]), weirdness, pick.beach());
                add(temperature, humidity, NEAR_TO_FAR, EROSIONS[4], weirdness, pick.middle());
                add(temperature, humidity, COAST, EROSIONS[5], weirdness, pick.shatteredCoast());
                add(temperature, humidity, NEAR, EROSIONS[5], weirdness, pick.windsweptOr(pick.middle()));
                add(temperature, humidity, MID_TO_FAR, EROSIONS[5], weirdness, pick.middle());
                add(temperature, humidity, COAST, EROSIONS[6], weirdness, pick.beach());
                if (t == 0) {
                    add(temperature, humidity, NEAR_TO_FAR, EROSIONS[6], weirdness, pick.middle());
                }
            }
        }
    }

    private void addValleys(Span weirdness) {
        Span steep = Span.of(EROSIONS[0], EROSIONS[1]);
        Span flat = Span.of(EROSIONS[2], EROSIONS[5]);
        Span inlandToFar = Span.of(INLAND, FAR);
        add(FROZEN, Span.FULL, COAST, steep, weirdness, weirdness.max() < 0 ? "stony_shore" : "frozen_river");
        add(UNFROZEN, Span.FULL, COAST, steep, weirdness, weirdness.max() < 0 ? "stony_shore" : "river");
        add(FROZEN, Span.FULL, NEAR, steep, weirdness, "frozen_river");
        add(UNFROZEN, Span.FULL, NEAR, steep, weirdness, "river");
        add(FROZEN, Span.FULL, COAST_TO_FAR, flat, weirdness, "frozen_river");
        add(UNFROZEN, Span.FULL, COAST_TO_FAR, flat, weirdness, "river");
        add(FROZEN, Span.FULL, COAST, EROSIONS[6], weirdness, "frozen_river");
        add(UNFROZEN, Span.FULL, COAST, EROSIONS[6], weirdness, "river");
        add(MILD, Span.FULL, inlandToFar, EROSIONS[6], weirdness, "swamp");
        add(WARM, Span.FULL, inlandToFar, EROSIONS[6], weirdness, "mangrove_swamp");
        add(FROZEN, Span.FULL, inlandToFar, EROSIONS[6], weirdness, "frozen_river");
        for (int t = 0; t < TEMPERATURES.length; t++) {
            for (int h = 0; h < HUMIDITIES.length; h++) {
                add(TEMPERATURES[t], HUMIDITIES[h], MID_TO_FAR, steep, weirdness, new Picks(t, h, weirdness).middleOrBadlands());
            }
        }
    }

    private void addUnderground() {
        // Ice caves came in 26.4, and with them the drier caves around lush ones.
        boolean ice = has("ice_caves");
        Span dry = ice ? Span.of(-1F, 0.7F) : Span.FULL;
        addCave(Span.FULL, dry, Span.of(0.8F, 1F), Span.FULL, UNDERGROUND, Span.FULL, "dripstone_caves");
        addCave(Span.FULL, Span.of(0.7F, 1F), Span.FULL, Span.FULL, UNDERGROUND, Span.FULL, "lush_caves");
        if (has("sulfur_caves")) {
            addCave(Span.FULL, dry, Span.of(COAST, INLAND), Span.of(EROSIONS[5], EROSIONS[6]), UNDERGROUND, Span.of(-1.1F, -0.85F),
                    "sulfur_caves");
        }
        addCave(Span.FULL, Span.FULL, Span.FULL, Span.of(EROSIONS[0], EROSIONS[1]), Span.at(1.1F), Span.FULL, "deep_dark");
        if (ice) {
            addCave(Span.of(-1F, -0.8F), Span.of(-1F, 0.7F), Span.of(DEEP_OCEAN, OCEAN), Span.FULL, UNDERGROUND, Span.of(0.5F, 1.1F), "ice_caves");
        }
    }

    private void addCave(Span temperature, Span humidity, Span continentalness, Span erosion, Span depth, Span weirdness, String biome) {
        points.add(new ClimatePoint(temperature, humidity, continentalness, erosion, depth, weirdness, 0, "minecraft:" + biome));
    }

    /** The biomes that a temperature and a humidity give in different places. */
    private final class Picks {
        private final int temperature;
        private final int humidity;
        private final boolean variant;

        private Picks(int temperature, int humidity, Span weirdness) {
            this.temperature = temperature;
            this.humidity = humidity;
            variant = weirdness.max() >= 0;
        }

        private String middle() {
            String biome = variant ? MIDDLE_VARIANT[temperature][humidity] : null;
            return biome == null || biome.equals("dappled_forest") && !has(biome) ? MIDDLE[temperature][humidity] : biome;
        }

        private String middleOrBadlands() {
            return temperature == 4 ? badlands() : middle();
        }

        private String middleOrBadlandsOrSlope() {
            return temperature == 0 ? slope() : middleOrBadlands();
        }

        private String windsweptOr(String other) {
            return temperature > 1 && humidity < 4 && variant ? "windswept_savanna" : other;
        }

        private String shatteredCoast() {
            return windsweptOr(variant ? middle() : beach());
        }

        private String beach() {
            return temperature == 0 ? "snowy_beach" : temperature == 4 ? "desert" : "beach";
        }

        private String badlands() {
            if (humidity < 2) {
                return variant ? "eroded_badlands" : "badlands";
            }
            return humidity < 3 ? "badlands" : "wooded_badlands";
        }

        private String plateau() {
            String biome = variant ? PLATEAU_VARIANT[temperature][humidity] : null;
            if (biome == null) {
                biome = PLATEAU[temperature][humidity];
            }
            return biome.equals("pale_garden") && !has(biome) ? "dark_forest" : biome;
        }

        private String peak() {
            if (temperature <= 2) {
                return variant ? "frozen_peaks" : "jagged_peaks";
            }
            return temperature == 3 ? "stony_peaks" : badlands();
        }

        private String slope() {
            if (temperature >= 3) {
                return plateau();
            }
            return humidity <= 1 ? "snowy_slopes" : "grove";
        }

        private String shattered() {
            if (temperature > 2) {
                return middle();
            }
            return temperature == 2 && humidity < 2 ? "windswept_hills" : SHATTERED[humidity];
        }
    }
}
