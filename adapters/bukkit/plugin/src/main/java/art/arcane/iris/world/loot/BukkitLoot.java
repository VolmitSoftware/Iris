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
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Builds the Bukkit item stacks for loot that core rolled, and rolls vanilla loot tables through Bukkit.
 */
public final class BukkitLoot {
    private static final String UNKNOWN_MATERIAL_KEY_KIND = "unknown-loot-material";
    private static final Map<String, Optional<NamespacedKey>> VANILLA_TABLE_KEYS = new ConcurrentHashMap<>();
    private static final Map<String, Optional<DyeColor>> DYE_COLORS = new ConcurrentHashMap<>();

    private BukkitLoot() {
    }

    /**
     * Rolls the table for a container at the block position of {@code at}.
     */
    public static KList<ItemStack> roll(IrisLootTable table, boolean debug, long lootSeed, InventorySlotType slot, Location at) {
        if (table instanceof IrisVanillaLootTable vanilla) {
            return rollVanilla(vanilla, lootSeed, at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
        }
        return table.roll(lootSeed, slot, at.getBlockX(), at.getBlockY(), at.getBlockZ(), new TableItems(table, debug));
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

    /** The key is parsed once; its table is looked up again for every container, so a datapack reload takes effect. */
    private static LootTable resolveVanillaTable(String lootTableKey) {
        NamespacedKey key = VANILLA_TABLE_KEYS.computeIfAbsent(lootTableKey, k -> Optional.ofNullable(NamespacedKey.fromString(k))).orElse(null);
        return key == null ? null : Bukkit.getLootTable(key);
    }

    public static ItemStack item(IrisLoot loot, boolean debug, RNG rng) {
        try {
            IrisItemRecipe recipe = new IrisItemRecipe(loot, rng);
            ItemStack is = itemStack(recipe, null);
            if (is == null)
                return new ItemStack(Material.AIR);
            is.setItemMeta(applyProperties(recipe, is, debug, null));
            return BukkitPlatform.applyCustomNbt(is, loot.getCustomNbt());
        } catch (Exception e) {
            IrisLogging.reportError(e);
            return new ItemStack(Material.AIR);
        }
    }

    private record TableItems(IrisLootTable table, boolean debug) implements LootMaterializer<ItemStack> {
        @Override
        public ItemStack materialize(IrisItemRecipe recipe) {
            try {
                ItemStack is = itemStack(recipe, table);
                if (is == null)
                    return null;
                is.setItemMeta(applyProperties(recipe, is, debug, table));
                return BukkitPlatform.applyCustomNbt(is, recipe.loot().getCustomNbt());
            } catch (Exception e) {
                IrisLogging.reportError(e);
            }

            return null;
        }

        @Override
        public boolean isEmpty(ItemStack item) {
            return item.getType() == Material.AIR;
        }
    }

    // TODO Better Third Party Item Acquisition
    private static ItemStack itemStack(IrisItemRecipe recipe, IrisLootTable table) {
        IrisLoot loot = recipe.loot();
        String type = recipe.typeKey();
        if (!type.startsWith("minecraft:") && type.contains(":")) {
            Optional<ItemStack> opt = IrisServices.get(ExternalDataService.class).getItemStack(Identifier.fromString(type), loot.getCustomNbt());
            if (opt.isEmpty()) {
                IrisData pack = table == null ? null : table.getLoader();
                IrisLogging.warnOnce(IrisData.onceKey(pack, UNKNOWN_MATERIAL_KEY_KIND, type), "Unknown Material: " + type);
                return new ItemStack(Material.AIR);
            }
            ItemStack is = opt.get();
            is.setAmount(Math.max(1, recipe.amount()));
            return is;
        }
        return new ItemStack(BukkitBlockResolution.getMaterial(type), Math.max(1, recipe.amount()));
    }

    private static DyeColor dyeColor(IrisLoot loot) {
        String dyeColor = loot.getDyeColorKey();
        if (dyeColor == null) {
            return null;
        }
        return DYE_COLORS.computeIfAbsent(dyeColor, BukkitLoot::parseDyeColor).orElse(null);
    }

    private static Optional<DyeColor> parseDyeColor(String dyeColor) {
        try {
            return Optional.of(DyeColor.valueOf(dyeColor));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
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
    private static ItemMeta applyProperties(IrisItemRecipe recipe, ItemStack is, boolean debug, IrisLootTable table) {
        IrisLoot loot = recipe.loot();
        ItemMeta m = is.getItemMeta();
        if (m == null) {
            return null;
        }

        for (IrisItemRecipe.EnchantmentRecipe i : recipe.enchantments()) {
            BukkitEnchantments.apply(recipe, i, m);
        }

        for (IrisItemRecipe.AttributeRecipe i : recipe.attributes()) {
            BukkitAttributes.apply(recipe, i, m);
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
            d.setDamage((int) Math.round(Math.max(0, Math.min(max, (1D - recipe.durability()) * max))));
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
