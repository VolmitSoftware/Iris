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
 */package art.arcane.iris.world.loot;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.bukkit.BukkitBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;

/**
 * Compares broken Bukkit blocks with pack {@link IrisBlockDrops} rules and builds their drops as item stacks.
 */
public class BukkitBlockDrops {
    public boolean shouldDropFor(IrisBlockDrops drops, BlockData data, IrisData rdata) {
        return drops.appliesTo(BukkitBlockState.of(data), rdata, BukkitBlockDrops::sameBlock);
    }

    public void fillDrops(IrisBlockDrops drops, boolean debug, KList<ItemStack> d) {
        drops.rollDrops(RNG.r, recipe -> d.add(BukkitLoot.item(recipe.loot(), debug, recipe.random())));
    }

    private static boolean sameBlock(NativeBlockState configured, NativeBlockState broken, boolean exact) {
        BlockData configuredData = (BlockData) configured.nativeHandle();
        BlockData brokenData = (BlockData) broken.nativeHandle();
        return exact ? configuredData.equals(brokenData) : configuredData.getMaterial().equals(brokenData.getMaterial());
    }
}
