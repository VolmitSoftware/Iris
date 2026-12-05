/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.world.entity;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.volmlib.nativelib.entity.NativeEntityOptions;
import art.arcane.volmlib.nativelib.entity.NativeEntityType;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformRegistries;

import art.arcane.iris.command.IrisCommand;
import art.arcane.iris.generation.decoration.IrisSurface;
import art.arcane.iris.world.loot.InventorySlotType;
import art.arcane.iris.world.loot.IrisLoot;
import art.arcane.iris.world.loot.IrisLootReference;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.iris.world.loot.LootInventoryScramble;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.integration.ExternalDataService;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.placement.LootResolver;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.RegistryListEntityType;
import art.arcane.iris.pack.schema.annotation.RegistryListSpecialEntity;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.platform.registry.RegistryUtil;
import art.arcane.iris.platform.bukkit.BukkitWorld;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.volmlib.util.math.M;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.iris.platform.bukkit.plugin.Chunks;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.scheduling.PrecisionStopwatch;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attributable;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Panda;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Panda.Gene;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootContext;
import org.bukkit.loot.LootTable;
import org.bukkit.loot.Lootable;
import org.bukkit.util.Vector;

import java.util.Collection;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static art.arcane.iris.platform.registry.Particles.ITEM;

@SuppressWarnings("ALL")
@Accessors(chain = true)
@NoArgsConstructor

@Description("Represents an iris entity.")
@Data
@EqualsAndHashCode(callSuper = false)
public class IrisEntity extends IrisRegistrant implements NativeEntityOptions {
    private static final int PASSENGER_SEED = 234858;
    private static final int LEASH_HOLDER_SEED = 234548;
    private static final int RISE_DEPTH_BLOCKS = 5;
    private static final int RISE_MAXIMUM_TICKS = 100;
    private static final double RISE_STEP_BLOCKS = 0.1;
    private static final int RISE_NO_DAMAGE_TICKS = 100_000;
    private static final double RISE_SOUND_CHANCE = 0.2;

    @Required
    @RegistryListEntityType
    @Description("The namespaced key of the entity type to spawn, such as minecraft:zombie or alexsmobs:grizzly_bear. To spawn a mob from another plugin or provider, set this type to unknown and define the special type.")
    private String type = null;

    @Description("The SpawnReason name to spawn the entity with, such as NATURAL or COMMAND.")
    private String reason = null;

    @Description("The custom name of this entity")
    private String customName = "";

    @Description("Should the name on this entity be visible even if you arent looking at it.")
    private boolean customNameVisible = false;

    @Description("If this entity type is a mob, should it be aware of it's surroundings & interact with the world.")
    private boolean aware = true;

    @Description("If this entity type is a creature, should it have ai goals.")
    private boolean ai = true;

    @Description("Should this entity be glowing")
    private boolean glowing = false;

    @Description("Should gravity apply to this entity")
    private boolean gravity = true;

    @Description("When an entity is invulnerable it can only be damaged by players increative mode.")
    private boolean invulnerable = false;

    @Description("When an entity is silent it will not produce any sound.")
    private boolean silent = false;

    @Description("Should this entity be allowed to pickup items")
    private boolean pickupItems = false;

    @Description("Allow normal distance despawning. keepEntity and world.forcePersistEntities override this setting.")
    private boolean removable = true;

    @Description("Entity helmet equipment")
    private IrisLoot helmet = null;

    @Description("Entity chestplate equipment")
    private IrisLoot chestplate = null;

    @Description("Entity boots equipment")
    private IrisLoot boots = null;

    @Description("Entity leggings equipment")
    private IrisLoot leggings = null;

    @Description("Entity main hand equipment")
    private IrisLoot mainHand = null;

    @Description("Entity off hand equipment")
    private IrisLoot offHand = null;

    @Description("Make other entities ride this entity")
    @ArrayType(min = 1, type = IrisEntity.class)
    private KList<IrisEntity> passengers = new KList<>();

    @Description("Attribute modifiers for this entity")
    @ArrayType(min = 1, type = IrisAttributeModifier.class)
    private KList<IrisAttributeModifier> attributes = new KList<>();

    @Description("Loot tables for drops. Only the tables list is honored for entities; mode and multiplier are ignored, and the tables replace vanilla drops entirely.")
    private IrisLootReference loot = new IrisLootReference();

    @Description("If specified, this entity will be leashed by this entity. I.e. THIS ENTITY Leashed by SPECIFIED. This has no effect on EnderDragons, Withers, Players, or Bats.Non-living entities excluding leashes will not persist as leashholders.")
    private IrisEntity leashHolder = null;

    @Description("If specified, this entity will spawn with an effect")
    private IrisEffect spawnEffect = null;

    @Description("Simply moves the entity from below the surface slowly out of the ground as a spawn-in effect")
    private boolean spawnEffectRiseOutOfGround = false;

    @Description("The main gene for a panda if the entity type is a panda. One of NORMAL, LAZY, WORRIED, PLAYFUL, BROWN, WEAK or AGGRESSIVE.")
    private String pandaMainGene = null;

    @Description("The hidden gene for a panda if the entity type is a panda. One of NORMAL, LAZY, WORRIED, PLAYFUL, BROWN, WEAK or AGGRESSIVE.")
    private String pandaHiddenGene = null;

    @Description("The this entity is ageable, set it's baby status")
    private boolean baby = false;

    @Description("If the entity should never be culled.")
    private boolean keepEntity = false;

    @Description("The surface type to spawn this mob on")
    private IrisSurface surface = IrisSurface.LAND;

    @RegistryListSpecialEntity
    @Description("Create a mob from another plugin, such as Mythic Mobs. Should be in the format of a namespace of PluginName:MobName")
    private String specialType = "";

    @Description("Set to true if you want to apply all of the settings here to the mob, even though an external plugin has already done so.")
    private boolean applySettingsToCustomMobAnyways = false;

    @ArrayType(min = 1, type = IrisCommand.class)
    @Description("Run raw commands when this entity is spawned. Use {x}, {y}, and {z} for location. /summon pig {x} {y} {z}")
    private KList<IrisCommand> rawCommands = new KList<>();

    public String spawnCategory() {
        IrisPlatform platform = IrisPlatforms.getOrNull();
        if (platform == null || type == null || type.isBlank()) {
            return "misc";
        }
        PlatformRegistries registries = platform.registries();
        NativeEntityType resolved = registries == null ? null : registries.entity(type.trim().toLowerCase(Locale.ROOT));
        String category = resolved == null ? null : resolved.spawnCategory();
        return category == null || category.isBlank() ? "misc" : category;
    }

    void applyPersistence(Entity entity, boolean forcePersistence) {
        boolean persistent = keepEntity || forcePersistence;
        entity.setPersistent(true);
        if (entity instanceof LivingEntity living) {
            living.setRemoveWhenFarAway(removable && !persistent);
        }
    }

    public EntityType getBukkitType() {
        if (type == null || type.isBlank()) {
            return EntityType.UNKNOWN;
        }

        NamespacedKey key = NamespacedKey.fromString(type.trim().toLowerCase(Locale.ROOT));

        if (key == null) {
            return EntityType.UNKNOWN;
        }

        EntityType entityType = RegistryUtil.lookup(EntityType.class).get(key);
        return entityType == null ? EntityType.UNKNOWN : entityType;
    }

    public CreatureSpawnEvent.SpawnReason getBukkitReason() {
        if (reason == null || reason.isBlank()) {
            return CreatureSpawnEvent.SpawnReason.NATURAL;
        }

        try {
            return CreatureSpawnEvent.SpawnReason.valueOf(reason.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return CreatureSpawnEvent.SpawnReason.NATURAL;
        }
    }

    public Gene getBukkitPandaMainGene() {
        return resolveGene(pandaMainGene);
    }

    public Gene getBukkitPandaHiddenGene() {
        return resolveGene(pandaHiddenGene);
    }

    private static Gene resolveGene(String gene) {
        if (gene == null || gene.isBlank()) {
            return Gene.NORMAL;
        }

        try {
            return Gene.valueOf(gene.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Gene.NORMAL;
        }
    }

    public Entity spawn(Engine gen, Location at) {
        return spawn(gen, at, EntitySpawnSeed.marker(gen.getSeedManager().getEntity(),
                at.getBlockX(), at.getBlockY(), at.getBlockZ()));
    }

    public Entity spawn(Engine gen, Location at, RNG rng) {
        if (!Chunks.isSafe(at)) {
            return null;
        }
        Location spawnAt = isSpawnEffectRiseOutOfGround() ? riseStartLocation(at) : at;
        Entity entity = doSpawn(spawnAt);
        if (entity == null && !Chunks.isSafe(spawnAt)) {
            return null;
        }
        if (isSpecialType() && !applySettingsToCustomMobAnyways) {
            return entity;
        }
        if (entity == null) {
            return null;
        }
        applyBaseSettings(gen, entity);
        spawnPassengers(gen, entity, spawnAt, rng);
        applyAttributes(entity, rng);
        if (entity instanceof Lootable lootable && getLoot().getTables().isNotEmpty()) {
            BukkitOps.bindLoot(this, gen, lootable, spawnAt, rng);
        }
        if (entity instanceof LivingEntity living) {
            applyLivingSettings(gen, living, spawnAt, rng);
        }
        applyTypeTraits(entity);
        if (spawnEffect != null) {
            spawnEffect.apply(entity, PackRuntime.of(gen));
        }
        runRawCommands(spawnAt);
        scheduleRiseOutOfGround(entity, spawnAt);
        return entity;
    }

    /** Where a rising entity starts: below the spawn point when a player is near enough to watch it rise. */
    private static Location riseStartLocation(Location at) {
        AtomicReference<Location> start = new AtomicReference<>(at);
        Runnable riseStart = () -> {
            if (Chunks.hasPlayersNearby(start.get())) {
                Location spawn = start.get().clone();
                start.set(new Location(spawn.getWorld(), spawn.getX(), spawn.getY() - RISE_DEPTH_BLOCKS, spawn.getZ()));
            }
        };
        try {
            // completeOnServerThread schedules onto the next main thread tick, so waiting on it from the main thread never returns.
            if (Bukkit.isPrimaryThread()) {
                riseStart.run();
            } else {
                Scheduler.completeOnServerThread(riseStart).get();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            IrisLogging.reportError("Iris entity spawn preparation was interrupted.", interrupted);
        } catch (ExecutionException failure) {
            IrisLogging.reportError("Iris entity spawn preparation failed.", failure);
        }
        return start.get();
    }

    // Spigot has no replacement for this Paper-deprecated API.
    @SuppressWarnings("deprecation")
    private void applyBaseSettings(Engine gen, Entity entity) {
        entity.setCustomName(getCustomName() != null ? LegacyChatColor.translateAlternateColorCodes('&', getCustomName()) : null);
        entity.setCustomNameVisible(isCustomNameVisible());
        entity.setGlowing(isGlowing());
        entity.setGravity(isGravity());
        entity.setInvulnerable(isInvulnerable());
        entity.setSilent(isSilent());
        applyPersistence(entity, gen.getEnvironment().currentSettings().getWorld().isForcePersistEntities());
    }

    private void spawnPassengers(Engine gen, Entity vehicle, Location at, RNG rng) {
        int passengerIndex = 0;
        for (IrisEntity passengerType : passengers) {
            Entity passenger = passengerType.spawn(gen, at, rng.nextParallelRNG(PASSENGER_SEED + passengerIndex++));
            if (passenger == null) {
                continue;
            }
            if (Bukkit.isPrimaryThread()) {
                vehicle.addPassenger(passenger);
            } else {
                Scheduler.runEntity(vehicle, () -> vehicle.addPassenger(passenger));
            }
        }
    }

    private void applyAttributes(Entity entity, RNG rng) {
        if (!(entity instanceof Attributable attributable)) {
            return;
        }
        for (IrisAttributeModifier modifier : getAttributes()) {
            modifier.apply(rng, attributable);
        }
    }

    private void applyLivingSettings(Engine gen, LivingEntity living, Location at, RNG rng) {
        living.setAI(isAi());
        living.setCanPickupItems(isPickupItems());
        if (getLeashHolder() != null) {
            living.setLeashHolder(getLeashHolder().spawn(gen, at, rng.nextParallelRNG(LEASH_HOLDER_SEED)));
        }
        equipIfRolled(gen, rng, getHelmet(), item -> living.getEquipment().setHelmet(item));
        equipIfRolled(gen, rng, getChestplate(), item -> living.getEquipment().setChestplate(item));
        equipIfRolled(gen, rng, getLeggings(), item -> living.getEquipment().setLeggings(item));
        equipIfRolled(gen, rng, getBoots(), item -> living.getEquipment().setBoots(item));
        equipIfRolled(gen, rng, getMainHand(), item -> living.getEquipment().setItemInMainHand(item));
        equipIfRolled(gen, rng, getOffHand(), item -> living.getEquipment().setItemInOffHand(item));
    }

    private static void equipIfRolled(Engine gen, RNG rng, IrisLoot loot, Consumer<ItemStack> slot) {
        if (loot != null && LootResolver.oneIn(rng, loot.getRarity())) {
            slot.accept(loot.get(gen.isStudio(), rng));
        }
    }

    private void applyTypeTraits(Entity entity) {
        if (entity instanceof Ageable ageable && isBaby()) {
            ageable.setBaby();
        }
        if (entity instanceof Panda panda) {
            panda.setMainGene(getBukkitPandaMainGene());
            panda.setHiddenGene(getBukkitPandaHiddenGene());
        }
        if (entity instanceof Villager villager) {
            villager.setRemoveWhenFarAway(false);
            BukkitOps.persistVillager(villager);
        }
        if (entity instanceof Mob mob) {
            mob.setAware(isAware());
        }
    }

    private void runRawCommands(Location at) {
        if (rawCommands.isEmpty()) {
            return;
        }
        NativeWorld commandWorld = new BukkitWorld(at.getWorld());
        rawCommands.forEach(command -> command.run(commandWorld, at.getBlockX(), at.getBlockY(), at.getBlockZ()));
    }

    private void scheduleRiseOutOfGround(Entity entity, Location at) {
        Scheduler.runEntity(entity, () -> {
            if (isSpawnEffectRiseOutOfGround() && entity instanceof LivingEntity living && Chunks.hasPlayersNearby(at)) {
                riseOutOfGround(entity, living, at.clone());
            }
        });
    }

    /**
     * Lifts the entity a little every tick until it stands clear of solid blocks or the rise times out. It is
     * invulnerable, still and passable while it rises, and gets its own state back however the rise ends.
     * Calls that take an Entity get the Entity-typed reference: passing the LivingEntity view would make the
     * verifier load Bukkit types when this pack type is linked on platforms without Bukkit.
     */
    private static void riseOutOfGround(Entity entity, LivingEntity living, Location start) {
        boolean originalInvulnerable = entity.isInvulnerable();
        boolean originalAi = living.hasAI();
        boolean originalCollidable = living.isCollidable();
        int originalNoDamageTicks = living.getNoDamageTicks();
        EntityRiseStamp.stamp(entity, originalInvulnerable, originalAi, originalCollidable);
        entity.setInvulnerable(true);
        living.setAI(false);
        living.setCollidable(false);
        living.setNoDamageTicks(RISE_NO_DAMAGE_TICKS);
        Runnable restore = () -> restoreRiseState(entity, living, originalInvulnerable, originalAi,
                originalCollidable, originalNoDamageTicks);
        AtomicInteger ticks = new AtomicInteger(0);
        Runnable[] step = new Runnable[1];
        step[0] = () -> {
            if (ticks.get() > RISE_MAXIMUM_TICKS || entity.isDead()) {
                restore.run();
                return;
            }
            ticks.incrementAndGet();
            if (!isBuried(entity, living)) {
                restore.run();
                return;
            }
            entity.teleport(start.add(new Vector(0, RISE_STEP_BLOCKS, 0)));
            showRiseEffects(entity, living);
            if (!Scheduler.runEntity(entity, step[0], 1, restore)) {
                restore.run();
            }
        };
        if (!Scheduler.runEntity(entity, step[0], 0, restore)) {
            restore.run();
        }
    }

    private static boolean isBuried(Entity entity, LivingEntity living) {
        return entity.getLocation().getBlock().getType().isSolid() || living.getEyeLocation().getBlock().getType().isSolid();
    }

    private static void showRiseEffects(Entity entity, LivingEntity living) {
        ItemStack itemCrackData = new ItemStack(living.getEyeLocation().clone().subtract(0, 2, 0).getBlock().getBlockData().getMaterial());
        entity.getWorld().spawnParticle(ITEM, living.getEyeLocation(), 6, 0.2, 0.4, 0.2, 0.06f, itemCrackData);
        if (M.r(RISE_SOUND_CHANCE)) {
            entity.getWorld().playSound(entity.getLocation(), Sound.BLOCK_CHORUS_FLOWER_GROW, 0.8f, 0.1f);
        }
    }

    private static void restoreRiseState(Entity entity, LivingEntity living, boolean invulnerable,
                                         boolean ai, boolean collidable, int noDamageTicks) {
        living.setNoDamageTicks(noDamageTicks);
        living.setCollidable(collidable);
        living.setAI(ai);
        entity.setInvulnerable(invulnerable);
        EntityRiseStamp.clearStamp(entity);
    }

    private Entity doSpawn(Location at) {
        if (!Chunks.isSafe(at)) {
            return null;
        }

        if (EntityType.UNKNOWN.equals(getBukkitType()) && !isSpecialType()) {
            return null;
        }

        if (!Bukkit.isPrimaryThread()) {
            // Someone called spawn (worldedit maybe?) on a non server thread
            // Due to the structure of iris, we will call it sync and busy wait until it's done.
            AtomicReference<Entity> ae = new AtomicReference<>();

            try {
                if (!Scheduler.runAt(at, () -> ae.set(doSpawn(at)))) {
                    return null;
                }
            } catch (Exception e) {
                return null;
            }
            PrecisionStopwatch p = PrecisionStopwatch.start();

            while (ae.get() == null) {
                Scheduler.sleep(25);

                if (p.getMilliseconds() > 500) {
                    return null;
                }
            }

            return ae.get();
        }

        if (isSpecialType()) {
            return IrisServices.get(ExternalDataService.class).spawnMob(at, Identifier.fromString(specialType));
        }


        return BukkitPlatform.spawnEntity(at, getBukkitType(), getBukkitReason());
    }

    public boolean isSpecialType() {
        return specialType != null && !specialType.equals("");
    }

    static final class BukkitOps {
        private static void persistVillager(Villager villager) {
            villager.setPersistent(true);
        }

        static void bindLoot(IrisEntity entity, Engine gen, Lootable l, Location finalAt, RNG rng) {
            IrisData definitions = gen.getData();
            long lootSeed = EntitySpawnSeed.entity(rng.getSeed(), -2).getSeed();
            NamespacedKey lootKey = new NamespacedKey("iris", "loot-" + Long.toUnsignedString(lootSeed, 16));
            l.setLootTable(new LootTable() {
                @Override
                public NamespacedKey getKey() {
                    return lootKey;
                }

                @Override
                public Collection<ItemStack> populateLoot(Random random, LootContext context) {
                    KList<ItemStack> items = new KList<>();

                    for (String fi : entity.getLoot().getTables()) {
                        IrisLootTable i = definitions.getLootLoader().load(fi);
                        items.addAll(i.getLoot(gen.isStudio(), gen.getSeedManager().getLoot(), InventorySlotType.STORAGE, finalAt.getWorld(), finalAt.getBlockX(), finalAt.getBlockY(), finalAt.getBlockZ()));
                    }

                    return items;
                }

                @Override
                public void fillInventory(Inventory inventory, Random random, LootContext context) {
                    for (ItemStack i : populateLoot(random, context)) {
                        inventory.addItem(i);
                    }

                    LootInventoryScramble.scramble(inventory, rng);
                }
            });
        }
    }

    @Override
    public String getFolderName() {
        return "entities";
    }

    @Override
    public String getTypeName() {
        return "Entity";
    }
}
