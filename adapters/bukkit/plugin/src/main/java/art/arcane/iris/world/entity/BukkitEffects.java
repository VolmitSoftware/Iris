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
 */package art.arcane.iris.world.entity;

import art.arcane.iris.command.IrisCommandRegistry;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.platform.bukkit.BukkitWorld;
import art.arcane.iris.platform.registry.RegistryUtil;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.world.task.Scheduler;
import art.arcane.volmlib.util.math.RNG;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Plays a pack {@link IrisEffect} on a Bukkit player: sound, particles, commands and potion.
 */
public final class BukkitEffects {
    private static final Set<String> UNKNOWN_SOUND_CATEGORIES = ConcurrentHashMap.newKeySet();
    private static final Map<String, Optional<Particle>> PARTICLES_BY_KEY = new ConcurrentHashMap<>();
    private static final Map<String, Optional<Sound>> SOUNDS_BY_KEY = new ConcurrentHashMap<>();
    private static final Map<String, PotionEffectType> POTION_TYPES_BY_KEY = new ConcurrentHashMap<>();

    private BukkitEffects() {
    }

    public static void apply(IrisEffect effect, Player player, Engine engine) {
        if (!effect.shouldApplyNow(PackRuntime.of(engine))) {
            return;
        }

        runOnPlayer(player, () -> play(effect, player));
    }

    public static void apply(IrisEffect effect, Entity p, PackRuntime runtime) {
        if (!effect.shouldApplyNow(runtime)) {
            return;
        }

        Scheduler.runEntity(p, () -> playAround(effect, p));
    }

    private static void playAround(IrisEffect effect, Entity p) {
        Sound soundType = sound(effect);
        Particle particleType = particle(effect);
        SoundCategory category = soundType == null ? null : resolveSoundCategory(effect);
        if (category != null) {
            int soundDistance = effect.getSoundDistance();
            Location part = p.getLocation().clone().add(RNG.r.i(-soundDistance, soundDistance), RNG.r.i(-soundDistance, soundDistance), RNG.r.i(-soundDistance, soundDistance));
            p.getWorld().playSound(part, soundType, category, (float) effect.getVolume(), (float) RNG.r.d(effect.getMinPitch(), effect.getMaxPitch()));
        }

        if (particleType == null) {
            return;
        }

        Location part = p.getLocation().clone().add(0, 0.25, 0).add(new Vector(1, 1, 1).multiply(RNG.r.d())).subtract(new Vector(1, 1, 1).multiply(RNG.r.d()));
        part.add(RNG.r.d(), 0, RNG.r.d());
        double particleAltX = effect.getParticleAltX();
        double particleAltY = effect.getParticleAltY();
        double particleAltZ = effect.getParticleAltZ();
        if (effect.getExtra() != 0) {
            p.getWorld().spawnParticle(particleType, part.getX(), part.getY() + RNG.r.i(effect.getParticleOffset()),
                    part.getZ(),
                    effect.getParticleCount(),
                    effect.isRandomAltX() ? RNG.r.d(-particleAltX, particleAltX) : particleAltX,
                    effect.isRandomAltY() ? RNG.r.d(-particleAltY, particleAltY) : particleAltY,
                    effect.isRandomAltZ() ? RNG.r.d(-particleAltZ, particleAltZ) : particleAltZ,
                    effect.getExtra());
        } else {
            p.getWorld().spawnParticle(particleType, part.getX(), part.getY() + RNG.r.i(effect.getParticleOffset()), part.getZ(),
                    effect.getParticleCount(),
                    effect.isRandomAltX() ? RNG.r.d(-particleAltX, particleAltX) : particleAltX,
                    effect.isRandomAltY() ? RNG.r.d(-particleAltY, particleAltY) : particleAltY,
                    effect.isRandomAltZ() ? RNG.r.d(-particleAltZ, particleAltZ) : particleAltZ);
        }
    }

    private static void runOnPlayer(Player player, Runnable task) {
        Scheduler.runEntity(player, task);
    }

    private static void play(IrisEffect effect, Player p) {
        Sound soundType = sound(effect);
        Particle particleType = particle(effect);
        SoundCategory category = soundType == null ? null : resolveSoundCategory(effect);
        if (category != null) {
            int soundDistance = effect.getSoundDistance();
            Location part = p.getLocation().clone().add(RNG.r.i(-soundDistance, soundDistance), RNG.r.i(-soundDistance, soundDistance), RNG.r.i(-soundDistance, soundDistance));
            p.playSound(part, soundType, category, (float) effect.getVolume(), (float) RNG.r.d(effect.getMinPitch(), effect.getMaxPitch()));
        }

        if (particleType != null) {
            Location part = p.getLocation().clone().add(p.getLocation().getDirection().clone().multiply(RNG.r.i(effect.getParticleDistance()) + effect.getParticleAway())).clone().add(p.getLocation().getDirection().clone().rotateAroundY(Math.toRadians(90)).multiply(RNG.r.d(-effect.getParticleDistanceWidth(), effect.getParticleDistanceWidth())));

            applyParticles(effect, p, particleType, part);
        }

        IrisCommandRegistry commandRegistry = effect.getCommandRegistry();
        if (commandRegistry != null) {
            commandRegistry.run(new BukkitWorld(p.getWorld()), () -> commandOrigin(p));
        }

        if (effect.getPotionStrength() > -1) {
            applyPotion(effect, p);
        }
    }

    private static IrisCommandRegistry.CommandOrigin commandOrigin(Player player) {
        Location location = player.getLocation();
        return new IrisCommandRegistry.CommandOrigin(location.getX(), location.getY(), location.getZ());
    }

    private static void applyPotion(IrisEffect effect, Player p) {
        PotionEffectType type = potionType(effect);
        if (p.hasPotionEffect(type)) {
            PotionEffect e = p.getPotionEffect(type);
            if (e != null && e.getAmplifier() > effect.getPotionStrength()) {
                return;
            }

            p.removePotionEffect(type);
        }

        int potionTicksMax = effect.getPotionTicksMax();
        int potionTicksMin = effect.getPotionTicksMin();
        p.addPotionEffect(new PotionEffect(type,
                RNG.r.i(Math.min(potionTicksMax, potionTicksMin),
                        Math.max(potionTicksMax, potionTicksMin)),
                effect.getPotionStrength(),
                true, false, false));
    }

    static void applyParticles(IrisEffect effect, Player player, Particle particle, Location location) {
        World world = location.getWorld();
        if (Scheduler.isOwnedByCurrentRegion(world, location.getBlockX() >> 4, location.getBlockZ() >> 4)) {
            sampleParticleSurface(effect, player, particle, location);
        } else {
            Scheduler.runAt(location, () -> sampleParticleSurface(effect, player, particle, location));
        }
    }

    private static void sampleParticleSurface(IrisEffect effect, Player player, Particle particle, Location location) {
        World world = location.getWorld();
        if (!world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) {
            return;
        }
        location.setY(world.getHighestBlockYAt(location.getBlockX(), location.getBlockZ(), HeightMap.OCEAN_FLOOR) + 1);
        location.add(RNG.r.d(), 0, RNG.r.d());
        runOnPlayer(player, () -> emitParticles(effect, player, particle, location));
    }

    private static void emitParticles(IrisEffect effect, Player player, Particle particle, Location location) {
        if (player.getWorld() != location.getWorld()) {
            return;
        }
        double particleAltX = effect.getParticleAltX();
        double particleAltY = effect.getParticleAltY();
        double particleAltZ = effect.getParticleAltZ();
        double xOffset = effect.isRandomAltX() ? RNG.r.d(-particleAltX, particleAltX) : particleAltX;
        double yOffset = effect.isRandomAltY() ? RNG.r.d(-particleAltY, particleAltY) : particleAltY;
        double zOffset = effect.isRandomAltZ() ? RNG.r.d(-particleAltZ, particleAltZ) : particleAltZ;
        if (effect.getExtra() != 0) {
            player.spawnParticle(particle, location.getX(), location.getY() + RNG.r.i(effect.getParticleOffset()),
                    location.getZ(), effect.getParticleCount(), xOffset, yOffset, zOffset, effect.getExtra());
        } else {
            player.spawnParticle(particle, location.getX(), location.getY() + RNG.r.i(effect.getParticleOffset()),
                    location.getZ(), effect.getParticleCount(), xOffset, yOffset, zOffset);
        }
    }

    static Particle particle(IrisEffect effect) {
        String key = effect.getParticleEffectKey();
        if (key == null) {
            return null;
        }
        return PARTICLES_BY_KEY.computeIfAbsent(key, k -> Optional.ofNullable(resolveKeyed(Particle.class, k))).orElse(null);
    }

    static Sound sound(IrisEffect effect) {
        String key = effect.getSoundKey();
        if (key == null) {
            return null;
        }
        return SOUNDS_BY_KEY.computeIfAbsent(key, k -> Optional.ofNullable(resolveKeyed(Sound.class, k))).orElse(null);
    }

    static SoundCategory bukkitSoundCategory(String key) {
        return switch (key) {
            case "master" -> SoundCategory.MASTER;
            case "music" -> SoundCategory.MUSIC;
            case "record" -> SoundCategory.RECORDS;
            case "weather" -> SoundCategory.WEATHER;
            case "block" -> SoundCategory.BLOCKS;
            case "hostile" -> SoundCategory.HOSTILE;
            case "neutral" -> SoundCategory.NEUTRAL;
            case "player" -> SoundCategory.PLAYERS;
            case "ambient" -> SoundCategory.AMBIENT;
            case "voice" -> SoundCategory.VOICE;
            case "ui" -> SoundCategory.UI;
            default -> null;
        };
    }

    private static SoundCategory resolveSoundCategory(IrisEffect effect) {
        String key = effect.getSoundCategoryKey();
        SoundCategory category = bukkitSoundCategory(key);
        if (category == null && UNKNOWN_SOUND_CATEGORIES.add(key)) {
            IrisLogging.warn("Unknown sound category: \"" + key + "\".");
        }
        return category;
    }

    private static <T> T resolveKeyed(Class<T> type, String key) {
        NamespacedKey namespacedKey = NamespacedKey.fromString(key);
        return namespacedKey == null ? null : RegistryUtil.lookup(type).get(namespacedKey);
    }

    static PotionEffectType potionType(IrisEffect effect) {
        String key = effect.getPotionEffect();
        if (key == null || key.isEmpty()) {
            return PotionEffectType.LUCK;
        }
        return POTION_TYPES_BY_KEY.computeIfAbsent(key, BukkitEffects::resolvePotionType);
    }

    private static PotionEffectType resolvePotionType(String key) {
        try {
            PotionEffectType resolved = PotionEffectTypes.resolve(key);
            if (resolved != null) {
                return resolved;
            }
        } catch (Exception e) {
            IrisLogging.reportError(e);
        }

        if (PotionEffectTypes.shouldWarn(key)) {
            IrisLogging.warn("Unknown Potion Effect Type: \"" + key + "\". Valid types: " + PotionEffectTypes.knownTypesList());
        }

        return PotionEffectType.LUCK;
    }
}
