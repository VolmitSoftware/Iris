package art.arcane.iris.modded;

import art.arcane.iris.world.loot.LootDraw;
import art.arcane.iris.world.entity.IrisAttributeModifier;
import art.arcane.iris.world.entity.IrisEnchantment;
import art.arcane.iris.world.loot.IrisLoot;
import art.arcane.iris.world.loot.MinecraftLootTable;
import art.arcane.volmlib.nativelib.item.NativeItemRecipe;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

record IrisItemRecipe(IrisLoot loot, RNG random) implements NativeItemRecipe {
    @Override
    public String typeKey() { return loot.getTypeKey(); }
    @Override
    public int amount() { return LootDraw.amount(loot, random); }
    @Override
    public double chance() { return random.nextDouble(); }
    @Override
    public boolean unbreakable() { return loot.isUnbreakable(); }
    @Override
    public List<String> itemFlags() { return loot.getItemFlags(); }
    @Override
    public Integer customModel() { return loot.getCustomModel(); }
    @Override
    public double durability() { return random.d(loot.getMinDurability(), loot.getMaxDurability()); }
    @Override
    public String leatherColor() { return loot.getLeatherColor(); }
    @Override
    public String dyeColor() { return loot.getDyeColorKey(); }
    @Override
    public String displayName() { return loot.getDisplayName() == null ? null : MinecraftLootTable.colored(loot.getDisplayName()); }
    @Override
    public Map<String, Object> customNbt() { return loot.getCustomNbt(); }

    @Override
    public List<? extends Enchantment> enchantments() {
        if (loot.getEnchantments().isEmpty()) {
            return List.of();
        }
        List<Enchantment> entries = new ArrayList<>(loot.getEnchantments().size());
        for (IrisEnchantment enchantment : loot.getEnchantments()) {
            entries.add(new EnchantmentRecipe(enchantment, random));
        }
        return entries;
    }

    @Override
    public List<? extends Attribute> attributes() {
        if (loot.getAttributes().isEmpty()) {
            return List.of();
        }
        List<Attribute> entries = new ArrayList<>(loot.getAttributes().size());
        for (IrisAttributeModifier attribute : loot.getAttributes()) {
            entries.add(new AttributeRecipe(attribute, random));
        }
        return entries;
    }

    @Override
    public List<String> lore() { return MinecraftLootTable.lore(loot.getLore()); }

    private record EnchantmentRecipe(IrisEnchantment enchantment, RNG random) implements Enchantment {
        @Override
        public String name() { return enchantment.getEnchantment(); }
        @Override
        public double chance() { return enchantment.getChance(); }
        @Override
        public int level() { return enchantment.getLevel(random); }
    }

    private record AttributeRecipe(IrisAttributeModifier modifier, RNG random) implements Attribute {
        @Override
        public String attribute() { return modifier.getAttribute(); }
        @Override
        public String name() { return modifier.getName(); }
        @Override
        public String operation() { return modifier.getOperation(); }
        @Override
        public double chance() { return modifier.getChance(); }
        @Override
        public double amount() { return modifier.getAmount(random); }
    }
}
