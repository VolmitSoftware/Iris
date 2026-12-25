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

package art.arcane.iris.generation.cave;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.volmlib.util.documentation.Description;
import com.google.gson.GsonBuilder;
import lombok.EqualsAndHashCode;
import lombok.Setter;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/**
 * One kind of cave, a file of a pack's {@code caves/} folder that dimensions, regions and biomes list under
 * {@code caves}. It carves tunnels, caverns or both, within a depth range and under the surface rules it sets. Every
 * number that shapes the cave is a {@link CaveValue}, so it may vary across the world.
 */
@Setter
@EqualsAndHashCode(callSuper = false)
@Description("A reusable noise profile or a combination of tunnels and caverns.")
public final class IrisCave extends IrisRegistrant {
    /** Without a style, a value of the whole cave changes over about this many blocks. */
    public static final int VALUE_CHANGE_BLOCKS = 256;
    static final String FOLDER_NAME = "caves";

    @Description("Winding tunnels. Leave out for a cave without tunnels.")
    private CaveTunnel tunnel;

    @Description("Large open rooms. Leave out for a cave without caverns.")
    private CaveCavern cavern;

    @Description("World Y range this cave occurs in. Leave out to allow every height.")
    private CaveDepth depth;

    @MinNumber(0)
    @MaxNumber(128)
    @Description("Blocks over which the cave narrows to nothing at both ends of its depth range, 0 to 128. A range changes over about "
            + VALUE_CHANGE_BLOCKS + " blocks.")
    private CaveValue fade = CaveValue.of(12);

    @MinNumber(0)
    @MaxNumber(128)
    @Description("Blocks of rock kept between the cave and the surface, 0 to 128. Ignored when opensToSurface is set. A range changes over about "
            + VALUE_CHANGE_BLOCKS + " blocks.")
    private CaveValue surfaceClearance = CaveValue.of(8);

    @MinNumber(0)
    @MaxNumber(128)
    @Description("Blocks over which the cave closes under the rock it keeps, instead of ending in a flat ceiling, 0 to 128. Ignored where it opens to the surface. A range changes over about "
            + VALUE_CHANGE_BLOCKS + " blocks.")
    private CaveValue ceilingFade = CaveValue.of(8);

    @Description("Let the cave cut through the surface, which makes entrances wherever it reaches the top.")
    private boolean opensToSurface = false;

    @RegistryListResource(IrisBiome.class)
    @Description("Cave biome that paints this cave's walls. Leave out to use the cave biome of the place.")
    private String biome = "";

    @Description("Allow fluid pockets up to fluidLevel. Use fluid to choose their contents.")
    private boolean allowFluid = false;

    @MinNumber(0)
    @MaxNumber(64)
    @Description("Minimum depth below the surface before this cave may hold fluid.")
    private int fluidMinDepthBelowSurface = 12;

    @Description("Limit pockets to enclosed basins of up to 16 cells with a solid floor.")
    private boolean fluidRequiresFloor = true;

    @Description("Fill carved cells up to and including lavaLevel with lava. This takes priority over pockets.")
    private boolean allowLava = true;

    @Description("An existing noise profile with its original height units and object placement settings. Use in its own file.")
    private IrisCaveProfile noise;

    @Description("Stable seed offset for this design. When omitted the cave key determines the offset.")
    private Long seed;

    @Description("At a crossing the highest priority shape supplies the biome and liquids. Ties follow the local list order.")
    private int priority;

    @Description("Inclusive world Y of lava. Omit to inherit the dimension cutoff.")
    private Integer lavaLevel;

    @Description("Maximum world Y for fluid pockets. Omit to use the dimension fluid level.")
    private Integer fluidLevel;

    @Description("Liquid in underground pools. DIMENSION uses the local palette.")
    private CaveFluid fluid = CaveFluid.DIMENSION;

    @Description("Use the dimension palette or select water or lava for pockets.")
    public enum CaveFluid {
        @Description("The fluid palette of the dimension.")
        DIMENSION,
        @Description("Water, whatever the dimension uses.")
        WATER,
        @Description("Lava, whatever the dimension uses.")
        LAVA
    }

    public IrisCaveProfile noise() { return noise; }

    public void bindNoise() {
        if (noise != null) noise.setBiome(biome());
    }

    public boolean shaped() { return tunnel != null || cavern != null; }
    public int priority() { return priority; }
    public CaveFluid fluid() { return fluid; }
    public Integer fluidLevel() { return fluidLevel; }

    public long generationSeed(long worldSeed) {
        return seed == null ? art.arcane.iris.generation.cave.field.CaveCarver.seedOf(worldSeed, getLoadKey()) : worldSeed + seed;
    }

    public IrisCave() {
    }

    public Optional<CaveTunnel> tunnel() {
        return Optional.ofNullable(tunnel);
    }

    public Optional<CaveCavern> cavern() {
        return Optional.ofNullable(cavern);
    }

    public Optional<CaveDepth> depth() {
        return Optional.ofNullable(depth);
    }

    public CaveValue fade() {
        return fade;
    }

    public CaveValue surfaceClearance() {
        return surfaceClearance;
    }

    public CaveValue ceilingFade() {
        return ceilingFade;
    }

    public boolean opensToSurface() {
        return opensToSurface;
    }

    public String biome() {
        return biome == null ? "" : biome;
    }

    /** Every cave biome this cave paints with: its own and that of its pillars. */
    public Set<String> biomes() {
        Set<String> biomes = new LinkedHashSet<>();
        biomes.add(biome());
        cavern().flatMap(CaveCavern::pillars).ifPresent(pillars -> biomes.add(pillars.biome()));
        biomes.remove("");
        return biomes;
    }

    public boolean allowFluid() {
        return allowFluid;
    }

    public int fluidMinDepthBelowSurface() {
        return Math.max(0, fluidMinDepthBelowSurface);
    }

    public boolean fluidRequiresFloor() {
        return fluidRequiresFloor;
    }

    public boolean allowLava() {
        return allowLava;
    }

    /**
     * The highest block its lava fills, counted from the bottom of the world, or -1 without lava.
     *
     * @param dimensionLava the lava height of the dimension, counted the same way
     */
    public int lavaTop(int worldBottom, int dimensionLava) {
        if (!allowLava) {
            return -1;
        }
        return lavaLevel == null ? dimensionLava : lavaLevel - worldBottom;
    }

    @Override
    public String getFolderName() {
        return FOLDER_NAME;
    }

    @Override
    public String getTypeName() {
        return "Cave";
    }

    @Override
    public void registerTypeAdapters(GsonBuilder builder) {
        CaveJson.register(builder);
    }
}
