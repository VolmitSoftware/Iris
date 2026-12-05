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

package art.arcane.iris.world.entity;

import art.arcane.iris.command.IrisCommand;
import art.arcane.iris.generation.decoration.IrisSurface;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.RegistryListEntityType;
import art.arcane.iris.pack.schema.annotation.RegistryListSpecialEntity;
import art.arcane.iris.pack.schema.annotation.Required;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.structure.placement.LootResolver;
import art.arcane.iris.world.loot.IrisItemRecipe;
import art.arcane.iris.world.loot.IrisLoot;
import art.arcane.iris.world.loot.IrisLootReference;
import art.arcane.volmlib.nativelib.entity.NativeEntityOptions;
import art.arcane.volmlib.nativelib.entity.NativeEntityType;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.math.RNG;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.Locale;
import java.util.function.BiConsumer;

@SuppressWarnings("ALL")
@Accessors(chain = true)
@NoArgsConstructor

@Description("Represents an iris entity.")
@Data
@EqualsAndHashCode(callSuper = false)
public class IrisEntity extends IrisRegistrant implements NativeEntityOptions {
    private static final int PASSENGER_SEED = 234858;
    private static final int LEASH_HOLDER_SEED = 234548;

    @Required
    @RegistryListEntityType
    @Description("The namespaced key of the entity type to spawn, such as minecraft:zombie or alexsmobs:grizzly_bear. To spawn a mob from another plugin or provider, set this type to unknown and define the special type.")
    private String type = null;

    @Description("The SpawnReason name to spawn the entity with, such as NATURAL or COMMAND.")
    private String reason = null;

    @Description("The custom name of this entity")
    private String customName = "";

    @Description("Should the name on this entity be visible even if you arent looking at it.")
    private boolean customNameVisible = false;

    @Description("If this entity type is a mob, should it be aware of it's surroundings & interact with the world.")
    private boolean aware = true;

    @Description("If this entity type is a creature, should it have ai goals.")
    private boolean ai = true;

    @Description("Should this entity be glowing")
    private boolean glowing = false;

    @Description("Should gravity apply to this entity")
    private boolean gravity = true;

    @Description("When an entity is invulnerable it can only be damaged by players increative mode.")
    private boolean invulnerable = false;

    @Description("When an entity is silent it will not produce any sound.")
    private boolean silent = false;

    @Description("Should this entity be allowed to pickup items")
    private boolean pickupItems = false;

    @Description("Allow normal distance despawning. keepEntity and world.forcePersistEntities override this setting.")
    private boolean removable = true;

    @Description("Entity helmet equipment")
    private IrisLoot helmet = null;

    @Description("Entity chestplate equipment")
    private IrisLoot chestplate = null;

    @Description("Entity boots equipment")
    private IrisLoot boots = null;

    @Description("Entity leggings equipment")
    private IrisLoot leggings = null;

    @Description("Entity main hand equipment")
    private IrisLoot mainHand = null;

    @Description("Entity off hand equipment")
    private IrisLoot offHand = null;

    @Description("Make other entities ride this entity")
    @ArrayType(min = 1, type = IrisEntity.class)
    private KList<IrisEntity> passengers = new KList<>();

    @Description("Attribute modifiers for this entity")
    @ArrayType(min = 1, type = IrisAttributeModifier.class)
    private KList<IrisAttributeModifier> attributes = new KList<>();

    @Description("Loot tables for drops. Only the tables list is honored for entities; mode and multiplier are ignored, and the tables replace vanilla drops entirely.")
    private IrisLootReference loot = new IrisLootReference();

    @Description("If specified, this entity will be leashed by this entity. I.e. THIS ENTITY Leashed by SPECIFIED. This has no effect on EnderDragons, Withers, Players, or Bats.Non-living entities excluding leashes will not persist as leashholders.")
    private IrisEntity leashHolder = null;

    @Description("If specified, this entity will spawn with an effect")
    private IrisEffect spawnEffect = null;

    @Description("Simply moves the entity from below the surface slowly out of the ground as a spawn-in effect")
    private boolean spawnEffectRiseOutOfGround = false;

    @Description("The main gene for a panda if the entity type is a panda. One of NORMAL, LAZY, WORRIED, PLAYFUL, BROWN, WEAK or AGGRESSIVE.")
    private String pandaMainGene = null;

    @Description("The hidden gene for a panda if the entity type is a panda. One of NORMAL, LAZY, WORRIED, PLAYFUL, BROWN, WEAK or AGGRESSIVE.")
    private String pandaHiddenGene = null;

    @Description("The this entity is ageable, set it's baby status")
    private boolean baby = false;

    @Description("If the entity should never be culled.")
    private boolean keepEntity = false;

    @Description("The surface type to spawn this mob on")
    private IrisSurface surface = IrisSurface.LAND;

    @RegistryListSpecialEntity
    @Description("Create a mob from another plugin, such as Mythic Mobs. Should be in the format of a namespace of PluginName:MobName")
    private String specialType = "";

    @Description("Set to true if you want to apply all of the settings here to the mob, even though an external plugin has already done so.")
    private boolean applySettingsToCustomMobAnyways = false;

    @ArrayType(min = 1, type = IrisCommand.class)
    @Description("Run raw commands when this entity is spawned. Use {x}, {y}, and {z} for location. /summon pig {x} {y} {z}")
    private KList<IrisCommand> rawCommands = new KList<>();

    public String spawnCategory() {
        IrisPlatform platform = IrisPlatforms.getOrNull();
        if (platform == null || type == null || type.isBlank()) {
            return "misc";
        }
        PlatformRegistries registries = platform.registries();
        NativeEntityType resolved = registries == null ? null : registries.entity(type.trim().toLowerCase(Locale.ROOT));
        String category = resolved == null ? null : resolved.spawnCategory();
        return category == null || category.isBlank() ? "misc" : category;
    }

    public boolean isSpecialType() {
        return specialType != null && !specialType.equals("");
    }

    /**
     * The RNG of the passenger at {@code index}, derived from this entity's spawn RNG.
     */
    public RNG passengerRng(RNG spawnRng, int index) {
        return spawnRng.nextParallelRNG(PASSENGER_SEED + index);
    }

    /**
     * The RNG of the leash holder, derived from this entity's spawn RNG.
     */
    public RNG leashHolderRng(RNG spawnRng) {
        return spawnRng.nextParallelRNG(LEASH_HOLDER_SEED);
    }

    /**
     * Rolls each configured equipment item's rarity, slot by slot, and hands every item that passes to the
     * platform, which builds it with the same RNG before the next slot rolls.
     */
    public void rollEquipment(RNG spawnRng, BiConsumer<EntityEquipmentSlot, IrisItemRecipe> equip) {
        rollSlot(spawnRng, EntityEquipmentSlot.HEAD, helmet, equip);
        rollSlot(spawnRng, EntityEquipmentSlot.CHEST, chestplate, equip);
        rollSlot(spawnRng, EntityEquipmentSlot.LEGS, leggings, equip);
        rollSlot(spawnRng, EntityEquipmentSlot.FEET, boots, equip);
        rollSlot(spawnRng, EntityEquipmentSlot.MAIN_HAND, mainHand, equip);
        rollSlot(spawnRng, EntityEquipmentSlot.OFF_HAND, offHand, equip);
    }

    private static void rollSlot(RNG spawnRng, EntityEquipmentSlot slot, IrisLoot item, BiConsumer<EntityEquipmentSlot, IrisItemRecipe> equip) {
        if (item != null && LootResolver.oneIn(spawnRng, item.getRarity())) {
            equip.accept(slot, new IrisItemRecipe(item, spawnRng));
        }
    }

    @Override
    public String getFolderName() {
        return "entities";
    }

    @Override
    public String getTypeName() {
        return "Entity";
    }
}
