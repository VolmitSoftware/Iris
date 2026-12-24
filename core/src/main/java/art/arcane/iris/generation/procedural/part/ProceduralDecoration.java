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
package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.schema.annotation.RegistryKey;
import art.arcane.iris.pack.schema.annotation.RegistryListEntityType;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListBlockType;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.iris.world.entity.IrisMarker;

import java.util.Collections;
import java.util.List;

@Description("Blocks placed against the finished object, such as vines, moss, fruit or lanterns. Vines and lichen attach to the block they touch.")
public final class ProceduralDecoration {
    @RegistryListBlockType
    @Description("The block to place. Ignored when palette is set.")
    private String block = "minecraft:vine";

    @Description("A noise palette to place.")
    private IrisMaterialPalette palette;

    @LocalReference(value = "themes[].materials[].role", open = true)
    @Description("The role of a theme's material to place instead, such as climbers that are vines in one theme and air in another. Themes without it leave the block as it is.")
    private String takes = "";

    @LocalReference("materials[].role")
    @Description("The roles to decorate. Empty decorates every block.")
    @ArrayType(type = String.class)
    private List<String> on = List.of();

    @Description("Where on those blocks to place it.")
    private DecorationSpot at = DecorationSpot.SIDE;

    @MinNumber(0)
    @MaxNumber(1)
    @Description("The chance each spot gets one.")
    private double chance = 0.3;

    @Description("How the chance is spread over the spots.")
    private PartPattern pattern = PartPattern.RANDOM;

    @MinNumber(1)
    @Description("The size of the patches in blocks for the PATCHES pattern.")
    private double scale = 3;

    @Description("How many blocks long a strand hangs down for SIDE, BELOW and BOTTOM. Vines need a whole block beside them to start from and can hang on below it. Lichen and ladders stop where that block ends.")
    private ProceduralValue length = ProceduralValue.constant(1);

    @Description("How far from where the object stands GROUND decorations spread, in blocks.")
    private ProceduralValue radius = ProceduralValue.constant(3);

    @MinNumber(PackLimits.MIN_PROCEDURAL_DECORATION_COUNT)
    @MaxNumber(PackLimits.MAX_PROCEDURAL_DECORATION_COUNT)
    @Description("The most of these one object gets, on spots picked at random. 0 sets no limit.")
    private int max = 0;

    @RegistryListResource(IrisLootTable.class)
    @RegistryKey(value = "loot_table", shortNames = false)
    @Description("Loot tables when the block is a container, from this pack or the game such as minecraft:chests/simple_dungeon. One is rolled.")
    @ArrayType(type = String.class)
    private List<String> loot = List.of();

    @RegistryListEntityType
    @Description("The entity a spawner makes, such as minecraft:zombie.")
    private String spawner = "";

    @RegistryListResource(IrisMarker.class)
    @Description("The marker placed on each block, whose spawners bring villagers or mobs.")
    private String marker = "";

    @Description("What has to hold for it to be placed.")
    private ProceduralCondition when;

    public BlockChoice choice() {
        return new BlockChoice(block, palette, 0);
    }

    public String takes() {
        return takes == null ? "" : takes;
    }

    public List<String> on() {
        return on == null ? List.of() : Collections.unmodifiableList(on);
    }

    public DecorationSpot at() {
        return at == null ? DecorationSpot.SIDE : at;
    }

    public double chance() {
        return chance;
    }

    public PartPattern pattern() {
        return pattern == null ? PartPattern.RANDOM : pattern;
    }

    public double scale() {
        return scale;
    }

    public ProceduralValue length() {
        return length == null ? ProceduralValue.constant(1) : length;
    }

    public ProceduralValue radius() {
        return radius == null ? ProceduralValue.constant(3) : radius;
    }

    public int max() {
        return max;
    }

    public ProceduralCondition when() {
        return when;
    }

    /** What each placed block holds; null for a plain block. */
    public ObjectFixture held() {
        return ObjectFixture.of(loot, spawner, marker, List.of());
    }
}
