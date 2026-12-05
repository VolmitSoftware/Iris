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

import art.arcane.iris.integration.ExternalDataService;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.bukkit.BukkitBlockResolution;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.structure.placement.LootResolver;
import art.arcane.iris.world.entity.BukkitAttributes;
import art.arcane.iris.world.entity.BukkitEnchantments;
import art.arcane.iris.world.entity.IrisAttributeModifier;
import art.arcane.iris.world.entity.IrisEnchantment;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.math.RNG;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;
import org.bukkit.loot.LootContext;
import org.bukkit.loot.LootTable;
import org.bukkit.material.Colorable;

import java.awt.Color;
import java.util.List;
import java.util.Optional;

/**
 * Rolls pack loot tables and builds pack loot entries into Bukkit item stacks.
 */
public final class BukkitLoot {
    private static final String UNKNOWN_MATERIAL_KEY_KIND = "unknown-loot-material";

    private BukkitLoot() {
    }

    /**
     * Rolls the table for a container at the block position of {@code at}.
     */
    public static KList<ItemStack> roll(IrisLootTable table, boolean debug, long lootSeed, InventorySlotType slot, Location at) {
        int x = at.getBlockX();
        int y = at.getBlockY();
        int z = at.getBlockZ();
        if (table instanceof IrisVanillaLootTable vanilla) {
            return rollVanilla(vanilla, lootSeed, at.getWorld(), x, y, z);
        }

        KList<ItemStack> lootf = new KList<>();
        KList<IrisLoot> loot = table.getLoot();
        if (loot.isEmpty() || table.getMaxTries() <= 0) {
            return lootf;
        }

        RNG rng = LootResolver.tableRng(lootSeed, table, x, y, z);
        int m = 0;
        int c = 0;
        int mx = Math.max(0, LootResolver.inclusive(rng, table.getMinPicked(), table.getMaxPicked()));

        while (m < mx && c++ < table.getMaxTries()) {
            int num = rng.nextInt(loot.size());

            IrisLoot l = loot.get(num);

            if (l != null && l.getSlotTypes() == slot) {
                ItemStack item = item(l, debug, table, rng, lootSeed, num, x, y, z);

                if (item != null && item.getType() != Material.AIR) {
                    lootf.add(item);
                    m++;
                }
            }
        }

        return lootf;
    }

    private static KList<ItemStack> rollVanilla(IrisVanillaLootTable vanilla, long lootSeed, World world, int x, int y, int z) {
        LootTable table = resolveVanillaTable(vanilla.getLootTableKey());
        if (table == null) {
            IrisLogging.warn("Unknown vanilla loot table " + vanilla.getLootTableKey());
            return new KList<>();
        }
        RNG rng = LootResolver.tableRng(lootSeed, vanilla, x, y, z);
        return new KList<>(table.populateLoot(rng, new LootContext.Builder(new Location(world, x, y, z)).build()));
    }

    /** Resolves the table from the current registry for every container, so a datapack reload takes effect. */
    private static LootTable resolveVanillaTable(String lootTableKey) {
        NamespacedKey key = NamespacedKey.fromString(lootTableKey);
        return key == null ? null : Bukkit.getLootTable(key);
    }

    public static ItemStack item(IrisLoot loot, boolean debug, RNG rng) {
        try {
            ItemStack is = itemStack(loot, rng, null);
            if (is == null)
                return new ItemStack(Material.AIR);
            is.setItemMeta(applyProperties(loot, is, rng, debug, null));
            return BukkitPlatform.applyCustomNbt(is, loot.getCustomNbt());
        } catch (Exception e) {
            IrisLogging.reportError(e);
            return new ItemStack(Material.AIR);
        }
    }

    static ItemStack item(IrisLoot loot, boolean debug, IrisLootTable table, RNG rng, long lootSeed, int entryIndex, int x, int y, int z) {
        long combinedRarity = LootResolver.combinedRarity(loot.getRarity(), table.getRarity());
        if (!LootResolver.spatialOneIn(lootSeed, table, entryIndex, x, y, z, combinedRarity)) {
            return null;
        }

        try {
            ItemStack is = itemStack(loot, rng, table);
            if (is == null)
                return null;
            is.setItemMeta(applyProperties(loot, is, rng, debug, table));
            return BukkitPlatform.applyCustomNbt(is, loot.getCustomNbt());
        } catch (Exception e) {
            IrisLogging.reportError(e);
        }

        return null;
    }

    // TODO Better Third Party Item Acquisition
    private static ItemStack itemStack(IrisLoot loot, RNG rng, IrisLootTable table) {
        String type = loot.getTypeKey();
        if (!type.startsWith("minecraft:") && type.contains(":")) {
            Optional<ItemStack> opt = IrisServices.get(ExternalDataService.class).getItemStack(Identifier.fromString(type), loot.getCustomNbt());
            if (opt.isEmpty()) {
                IrisData pack = table == null ? null : table.getLoader();
                IrisLogging.warnOnce(IrisData.onceKey(pack, UNKNOWN_MATERIAL_KEY_KIND, type), "Unknown Material: " + type);
                return new ItemStack(Material.AIR);
            }
            ItemStack is = opt.get();
            is.setAmount(Math.max(1, LootResolver.inclusive(rng, loot.getMinAmount(), loot.getMaxAmount())));
            return is;
        }
        return new ItemStack(BukkitBlockResolution.getMaterial(type), Math.max(1, LootResolver.inclusive(rng, loot.getMinAmount(), loot.getMaxAmount())));
    }

    private static DyeColor dyeColor(IrisLoot loot) {
        String dyeColor = loot.getDyeColorKey();
        if (dyeColor == null) {
            return null;
        }
        try {
            return DyeColor.valueOf(dyeColor);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static KList<ItemFlag> itemFlags(IrisLoot loot) {
        KList<ItemFlag> resolved = new KList<>();
        for (String flag : loot.getItemFlags()) {
            if (flag == null) {
                continue;
            }
            try {
                resolved.add(ItemFlag.valueOf(flag));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return resolved;
    }

    // Spigot has no replacement for this Paper-deprecated API.
    @SuppressWarnings("deprecation")
    private static ItemMeta applyProperties(IrisLoot loot, ItemStack is, RNG rng, boolean debug, IrisLootTable table) {
        ItemMeta m = is.getItemMeta();
        if (m == null) {
            return null;
        }

        for (IrisEnchantment i : loot.getEnchantments()) {
            BukkitEnchantments.apply(i, rng, m);
        }

        for (IrisAttributeModifier i : loot.getAttributes()) {
            BukkitAttributes.apply(i, rng, m);
        }

        m.setUnbreakable(loot.isUnbreakable());
        for (ItemFlag i : itemFlags(loot)) {
            m.addItemFlags(i);
        }

        if (loot.getCustomModel() != null) {
            CustomModelDataComponent customModelData = m.getCustomModelDataComponent();
            customModelData.setFloats(List.of(loot.getCustomModel().floatValue()));
            m.setCustomModelDataComponent(customModelData);
        }

        if (is.getType().getMaxDurability() > 0 && m instanceof Damageable d) {
            int max = is.getType().getMaxDurability();
            d.setDamage((int) Math.round(Math.max(0, Math.min(max, (1D - rng.d(loot.getMinDurability(), loot.getMaxDurability())) * max))));
        }

        if (loot.getLeatherColor() != null && m instanceof LeatherArmorMeta leather) {
            Color c = Color.decode(loot.getLeatherColor());
            leather.setColor(org.bukkit.Color.fromRGB(c.getRed(), c.getGreen(), c.getBlue()));
        }

        DyeColor dyeColor = dyeColor(loot);
        if (dyeColor != null && m instanceof Colorable colorable) {
            colorable.setColor(dyeColor);
        }

        if (loot.getDisplayName() != null) {
            m.setDisplayName(LegacyChatColor.translateAlternateColorCodes('&', loot.getDisplayName()));
        }

        KList<String> lore = new KList<>();

        loot.getLore().forEach((i) ->
        {
            String mf = LegacyChatColor.translateAlternateColorCodes('&', i);

            if (mf.length() > 24) {
                for (String g : Form.wrapWords(mf, 24).split("\\Q\n\\E")) {
                    lore.add(g.trim());
                }
            } else {
                lore.add(mf);
            }
        });

        if (debug) {
            if (table == null) {
                if (lore.isNotEmpty()) {
                    lore.add(LegacyChatColor.GRAY + "--------------------");
                }
                lore.add(LegacyChatColor.GRAY + "1 in " + (loot.getRarity()) + " Chance (" + Form.pc(1D / (loot.getRarity()), 5) + ")");
            } else {
                if (lore.isNotEmpty()) {
                    lore.add(LegacyChatColor.GRAY + "--------------------");
                }

                lore.add(LegacyChatColor.GRAY + "From: " + table.getName() + " (" + Form.pc(1D / table.getRarity(), 5) + ")");
                lore.add(LegacyChatColor.GRAY + "1 in " + (table.getRarity() * loot.getRarity()) + " Chance (" + Form.pc(1D / (table.getRarity() * loot.getRarity()), 5) + ")");
            }
        }

        m.setLore(lore);

        return m;
    }
}
