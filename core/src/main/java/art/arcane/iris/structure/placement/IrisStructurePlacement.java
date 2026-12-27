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

package art.arcane.iris.structure.placement;

import art.arcane.iris.structure.nativegen.IrisNativeStructure;
import art.arcane.iris.structure.nativegen.NativeStructureSuppression;

import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListStructure;
import art.arcane.volmlib.util.collection.KList;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("Attaches structures to a biome, region or dimension and controls where and how often they generate. This is independent of a structure's own native generation, so you can add custom placements in tandem with native generation or instead of it.")
@Data
public class IrisStructurePlacement {
    @ArrayType(type = String.class, min = 1)
    @RegistryListStructure
    @Description("Iris structures offered by this placement. Each start takes one whose family has no start near it, or else the one whose family is farthest away. Leave empty when nativeStructures supplies the source.")
    private KList<String> structures = new KList<>();

    @ArrayType(type = IrisNativeStructure.class, min = 1)
    @Description("Live registered vanilla, datapack, and modded structures offered by this placement. Minecraft runs their native generator directly, independent of normal biome or dimension eligibility.")
    private KList<IrisNativeStructure> nativeStructures = new KList<>();

    @FreeText
    @Description("A name for this placement. Set it when several placements use the same structure and settings. Iris structures in different regions and biomes may share one, with the same spacing and salt: they then share one grid across borders, and a biome's placement replaces the one of its region, which replaces the one of the dimension. When empty, Iris derives the name from the settings, so reordering the list does not move structures.")
    private String placementId = "";

    @Description("Controls native replacement for this placement. REPLACE_SOURCE suppresses the structures in each selected Iris structure's standsInFor or the registered native source, and is honored only for dimension-level placements. NONE leaves native generation untouched.")
    private NativeStructureSuppression nativeSuppression = NativeStructureSuppression.NONE;

    @Description("How start positions are scattered.")
    private StructureDistribution distribution = StructureDistribution.RANDOM_SPREAD;

    @MinNumber(1)
    @MaxNumber(4096)
    @Description("RANDOM_SPREAD only: the grid cell size in chunks. Each cell gets one start. Where the land or another structure is in its way, an Iris structure tries up to 17 other spots of its cell, no farther away than 10 chunks or a quarter of the spacing. The last of them try two other structures of the list. Larger = rarer.")
    private int spacing = 32;

    @MinNumber(0)
    @Description("RANDOM_SPREAD only: the minimum chunk separation between placements within the grid. Must be smaller than spacing.")
    private int separation = 8;

    @Description("RANDOM_SPREAD only: a salt mixed into the placement RNG so different structures using the same spacing do not stack.")
    private int salt = 165745296;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("DENSITY only: the per-chunk probability (0-1) of a placement starting in a chunk.")
    private double density = 0.02;

    @MinNumber(1)
    @Description("CONCENTRIC_RINGS only: the number of placements distributed across the rings.")
    private int ringCount = 128;

    @MinNumber(1)
    @Description("CONCENTRIC_RINGS only: the ring spacing in chunks.")
    private int ringDistance = 32;

    @MinNumber(1)
    @Description("CONCENTRIC_RINGS only: how many placements share each ring before moving outward.")
    private int ringSpread = 3;

    @Description("Minimum world Y. With SURFACE the terrain has to be at least this high; with HEIGHT_BAND the structure starts no lower.")
    private int minHeight = -2032;

    @Description("Maximum world Y. With SURFACE the terrain may be at most this high; with HEIGHT_BAND the structure starts no higher.")
    private int maxHeight = 2032;

    @Description("Where the structure starts: on the surface, or underground at a height between minHeight and maxHeight.")
    private IrisStructureAnchorMode anchor = IrisStructureAnchorMode.SURFACE;

    @Description("Terrain integration for this placement. Iris structures support SOURCE, PRESERVE, BORE and FORCE_CARVE; nativeStructures support every mode.")
    private IrisStructureTerrain terrain = new IrisStructureTerrain();

    @Description("Optional foundation columns placed beneath the structure's lowest blocks. Columns pass through air and fluids until they reach solid ground, up to maxDepth.")
    private IrisStructureStiltSettings stilt = null;

    @Description("If false, the placement is skipped where its start lies under water.")
    private boolean underwater = false;

    @Description("If true, a surface structure may cover river, stream, pond and lake water, and its blocks and stilts may fill it. If false, the objects of a layout keep out of water, and a native structure is skipped when more than 10% of its footprint is channel, pond, cascade or waterfall water.")
    private boolean allowWater = false;

    public IrisStructureTerrain resolvedTerrain() {
        return terrain == null ? new IrisStructureTerrain() : terrain;
    }

    public boolean hasIrisStructures() {
        return structures != null && !structures.isEmpty();
    }

    public boolean hasNativeStructures() {
        return nativeStructures != null && !nativeStructures.isEmpty();
    }

    /** Whether the structure starts below the surface, at a height of its own. */
    public boolean isUnderground() {
        return anchor == IrisStructureAnchorMode.HEIGHT_BAND;
    }
}
