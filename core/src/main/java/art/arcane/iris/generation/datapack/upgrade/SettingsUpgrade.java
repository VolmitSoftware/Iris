package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.pack.PackFormat;

import java.util.List;

/** The entries of {@code worldgen/noise_settings} before 26.3. */
final class SettingsUpgrade {
    /** The Nether got noises of its own with 26.1. */
    private static final PackFormat NETHER_NOISES = PackFormat.of(101);
    private static final int CHUNK = 16;
    private static final float ANY = 1000000F;
    private static final float SURFACE_DENSITY = 0.390625F;
    private static final List<String> CLIMATE = List.of("temperature", "vegetation", "continents", "erosion", "depth", "ridges");

    private SettingsUpgrade() {
    }

    static Json upgrade(PackFormat from, Json old) {
        Json noise = old.need("noise");
        Json legacy = old.need("legacy_random_source");
        Usage cells = new Usage(noise.need("size_horizontal").asInt() * 4, noise.need("size_vertical").asInt() * 4,
                legacy.asBoolean() && from.before(NETHER_NOISES));
        Json functions = old.need("noise_router");
        Json surface = surfaceLevel(functions, noise, cells);
        Json router = Json.object();
        for (String name : CLIMATE) {
            router.with(name, DensityUpgrade.upgrade(functions.need(name), cells.points()));
        }
        router.with("final_density", DensityUpgrade.upgrade(functions.need("final_density"), cells));
        router.with("chunk_surface_level", surface.isNumber() ? surface : DensityUpgrade.interpolated(surface, CHUNK, 1));
        Json settings = Json.object().with("noise", Json.object().with("min_y", noise.need("min_y")).with("height", noise.need("height")))
                .with("sea_level", old.need("sea_level")).with("legacy_random_source", legacy)
                .with("disable_mob_generation", old.has("disable_mob_generation") ? old.get("disable_mob_generation") : Json.of(false))
                .with("default_block", MaterialUpgrade.state(old.need("default_block")))
                .with("default_fluid", MaterialUpgrade.state(old.need("default_fluid")))
                .with("spawn_target", Json.array()).with("noise_router", router).with("material_rule", rules(old, functions, cells));
        if (old.need("aquifers_enabled").asBoolean()) {
            settings.with("aquifers", aquifers(functions, surface, cells));
        }
        return settings;
    }

    /** The height where the ground is thought to begin, one value for a column. */
    private static Json surfaceLevel(Json functions, Json noise, Usage cells) {
        if (functions.has("preliminary_surface_level")) {
            return DensityUpgrade.upgrade(functions.get("preliminary_surface_level"), cells.points());
        }
        // Before 26.1 the game searched from the top down itself and gave the highest number there is when it found nothing.
        Json density = DensityUpgrade.upgrade(functions.need("initial_density_without_jaggedness"), cells.points());
        if (density.isNumber() && density.asFloat() <= SURFACE_DENSITY) {
            return Json.of(ANY);
        }
        int minY = noise.need("min_y").asInt();
        Json search = Json.typed("minecraft:find_top_surface").with("cell_height", Json.of(cells.cellHeight()))
                .with("density", DensityUpgrade.two("minecraft:sub", density, Json.of(SURFACE_DENSITY)))
                .with("upper_bound", Json.of((float) (minY + noise.need("height").asInt()))).with("lower_bound", Json.of(minY - 1));
        return DensityUpgrade.choice(search, Json.of(minY - 0.5F), Json.of(ANY), search, Json.of(ANY));
    }

    private static Json aquifers(Json functions, Json surface, Usage cells) {
        Usage points = cells.points();
        Json exclusion = DensityUpgrade.two("minecraft:min",
                DensityUpgrade.two("minecraft:sub", Json.of(-0.225F), DensityUpgrade.upgrade(functions.need("erosion"), points)),
                DensityUpgrade.two("minecraft:max",
                        DensityUpgrade.two("minecraft:sub", DensityUpgrade.upgrade(functions.need("depth"), points), Json.of(0.9F)), Json.of(0F)));
        return Json.object().with("barrier", DensityUpgrade.upgrade(functions.need("barrier"), cells))
                .with("fluid_level_floodedness", DensityUpgrade.upgrade(functions.need("fluid_level_floodedness"), points))
                .with("fluid_level_spread", DensityUpgrade.upgrade(functions.need("fluid_level_spread"), points))
                .with("lava", DensityUpgrade.upgrade(functions.need("lava"), points))
                .with("exclusion", exclusion).with("surface_level", surface);
    }

    /** Ore veins came before the surface rules, which only touched the default block. */
    private static Json rules(Json old, Json functions, Usage cells) {
        Json surface = MaterialUpgrade.rule(old.need("surface_rule"));
        if (!old.need("ore_veins_enabled").asBoolean()) {
            return surface;
        }
        Json toggle = DensityUpgrade.upgrade(functions.need("vein_toggle"), cells);
        Json ridged = DensityUpgrade.upgrade(functions.need("vein_ridged"), cells);
        Json gap = DensityUpgrade.two("minecraft:sub", Json.of(-0.3F), DensityUpgrade.upgrade(functions.need("vein_gap"), cells));
        return MaterialUpgrade.sequence(Json.array()
                .add(vein(toggle, toggle, ridged, gap, 0, 50, "copper_ore", "raw_copper_block", "granite"))
                .add(vein(toggle, DensityUpgrade.one("minecraft:negate", toggle), ridged, gap, -60, -8, "deepslate_iron_ore", "raw_iron_block", "tuff"))
                .add(surface));
    }

    /** @param strength how much of this ore there is, 0.4 at the edge of a vein and more inside */
    private static Json vein(Json toggle, Json strength, Json ridged, Json gap, int minY, int maxY, String ore, String raw, String filler) {
        Json height = DensityUpgrade.gradient(Json.of(minY - 1), Json.of(maxY + 1), Json.of(minY - 1F), Json.of(maxY + 1F));
        Json toEdge = DensityUpgrade.two("minecraft:min", DensityUpgrade.two("minecraft:sub", Json.of((float) maxY), height),
                DensityUpgrade.two("minecraft:sub", height, Json.of((float) minY)));
        Json clamped = clamp(toEdge, 0F, 20F);
        Json thinning = DensityUpgrade.two("minecraft:sub", DensityUpgrade.two("minecraft:mul", clamped, Json.of(0.01F)), Json.of(0.2F));
        Json inside = DensityUpgrade.two("minecraft:add", DensityUpgrade.two("minecraft:sub", strength, Json.of(0.4F)), thinning);
        Json chance = where(height, minY, maxY + 1F, where(ridged, -ANY, 0F, where(inside, 0F, ANY, Json.of(0.7F))));
        Json richness = DensityUpgrade.two("minecraft:sub", clamp(DensityUpgrade.one("minecraft:abs", toggle), 0.4F, 0.6F), Json.of(0.3F));
        return Json.typed("minecraft:ore_vein").with("density", chance).with("richness", richness).with("filler_gap", gap)
                .with("ore_block", Json.of("minecraft:" + ore)).with("raw_ore_block", Json.of("minecraft:" + raw))
                .with("filler_block", Json.of("minecraft:" + filler)).with("raw_ore_chance", Json.of(0.02F));
    }

    private static Json where(Json input, float min, float max, Json then) {
        return DensityUpgrade.choice(input, Json.of(min), Json.of(max), then, Json.of(-1F));
    }

    private static Json clamp(Json input, float min, float max) {
        return DensityUpgrade.one("minecraft:clamp", input).with("min", Json.of(min)).with("max", Json.of(max));
    }
}
