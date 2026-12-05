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

import art.arcane.iris.command.IrisCommandRegistry;

import art.arcane.iris.pack.schema.annotation.DependsOn;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListPotionEffect;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.iris.generation.runtime.PackRuntime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.Locale;

@Snippet("effect")
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("An iris effect")
@Data
public class IrisEffect {
    private static final double PARTICLE_LIFT_BLOCKS = 0.25;

    private static final String MASTER_SOUND_CATEGORY = "master";
    @RegistryListPotionEffect
    @Description("The potion effect to apply in this area")
    private String potionEffect = "";
    @Description("The particle effect to apply in the area")
    @Getter(AccessLevel.NONE)
    private String particleEffect = null;
    @DependsOn({"particleEffect"})
    @MinNumber(-32)
    @MaxNumber(32)
    @Description("Randomly offset from the surface to this surface+value")
    private int particleOffset = 0;
    @DependsOn({"particleEffect"})
    @MinNumber(-8)
    @MaxNumber(8)
    @Description("The alt x, usually represents motion if the particle count is zero. Otherwise an offset.")
    private double particleAltX = 0;
    @DependsOn({"particleEffect"})
    @MinNumber(-8)
    @MaxNumber(8)
    @Description("The alt y, usually represents motion if the particle count is zero. Otherwise an offset.")
    private double particleAltY = 0;
    @DependsOn({"particleEffect"})
    @MinNumber(-8)
    @MaxNumber(8)
    @Description("The alt z, usually represents motion if the particle count is zero. Otherwise an offset.")
    private double particleAltZ = 0;
    @DependsOn({"particleEffect"})
    @Description("Randomize the altX by -altX to altX")
    private boolean randomAltX = true;
    @DependsOn({"particleEffect"})
    @Description("Randomize the altY by -altY to altY")
    private boolean randomAltY = false;
    @DependsOn({"particleEffect"})
    @Description("Randomize the altZ by -altZ to altZ")
    private boolean randomAltZ = true;
    @Description("The sound to play")
    @Getter(AccessLevel.NONE)
    private String sound = null;
    @DependsOn({"sound"})
    @MinNumber(0)
    @MaxNumber(512)
    @Description("The max distance from the player the sound will play")
    private int soundDistance = 12;
    @DependsOn({"sound", "maxPitch"})
    @MinNumber(0.01)
    @MaxNumber(1.99)
    @Description("The minimum sound pitch")
    private double minPitch = 0.5D;
    @DependsOn({"sound", "minVolume"})
    @MinNumber(0.01)
    @MaxNumber(1.99)
    @Description("The max sound pitch")
    private double maxPitch = 1.5D;
    @DependsOn({"sound"})
    @MinNumber(0.001)
    @MaxNumber(512)
    @Description("The sound volume.")
    private double volume = 1.5D;
    @DependsOn({"sound"})
    @Description("The sound category the sound plays in, which picks the client volume slider that controls it: master, music, record, weather, block, hostile, neutral, player, ambient, voice or ui.")
    private String soundCategory = MASTER_SOUND_CATEGORY;
    @DependsOn({"particleEffect"})
    @MinNumber(0)
    @MaxNumber(512)
    @Description("The particle count. Try setting to zero for using the alt xyz to a motion value instead of an offset")
    private int particleCount = 0;
    @DependsOn({"particleEffect"})
    @MinNumber(0)
    @MaxNumber(64)
    @Description("How far away from the player particles can play")
    private int particleDistance = 20;
    @DependsOn({"particleEffect"})
    @MinNumber(0)
    @MaxNumber(128)
    @Description("How wide the particles can play (player's view left and right) RADIUS")
    private int particleDistanceWidth = 24;
    @DependsOn({"particleEffect"})
    @Description("An extra value for some particles... Which bukkit doesn't even document.")
    private double extra = 0;
    @DependsOn({"potionEffect"})
    @MinNumber(-1)
    @MaxNumber(1024)
    @Description("The Potion Strength or -1 to disable")
    private int potionStrength = -1;
    @DependsOn({"potionEffect", "potionTicksMin"})
    @MinNumber(1)
    @Description("The max time the potion will last for")
    private int potionTicksMax = 155;
    @DependsOn({"potionEffect", "potionTicksMax"})
    @MinNumber(1)
    @Description("The min time the potion will last for")
    private int potionTicksMin = 75;
    @Required
    @MinNumber(0)
    @Description("The effect interval in milliseconds")
    private int interval = 150;
    @DependsOn({"particleEffect"})
    @MinNumber(0)
    @MaxNumber(16)
    @Description("The effect distance start away")
    private int particleAway = 5;
    @Required
    @MinNumber(1)
    @Description("The chance is 1 in CHANCE per interval")
    private int chance = 50;
    @Description("Run commands, with configurable location parameters")
    private IrisCommandRegistry commandRegistry = null;

    public boolean canTick(PackRuntime runtime) {
        return runtime.effectLatch(this).flip();
    }

    public boolean shouldApplyNow(PackRuntime runtime) {
        return canTick(runtime) && RNG.r.nextInt(chance) == 0;
    }

    public String getParticleEffectKey() {
        return particleEffect;
    }

    public String getSoundKey() {
        return sound;
    }

    public String getSoundCategoryKey() {
        return soundCategory == null || soundCategory.isBlank() ? MASTER_SOUND_CATEGORY : soundCategory.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Where and how loud the sound plays around a listener at the given position.
     */
    public SoundEmission soundAround(double x, double y, double z) {
        return new SoundEmission(
                x + RNG.r.i(-soundDistance, soundDistance),
                y + RNG.r.i(-soundDistance, soundDistance),
                z + RNG.r.i(-soundDistance, soundDistance),
                (float) volume,
                (float) RNG.r.d(minPitch, maxPitch));
    }

    /**
     * The column the particles rise from: somewhere ahead of a viewer looking along {@code lookX, lookZ}, spread
     * sideways. The look vector is the full one, so it shortens as the viewer looks up or down.
     */
    public ParticleColumn particleColumnAhead(double x, double z, double lookX, double lookZ) {
        double forward = RNG.r.i(particleDistance) + particleAway;
        double sideways = RNG.r.d(-particleDistanceWidth, particleDistanceWidth);
        return new ParticleColumn(x + lookX * forward + lookZ * sideways, z + lookZ * forward - lookX * sideways);
    }

    /**
     * The particles at the surface of a column, which is the y above its highest non-fluid block.
     */
    public ParticleEmission particlesAtSurface(ParticleColumn column, int surfaceY) {
        double jitterX = RNG.r.d();
        double jitterZ = RNG.r.d();
        return particles(column.x() + jitterX, surfaceY + RNG.r.i(particleOffset), column.z() + jitterZ);
    }

    /**
     * The particles around an entity at the given position.
     */
    public ParticleEmission particlesAround(double x, double y, double z) {
        double addition = RNG.r.d();
        double subtraction = RNG.r.d();
        double jitterX = RNG.r.d();
        double jitterZ = RNG.r.d();
        double shift = addition - subtraction;
        return particles(x + shift + jitterX, y + PARTICLE_LIFT_BLOCKS + shift + RNG.r.i(particleOffset), z + shift + jitterZ);
    }

    private ParticleEmission particles(double x, double y, double z) {
        return new ParticleEmission(x, y, z, particleCount, spread(particleAltX, randomAltX),
                spread(particleAltY, randomAltY), spread(particleAltZ, randomAltZ), extra);
    }

    private static double spread(double alt, boolean random) {
        return random ? RNG.r.d(-alt, alt) : alt;
    }

    public record SoundEmission(double x, double y, double z, float volume, float pitch) {
    }

    public record ParticleColumn(double x, double z) {
        public int blockX() {
            return (int) Math.floor(x);
        }

        public int blockZ() {
            return (int) Math.floor(z);
        }
    }

    /**
     * @param spreadX the particles' x offset, or their motion when the count is zero; likewise y and z
     */
    public record ParticleEmission(double x, double y, double z, int count, double spreadX, double spreadY, double spreadZ, double extra) {
    }
}
