package art.arcane.iris.generation.biome;

import art.arcane.iris.generation.terrain.IrisDimensionTypeOptions;

import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.pack.validation.PackCompatReport;
import art.arcane.iris.pack.datapack.IDataFixer;
import art.arcane.iris.pack.datapack.v1206.DataFixerV1206;
import art.arcane.iris.pack.datapack.v1217.DataFixerV1217;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class IrisBiomeCustomCompatTest {
    private static final IDataFixer PASSTHROUGH = new IDataFixer() {
        @Override
        public JSONObject resolve(IDataFixer.Dimension dimension, art.arcane.iris.generation.terrain.IrisDimensionTypeOptions options) {
            return new JSONObject();
        }

        @Override
        public void fixDimension(IDataFixer.Dimension dimension, JSONObject json) {
        }
    };

    private static ContentGate gateWithEntities(String... present) {
        List<String> entities = new ArrayList<>();
        entities.add("minecraft:pig");
        entities.addAll(List.of(present));
        PlatformRegistries registries = mock(PlatformRegistries.class);
        when(registries.blockKeys()).thenReturn(List.of("minecraft:stone"));
        when(registries.entityKeys()).thenReturn(entities);
        return new ContentGate(registries, Map.of(), new PackCompatReport());
    }

    private static IrisBiomeCustom customBiome() {
        IrisBiomeCustom biome = new IrisBiomeCustom();
        biome.setId("sulfur_grotto");
        biome.setSpawnRarity(1);
        biome.setSpawns(new KList<>(
                new IrisBiomeCustomSpawn().setType("minecraft:zombie"),
                new IrisBiomeCustomSpawn().setType("minecraft:camel")));
        return biome;
    }

    @Test
    public void generateJsonOmitsSpawnWhoseEntityTypeIsMissing() {
        JSONObject json = new JSONObject(customBiome().generateJson(PASSTHROUGH, gateWithEntities("minecraft:zombie")));
        JSONArray monsters = json.getJSONObject("spawners").getJSONArray("misc");

        assertEquals(1, monsters.length());
        assertEquals("minecraft:zombie", monsters.getJSONObject(0).getString("type"));
        assertFalse(json.getJSONObject("spawners").toString().contains("minecraft:camel"));
    }

    @Test
    public void generateJsonKeepsEverySpawnWhenAllEntitiesArePresent() {
        JSONObject json = new JSONObject(customBiome()
                .generateJson(PASSTHROUGH, gateWithEntities("minecraft:zombie", "minecraft:camel")));

        assertEquals(2, json.getJSONObject("spawners").getJSONArray("misc").length());
    }

    @Test
    public void generateJsonKeepsEverySpawnWhenRegistryCannotBeConsulted() {
        // Registry not ready (modded early boot): UNKNOWN must never behave like MISSING.
        PlatformRegistries registries = mock(PlatformRegistries.class);
        when(registries.blockKeys()).thenReturn(List.of());
        when(registries.entityKeys()).thenReturn(List.of());
        ContentGate gate = new ContentGate(registries, Map.of(), new PackCompatReport());

        JSONObject json = new JSONObject(customBiome().generateJson(PASSTHROUGH, gate));

        assertEquals(2, json.getJSONObject("spawners").getJSONArray("misc").length());
    }

    @Test
    public void generateJsonWritesNoSpawnersWhenEveryEntityIsMissing() {
        JSONObject json = new JSONObject(customBiome().generateJson(PASSTHROUGH, gateWithEntities()));

        assertEquals(0, json.getJSONObject("spawners").length());
    }

    @Test
    public void everyFixerKeepsMissingEntitiesOut() {
        for (IDataFixer fixer : List.of(new DataFixerV1206(), new DataFixerV1217())) {
            JSONObject json = new JSONObject(customBiome().generateJson(fixer, gateWithEntities("minecraft:zombie")));
            JSONArray spawns = json.getJSONObject("spawners").getJSONArray("misc");

            assertEquals(1, spawns.length());
            assertEquals("minecraft:zombie", spawns.getJSONObject(0).getString("type"));
        }
    }

    @Test
    public void generateJsonOmitsAMissingParticle() {
        IrisBiomeCustom biome = biomeWithParticle("firefly");

        JSONObject old = new JSONObject(biome.generateJson(new DataFixerV1206(), gateWithParticles("minecraft:ash")));
        JSONObject current = new JSONObject(biome.generateJson(new DataFixerV1217(), gateWithParticles("minecraft:ash")));

        assertFalse(old.getJSONObject("effects").has("particle"));
        assertFalse(current.getJSONObject("attributes").has("minecraft:visual/ambient_particles"));
    }

    @Test
    public void generateJsonKeepsAPresentParticle() {
        JSONObject json = new JSONObject(biomeWithParticle("firefly")
                .generateJson(PASSTHROUGH, gateWithParticles("minecraft:ash", "minecraft:firefly")));

        assertEquals("minecraft:firefly", json.getJSONObject("effects").getJSONObject("particle")
                .getJSONObject("options").getString("type"));
    }

    @Test
    public void generateJsonKeepsTheParticleWhenTheRegistryCannotBeRead() {
        JSONObject json = new JSONObject(biomeWithParticle("firefly").generateJson(PASSTHROUGH, gateWithParticles()));

        assertTrue(json.getJSONObject("effects").has("particle"));
    }

    private static IrisBiomeCustom biomeWithParticle(String particle) {
        return new IrisBiomeCustom().setId("lantern_grotto")
                .setAmbientParticle(new IrisBiomeCustomParticle().setParticle(particle));
    }

    private static ContentGate gateWithParticles(String... present) {
        PlatformRegistries registries = mock(PlatformRegistries.class);
        when(registries.blockKeys()).thenReturn(List.of("minecraft:stone"));
        when(registries.particleKeys()).thenReturn(List.of(present));
        return new ContentGate(registries, Map.of(), new PackCompatReport());
    }
}
