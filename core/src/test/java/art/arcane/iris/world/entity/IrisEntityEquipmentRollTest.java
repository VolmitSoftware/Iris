package art.arcane.iris.world.entity;

import art.arcane.iris.world.loot.IrisLoot;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class IrisEntityEquipmentRollTest {
    @Test
    public void configuredSlotsThatPassTheirRarityAreEquippedInSlotOrder() {
        IrisEntity entity = new IrisEntity()
                .setOffHand(new IrisLoot().setType("minecraft:shield"))
                .setHelmet(new IrisLoot().setType("minecraft:iron_helmet"))
                .setBoots(new IrisLoot().setType("minecraft:diamond_boots").setRarity(Integer.MAX_VALUE));
        List<EntityEquipmentSlot> equipped = new ArrayList<>();

        entity.rollEquipment(new RNG(5L), (slot, recipe) -> equipped.add(slot));

        assertEquals(List.of(EntityEquipmentSlot.HEAD, EntityEquipmentSlot.OFF_HAND), equipped);
    }

    @Test
    public void passengersAndTheLeashHolderGetTheirOwnDerivedRngs() {
        IrisEntity entity = new IrisEntity();
        RNG spawnRng = new RNG(5L);

        assertEquals(entity.passengerRng(spawnRng, 1).nextLong(), entity.passengerRng(new RNG(5L), 1).nextLong());
        assertNotEquals(entity.passengerRng(spawnRng, 0).nextLong(), entity.passengerRng(spawnRng, 1).nextLong());
        assertNotEquals(entity.leashHolderRng(spawnRng).nextLong(), entity.passengerRng(spawnRng, 0).nextLong());
    }
}
