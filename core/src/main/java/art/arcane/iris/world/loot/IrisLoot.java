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

import art.arcane.iris.world.entity.IrisAttributeModifier;
import art.arcane.iris.world.entity.IrisEnchantment;

import art.arcane.iris.platform.bukkit.BukkitBlockResolution;

import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.integration.ExternalDataSVC;
import art.arcane.iris.structure.placement.LootResolver;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.iris.pack.schema.annotation.ColorValue;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.MapKeys;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.RegistryListItemType;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.schema.annotation.StringOptions;
import art.arcane.iris.platform.bukkit.BukkitPlatform;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.iris.localization.C;
import art.arcane.volmlib.util.format.Form;
import art.arcane.volmlib.util.math.RNG;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.Accessors;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.ShieldMeta;
import org.bukkit.inventory.meta.components.CustomModelDataComponent;

import java.awt.Color;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Snippet("loot")
@Accessors(chain = true)
@NoArgsConstructor
@AllArgsConstructor
@Description("Represents a loot entry")
@Data
@EqualsAndHashCode(doNotUseGetters = true)
@ToString(doNotUseGetters = true)
public class IrisLoot {
    public static final int MIN_RARITY = 1;
    public static final int MIN_AMOUNT = 1;
    public static final int MAX_AMOUNT = 64;
    private static final String UNKNOWN_MATERIAL_KEY_KIND = "unknown-loot-material";
    private static final String UNKNOWN_DYE_COLOR_KEY_KIND = "unknown-loot-dye-color";
    private static final String UNKNOWN_ITEM_FLAG_KEY_KIND = "unknown-loot-item-flag";

    @Description("The target inventory slot types to fill this loot with. World generation only ever fills STORAGE; the other values are inert during worldgen.")
    private InventorySlotType slotTypes = InventorySlotType.STORAGE;
    @MinNumber(MIN_RARITY)
    @Description("The sub rarity of this loot. Calculated after this loot table has been picked.")
    private int rarity = 1;
    @MinNumber(MIN_AMOUNT)
    @MaxNumber(MAX_AMOUNT)
    @Description("Minimum amount of this loot, from 1 to 64")
    private int minAmount = 1;
    @MinNumber(MIN_AMOUNT)
    @MaxNumber(MAX_AMOUNT)
    @Description("Maximum amount of this loot, from 1 to 64")
    private int maxAmount = 1;
    @MinNumber(1)
    @FreeText
    @Description("The display name of this item")
    private String displayName = null;
    @MinNumber(0)
    @MaxNumber(1)
    @Description("Minimum durability percent")
    private double minDurability = 0;
    @MinNumber(0)
    @MaxNumber(1)
    @Description("Maximum durability percent")
    private double maxDurability = 1;
    @Description("Define a custom model identifier 1.14+ only")
    private Integer customModel = null;
    @Description("Set this to true to prevent it from being broken")
    private boolean unbreakable = false;
    @ArrayType(min = 1, type = String.class)
    @StringOptions(value = {
            "HIDE_ENCHANTS", "HIDE_ATTRIBUTES", "HIDE_UNBREAKABLE", "HIDE_DESTROYS", "HIDE_PLACED_ON", "HIDE_ADDITIONAL_TOOLTIP", "HIDE_DYE",
            "HIDE_ARMOR_TRIM", "HIDE_STORED_ENCHANTS"
    }, open = true)
    @Description("The item flags to add")
    private KList<String> itemFlags = new KList<>();
    @Description("Apply enchantments to this item")
    @ArrayType(min = 1, type = IrisEnchantment.class)
    private KList<IrisEnchantment> enchantments = new KList<>();
    @Description("Apply attribute modifiers to this item")
    @ArrayType(min = 1, type = IrisAttributeModifier.class)
    private KList<IrisAttributeModifier> attributes = new KList<>();
    @ArrayType(min = 1, type = String.class)
    @FreeText
    @Description("Add lore to this item")
    private KList<String> lore = new KList<>();
    @RegistryListItemType
    @Required
    @Description("The item this entry gives, as a key such as minecraft:diamond_sword. DIAMOND_SWORD names the same item. Modded and custom items need their namespace.")
    private String type = "";
    @StringOptions({
            "WHITE", "ORANGE", "MAGENTA", "LIGHT_BLUE", "YELLOW", "LIME", "PINK", "GRAY", "LIGHT_GRAY", "CYAN", "PURPLE", "BLUE", "BROWN",
            "GREEN", "RED", "BLACK"
    })
    @Getter(AccessLevel.NONE)
    @Description("The base color of a shield")
    private String dyeColor = null;
    @ColorValue
    @Description("The leather armor color")
    private String leatherColor = null;
    @MapKeys(MapKeys.Kind.FREE_TEXT)
    @FreeText
    @Description("Defines a custom NBT Tag for the item.")
    private KMap<String, Object> customNbt;

    public Material getType() {
        return BukkitBlockResolution.getMaterial(type);
    }

    /**
     * The authored item key, exactly as written in the pack. Platform-neutral: {@link #getType()} resolves it against
     * Bukkit, mod loaders resolve it against their own item registry.
     */
    public String getTypeKey() {
        return type;
    }

    /**
     * The authored dye colour name, or null when unset. Bukkit loot resolves it through {@link #resolveDyeColor(IrisData)}.
     */
    public String getDyeColorKey() {
        return dyeColor;
    }

    DyeColor resolveDyeColor(IrisData pack) {
        return constant(DyeColor.class, dyeColor, pack, UNKNOWN_DYE_COLOR_KEY_KIND, "Unknown dye color");
    }

    KList<ItemFlag> resolveItemFlags(IrisData pack) {
        KList<ItemFlag> resolved = new KList<>();
        for (String name : itemFlags) {
            ItemFlag flag = constant(ItemFlag.class, name, pack, UNKNOWN_ITEM_FLAG_KEY_KIND, "Unknown item flag");
            if (flag != null) {
                resolved.add(flag);
            }
        }
        return resolved;
    }

    private static <E extends Enum<E>> E constant(Class<E> type, String name, IrisData pack, String keyKind, String unknown) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String key = name.trim().toUpperCase(Locale.ROOT);
        for (E constant : type.getEnumConstants()) {
            if (constant.name().equals(key)) {
                return constant;
            }
        }
        IrisLogging.warnOnce(IrisData.onceKey(pack, keyKind, key), unknown + ": " + name);
        return null;
    }

    public ItemStack get(boolean debug, RNG rng) {
        try {
            ItemStack is = getItemStack(rng, null);
            if (is == null)
                return new ItemStack(Material.AIR);
            is.setItemMeta(applyProperties(is, rng, debug, null));
            return BukkitPlatform.applyCustomNbt(is, customNbt);
        } catch (Throwable e) {
            IrisLogging.reportError(e);
            return new ItemStack(Material.AIR);
        }
    }

    public ItemStack get(boolean debug, IrisLootTable table, RNG rng, long lootSeed, int entryIndex, int x, int y, int z) {
        long combinedRarity = LootResolver.combinedRarity(rarity, table.getRarity());
        if (!LootResolver.spatialOneIn(lootSeed, table, entryIndex, x, y, z, combinedRarity)) {
            return null;
        }

        try {
            ItemStack is = getItemStack(rng, table);
            if (is == null)
                return null;
            is.setItemMeta(applyProperties(is, rng, debug, table));
            return BukkitPlatform.applyCustomNbt(is, customNbt);
        } catch (Throwable e) {
            IrisLogging.reportError(e);
        }

        return null;
    }

    // TODO Better Third Party Item Acquisition
    private ItemStack getItemStack(RNG rng, IrisLootTable table) {
        if (!type.startsWith("minecraft:") && type.contains(":")) {
            Optional<ItemStack> opt = IrisServices.get(ExternalDataSVC.class).getItemStack(Identifier.fromString(type), customNbt);
            if (opt.isEmpty()) {
                IrisLogging.warnOnce(IrisData.onceKey(packOf(table), UNKNOWN_MATERIAL_KEY_KIND, type), "Unknown Material: " + type);
                return new ItemStack(Material.AIR);
            }
            ItemStack is = opt.get();
            is.setAmount(Math.max(1, LootResolver.inclusive(rng, getMinAmount(), getMaxAmount())));
            return is;
        }
        return new ItemStack(getType(), Math.max(1, LootResolver.inclusive(rng, getMinAmount(), getMaxAmount())));
    }

    private static IrisData packOf(IrisLootTable table) {
        return table == null ? null : table.getLoader();
    }

    private ItemMeta applyProperties(ItemStack is, RNG rng, boolean debug, IrisLootTable table) {
        ItemMeta m = is.getItemMeta();
        if (m == null) {
            return null;
        }

        for (IrisEnchantment i : getEnchantments()) {
            i.apply(rng, m);
        }

        for (IrisAttributeModifier i : getAttributes()) {
            i.apply(rng, m);
        }

        m.setUnbreakable(isUnbreakable());
        for (ItemFlag i : resolveItemFlags(packOf(table))) {
            m.addItemFlags(i);
        }

        if (getCustomModel() != null) {
            CustomModelDataComponent customModelData = m.getCustomModelDataComponent();
            customModelData.setFloats(List.of(getCustomModel().floatValue()));
            m.setCustomModelDataComponent(customModelData);
        }

        if (is.getType().getMaxDurability() > 0 && m instanceof Damageable d) {
            int max = is.getType().getMaxDurability();
            d.setDamage((int) Math.round(Math.max(0, Math.min(max, (1D - rng.d(getMinDurability(), getMaxDurability())) * max))));
        }

        if (getLeatherColor() != null && m instanceof LeatherArmorMeta leather) {
            Color c = Color.decode(getLeatherColor());
            leather.setColor(org.bukkit.Color.fromRGB(c.getRed(), c.getGreen(), c.getBlue()));
        }

        DyeColor dye = resolveDyeColor(packOf(table));
        if (dye != null && m instanceof ShieldMeta shield) {
            shield.setBaseColor(dye);
        }

        if (displayName != null) {
            m.setDisplayName(C.translateAlternateColorCodes('&', displayName));
        }

        KList<String> lore = new KList<>();

        getLore().forEach((i) ->
        {
            String mf = C.translateAlternateColorCodes('&', i);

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
                    lore.add(C.GRAY + "--------------------");
                }
                lore.add(C.GRAY + "1 in " + (getRarity()) + " Chance (" + Form.pc(1D / (getRarity()), 5) + ")");
            } else {
                if (lore.isNotEmpty()) {
                    lore.add(C.GRAY + "--------------------");
                }

                lore.add(C.GRAY + "From: " + table.getName() + " (" + Form.pc(1D / table.getRarity(), 5) + ")");
                lore.add(C.GRAY + "1 in " + (table.getRarity() * getRarity()) + " Chance (" + Form.pc(1D / (table.getRarity() * getRarity()), 5) + ")");
            }
        }

        m.setLore(lore);

        return m;
    }
}
