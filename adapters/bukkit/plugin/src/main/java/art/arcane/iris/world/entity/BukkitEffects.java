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
        Location at = p.getLocation();
        if (category != null) {
            IrisEffect.SoundEmission emission = effect.soundAround(at.getX(), at.getY(), at.getZ());
            p.getWorld().playSound(new Location(p.getWorld(), emission.x(), emission.y(), emission.z()), soundType, category,
                    emission.volume(), emission.pitch());
        }

        if (particleType == null) {
            return;
        }

        IrisEffect.ParticleEmission emission = effect.particlesAround(at.getX(), at.getY(), at.getZ());
        if (emission.extra() != 0) {
            p.getWorld().spawnParticle(particleType, emission.x(), emission.y(), emission.z(), emission.count(),
                    emission.spreadX(), emission.spreadY(), emission.spreadZ(), emission.extra());
        } else {
            p.getWorld().spawnParticle(particleType, emission.x(), emission.y(), emission.z(), emission.count(),
                    emission.spreadX(), emission.spreadY(), emission.spreadZ());
        }
    }

    private static void runOnPlayer(Player player, Runnable task) {
        Scheduler.runEntity(player, task);
    }

    private static void play(IrisEffect effect, Player p) {
        Sound soundType = sound(effect);
        Particle particleType = particle(effect);
        SoundCategory category = soundType == null ? null : resolveSoundCategory(effect);
        Location at = p.getLocation();
        if (category != null) {
            IrisEffect.SoundEmission emission = effect.soundAround(at.getX(), at.getY(), at.getZ());
            p.playSound(new Location(p.getWorld(), emission.x(), emission.y(), emission.z()), soundType, category,
                    emission.volume(), emission.pitch());
        }

        if (particleType != null) {
            Vector look = at.getDirection();
            IrisEffect.ParticleColumn column = effect.particleColumnAhead(at.getX(), at.getZ(), look.getX(), look.getZ());
            applyParticles(effect, p, particleType, new Location(at.getWorld(), column.x(), at.getY(), column.z()));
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
        IrisEffect.ParticleEmission emission = effect.particlesAtSurface(
                new IrisEffect.ParticleColumn(location.getX(), location.getZ()), location.getBlockY());
        runOnPlayer(player, () -> emitParticles(player, world, particle, emission));
    }

    private static void emitParticles(Player player, World world, Particle particle, IrisEffect.ParticleEmission emission) {
        if (player.getWorld() != world) {
            return;
        }
        if (emission.extra() != 0) {
            player.spawnParticle(particle, emission.x(), emission.y(), emission.z(), emission.count(),
                    emission.spreadX(), emission.spreadY(), emission.spreadZ(), emission.extra());
        } else {
            player.spawnParticle(particle, emission.x(), emission.y(), emission.z(), emission.count(),
                    emission.spreadX(), emission.spreadY(), emission.spreadZ());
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
