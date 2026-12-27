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

package art.arcane.iris.world.loot;

import art.arcane.iris.pack.validation.CompatPools;

import art.arcane.iris.pack.validation.CompatStatus;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.volmlib.util.collection.KList;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;

@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("Represents a loot table. Biomes, Regions & Objects can add or replace the virtual table with these loot tables")
@Data
@EqualsAndHashCode(callSuper = false)
public class IrisLootTable extends IrisRegistrant {
    public static final int MIN_RARITY = 1;
    public static final int MIN_MIN_PICKED = 0;
    public static final int MIN_MAX_PICKED = 1;
    public static final int MAX_PICKED = 64;
    public static final int MIN_TRIES = 1;
    public static final int MAX_TRIES = 256;

    @Required
    @FreeText
    @Description("The name of this loot table")
    @MinNumber(2)
    private String name = "";

    @MinNumber(MIN_RARITY)
    @Description("The rarity as in 1 in X chance")
    private int rarity = 1;

    @MinNumber(MIN_MAX_PICKED)
    @MaxNumber(MAX_PICKED)
    @Description("The maximum amount of loot that can be picked in this table at a time, from 1 to 64")
    private int maxPicked = 5;

    @MinNumber(MIN_MIN_PICKED)
    @MaxNumber(MAX_PICKED)
    @Description("The minimum amount of loot that can be picked in this table at a time, from 0 to 64")
    private int minPicked = 1;

    @MinNumber(MIN_TRIES)
    @MaxNumber(MAX_TRIES)
    @Description("The maximum amount of tries to generate loot, from 1 to 256")
    private int maxTries = 10;

    @Description("Containers name this table, so that Minecraft rolls the loot when a player first opens or breaks them, and plugins can roll it again or once for each player. When false, Iris rolls the loot once and puts the items in.")
    private boolean rerollable = true;

    @Description("The loot in this table")
    @ArrayType(min = 1, type = IrisLoot.class)
    private KList<IrisLoot> loot = new KList<>();

    public KList<ItemStack> getLoot(boolean debug, long lootSeed, World world, int x, int y, int z) {
        return LootDraw.draw(this, lootSeed, x, y, z, (entry, index, rng) -> entry.get(debug, this, rng));
    }

    /** The key Minecraft knows the table by in worlds of a dimension. */
    public String minecraftKey(String dimension) {
        return MinecraftLootTable.id(dimension, getLoadKey());
    }

    /**
     * Cascade: the gate walker drops loot entries whose item is missing on this server. A table with nothing left to
     * roll leaves every reference pool that could pick it.
     */
    @Override
    public CompatStatus evaluateCompat(ContentGate gate) {
        return cascadeEmptyLoot(super.evaluateCompat(gate));
    }

    /** EXCLUDED when the walker dropped every loot entry; the walker's verdict is passed in as {@code base}. */
    CompatStatus cascadeEmptyLoot(CompatStatus base) {
        if (base.excluded() || !loot.isEmpty()) {
            return base;
        }

        return CompatPools.cascade(getLoader(), base, CompatPools.droppedReasons(base),
                "loot", getLoadKey(), "no loot entries remain");
    }

    @Override
    public String getFolderName() {
        return "loot";
    }

    @Override
    public String getTypeName() {
        return "Loot";
    }
}
