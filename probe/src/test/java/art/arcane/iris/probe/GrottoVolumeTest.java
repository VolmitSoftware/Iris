package art.arcane.iris.probe;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.Test;

import java.util.List;
import java.util.StringJoiner;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class GrottoVolumeTest {
    private static final List<String> SOLID_KEYS = List.of(
            "minecraft:water", "minecraft:stone[waterlogged=true]", "minecraft:seagrass", "minecraft:kelp_plant",
            "minecraft:lava", "minecraft:pointed_dripstone[thickness=tip]", "minecraft:oak_leaves",
            "minecraft:grass_block", "minecraft:moss_block", "minecraft:mossy_cobblestone", "minecraft:sand",
            "minecraft:red_sandstone", "minecraft:gravel", "minecraft:mud", "minecraft:clay", "minecraft:dirt",
            "minecraft:podzol", "minecraft:mycelium", "minecraft:oak_log", "minecraft:stripped_birch_wood",
            "minecraft:snow_block", "minecraft:packed_ice", "minecraft:deepslate", "minecraft:cobbled_deepslate",
            "minecraft:tuff", "minecraft:stone", "minecraft:andesite", "minecraft:diorite", "minecraft:granite",
            "minecraft:obsidian", "minecraft:terracotta");
    private static final List<String> OPEN_KEYS = List.of(
            "minecraft:torch", "minecraft:azalea_leaves", "minecraft:water", "minecraft:short_grass");

    @Test
    public void blockCodesKeepTheirKindAndColour() {
        StringJoiner codes = new StringJoiner(" ");
        codes.add(Integer.toHexString(GrottoVolume.code(null)));
        codes.add(Integer.toHexString(GrottoVolume.code(state("minecraft:air", true, false))));
        for (String key : SOLID_KEYS) {
            codes.add(key + "=" + Integer.toHexString(GrottoVolume.code(state(key, false, true))));
        }
        for (String key : OPEN_KEYS) {
            codes.add(key + "~" + Integer.toHexString(GrottoVolume.code(state(key, false, false))));
        }

        assertEquals("0 0 minecraft:water=22f62c8 minecraft:stone[waterlogged=true]=22f62c8 minecraft:seagrass=22f62c8 minecraft:kelp_plant=22f62c8 minecraft:lava=3e06010 minecraft:pointed_dripstone[thickness=tip]=4907860 minecraft:oak_leaves=42f6a22 minecraft:grass_block=ff5f9f3f minecraft:moss_block=ff5f9f3f minecraft:mossy_cobblestone=ff5f9f3f minecraft:sand=ffd8cc90 minecraft:red_sandstone=ffd8cc90 minecraft:gravel=ff908880 minecraft:mud=ff706860 minecraft:clay=ff706860 minecraft:dirt=ff806040 minecraft:podzol=ff806040 minecraft:mycelium=ff806040 minecraft:oak_log=ff604020 minecraft:stripped_birch_wood=ff604020 minecraft:snow_block=ffe8eef8 minecraft:packed_ice=ffe8eef8 minecraft:deepslate=ff5c5c62 minecraft:cobbled_deepslate=ff5c5c62 minecraft:tuff=ff5c5c62 minecraft:stone=ff8a8a8a minecraft:andesite=ff8a8a8a minecraft:diorite=ff8a8a8a minecraft:granite=ff8a8a8a minecraft:obsidian=ff9a8a6a minecraft:terracotta=ff9a8a6a minecraft:torch~0 minecraft:azalea_leaves~42f6a22 minecraft:water~22f62c8 minecraft:short_grass~0", codes.toString());
    }

    private static NativeBlockState state(String key, boolean air, boolean solid) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn(key);
        when(state.isAir()).thenReturn(air);
        when(state.isSolid()).thenReturn(solid);
        return state;
    }
}
