/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.RegistryKey;
import art.arcane.iris.pack.schema.annotation.RegistryListBlockType;
import art.arcane.iris.pack.schema.annotation.RegistryListEntityType;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.iris.world.entity.IrisMarker;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.volmlib.util.documentation.Description;

import java.util.List;

@Snippet("procedural-fixture")
@Description("A block with something in it: a chest with loot, a spawner, a sign, or a block mobs spawn on.")
public final class ProceduralFixture {
    @RegistryListBlockType
    @Description("The block.")
    private String block = "minecraft:chest";

    @RegistryListResource(IrisLootTable.class)
    @RegistryKey(value = "loot_table", shortNames = false)
    @Description("Loot tables for a container, from this pack or the game such as minecraft:chests/simple_dungeon. One is rolled.")
    @ArrayType(type = String.class)
    private List<String> loot = List.of();

    @RegistryListEntityType
    @Description("The entity a spawner makes, such as minecraft:zombie.")
    private String spawner = "";

    @RegistryListResource(IrisMarker.class)
    @Description("The marker placed on this block, whose spawners bring villagers or mobs.")
    private String marker = "";

    @FreeText
    @Description("The lines written on a sign.")
    @ArrayType(type = String.class)
    private List<String> sign = List.of();

    @Description("What has to hold for the block to have its contents. Otherwise it is a plain block.")
    private ProceduralCondition when;

    public String block() {
        return block;
    }

    public ProceduralCondition when() {
        return when;
    }

    /** What the block holds; null for a plain block. */
    public ObjectFixture held() {
        return ObjectFixture.of(loot, spawner, marker, sign);
    }
}
