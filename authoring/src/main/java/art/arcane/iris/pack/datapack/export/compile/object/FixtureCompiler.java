package art.arcane.iris.pack.datapack.export.compile.object;

import art.arcane.iris.pack.datapack.export.TemplateCell;
import art.arcane.iris.pack.datapack.export.TileEntityNbt;
import art.arcane.iris.pack.datapack.export.VanillaBlockState;
import art.arcane.iris.pack.datapack.export.VanillaResourceIdentifier;
import art.arcane.iris.pack.datapack.export.ir.ExportDiagnostic;
import art.arcane.iris.pack.datapack.export.ir.ExportLimit;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.FixtureTiles;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.iris.world.entity.EntityColor;
import art.arcane.iris.world.entity.IrisEntity;
import art.arcane.iris.world.entity.IrisEntitySpawn;
import art.arcane.iris.world.entity.IrisMarker;
import art.arcane.iris.world.entity.IrisSpawner;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeSet;
import java.util.regex.Pattern;

/** Turns what the blocks of a recipe hold into the block entities and entities a structure template can carry. */
public final class FixtureCompiler {
    private static final Pattern COLOR_CODES = Pattern.compile("[&\u00a7][0-9a-fA-Fk-oK-OrRxX]");
    private static final int BABY_AGE = -24000;

    private final IrisData data;
    private final LootCompiler loot;

    public FixtureCompiler(IrisData data, LootCompiler loot) {
        this.data = data;
        this.loot = loot;
    }

    /** The block entity of a block that holds something; empty when it holds nothing a template can carry. */
    public Optional<CompoundTag> tile(VanillaBlockState state, ObjectFixture fixture, String resource, List<ExportDiagnostic> diagnostics) {
        KMap<String, Object> tile = FixtureTiles.exported(fixture, loot.oneOf(fixture.loot(), resource, diagnostics).orElse(null));
        if (tile.isEmpty()) {
            return Optional.empty();
        }
        Optional<CompoundTag> nbt = TileEntityNbt.toNbt(state.name(), tile);
        if (nbt.isEmpty()) {
            diagnostics.add(new ExportDiagnostic(ExportLimit.TILE_ENTITY, resource,
                    state.name() + " has no vanilla block entity, so what it holds is not exported"));
        }
        return nbt;
    }

    /**
     * What a marker on a block spawns when its chunk is first visited, standing on the block. A template keeps one draw
     * of it.
     *
     * @param block where the block is
     * @param state what the block is, for what takes its color from it
     */
    public List<CompoundTag> inhabitants(String marker, TemplateCell block, VanillaBlockState state, String resource,
                                         List<ExportDiagnostic> diagnostics) {
        IrisMarker definition = data == null ? null : data.getMarkerLoader().load(marker, false);
        TreeSet<String> keys = new TreeSet<>();
        if (definition != null) {
            definition.getSpawners().forEach(key -> {
                if (key != null && !key.isBlank()) {
                    keys.add(key);
                }
            });
        }
        List<IrisSpawner> spawners = new ArrayList<>();
        for (String key : keys) {
            IrisSpawner spawner = data.getSpawnerLoader().load(key, false);
            if (spawner != null && !spawner.isCompatExcluded()) {
                spawners.add(spawner);
            }
        }
        if (spawners.stream().anyMatch(spawner -> !spawner.getSpawns().isEmpty())) {
            lost(marker, "what keeps spawning at it", resource, diagnostics);
        }
        if (spawners.isEmpty()) {
            return List.of();
        }
        RNG random = new RNG(ContentIds.seed(marker + "@" + block));
        List<IrisEntitySpawn> pool = spawners.get(random.i(spawners.size())).getInitialSpawns();
        if (pool.isEmpty()) {
            return List.of();
        }
        IrisEntitySpawn spawn = drawn(pool, random);
        IrisEntity entity = data.getEntityLoader().load(spawn.getEntity(), false);
        Optional<CompoundTag> nbt = entity == null ? Optional.empty() : entity(entity, state);
        if (nbt.isEmpty()) {
            lost(marker, "entity " + spawn.getEntity() + ", which is not a Minecraft one", resource, diagnostics);
            return List.of();
        }
        List<String> traits = lostTraits(entity);
        if (!traits.isEmpty()) {
            lost(marker, "the " + String.join(", ", traits) + " of entity " + spawn.getEntity(), resource, diagnostics);
        }
        int fewest = Math.max(1, Math.min(spawn.getMinSpawns(), spawn.getMaxSpawns()));
        int count = fewest + random.i(Math.max(fewest, Math.max(spawn.getMinSpawns(), spawn.getMaxSpawns())) - fewest + 1);
        return Collections.nCopies(count, nbt.get());
    }

    private static void lost(String marker, String what, String resource, List<ExportDiagnostic> diagnostics) {
        diagnostics.add(new ExportDiagnostic(ExportLimit.CUSTOM_ENTITY, resource,
                "Marker '" + marker + "' does not export " + what));
    }

    private static IrisEntitySpawn drawn(List<IrisEntitySpawn> pool, RNG random) {
        double total = 0;
        for (IrisEntitySpawn spawn : pool) {
            total += 1D / Math.max(1, spawn.getRarity());
        }
        double left = random.d() * total;
        for (IrisEntitySpawn spawn : pool) {
            left -= 1D / Math.max(1, spawn.getRarity());
            if (left < 0) {
                return spawn;
            }
        }
        return pool.getLast();
    }

    private static Optional<CompoundTag> entity(IrisEntity entity, VanillaBlockState block) {
        if (entity.getType() == null || entity.getSpecialType() != null && !entity.getSpecialType().isBlank()) {
            return Optional.empty();
        }
        String lowered = entity.getType().trim().toLowerCase(Locale.ROOT);
        String type = lowered.indexOf(':') < 0 ? "minecraft:" + lowered : lowered;
        if (!type.startsWith("minecraft:") || !VanillaResourceIdentifier.validIdentifier(type) || type.equals("minecraft:unknown")) {
            return Optional.empty();
        }
        CompoundTag nbt = new CompoundTag();
        nbt.putString("id", type);
        // It stands in for a spawn that comes with the chunk, which must not be gone before a player gets there.
        nbt.putBoolean("PersistenceRequired", true);
        if (entity.getCustomName() != null && !entity.getCustomName().isBlank()) {
            nbt.putString("CustomName", COLOR_CODES.matcher(entity.getCustomName()).replaceAll(""));
            nbt.putBoolean("CustomNameVisible", entity.isCustomNameVisible());
        }
        flag(nbt, "NoAI", !entity.isAi() || !entity.isAware());
        flag(nbt, "Glowing", entity.isGlowing());
        flag(nbt, "NoGravity", !entity.isGravity());
        flag(nbt, "Invulnerable", entity.isInvulnerable());
        flag(nbt, "Silent", entity.isSilent());
        flag(nbt, "CanPickUpLoot", entity.isPickupItems());
        if (entity.isBaby()) {
            nbt.putBoolean("IsBaby", true);
            nbt.putInt("Age", BABY_AGE);
        }
        EntityDyes.put(nbt, type, EntityColor.of(entity.getColor(), List.of(block.name())));
        Cushions.attach(nbt, type);
        return Optional.of(nbt);
    }

    private static void flag(CompoundTag nbt, String name, boolean set) {
        if (set) {
            nbt.putBoolean(name, true);
        }
    }

    private static List<String> lostTraits(IrisEntity entity) {
        List<String> traits = new ArrayList<>();
        if (entity.getHelmet() != null || entity.getChestplate() != null || entity.getLeggings() != null || entity.getBoots() != null
                || entity.getMainHand() != null || entity.getOffHand() != null) {
            traits.add("equipment");
        }
        if (!entity.getPassengers().isEmpty()) {
            traits.add("passengers");
        }
        if (!entity.getAttributes().isEmpty()) {
            traits.add("attributes");
        }
        if (!entity.getLoot().getTables().isEmpty()) {
            traits.add("drops");
        }
        if (!entity.getRawCommands().isEmpty()) {
            traits.add("commands");
        }
        return traits;
    }
}
