package art.arcane.iris.probe;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.Test;

import java.util.List;
import java.util.StringJoiner;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class TidalReachBlockColorTest {
    private static final List<String> KEYS = List.of(
            "minecraft:water", "minecraft:packed_ice", "minecraft:grass_block", "minecraft:moss_block",
            "minecraft:mossy_cobblestone", "minecraft:sand", "minecraft:red_sandstone", "minecraft:gravel", "minecraft:mud",
            "minecraft:clay", "minecraft:dirt", "minecraft:podzol", "minecraft:mycelium", "minecraft:oak_leaves",
            "minecraft:oak_log", "minecraft:stripped_birch_wood", "minecraft:snow_block", "minecraft:stone",
            "minecraft:deepslate", "minecraft:andesite", "minecraft:diorite", "minecraft:granite", "minecraft:tuff",
            "minecraft:obsidian", "minecraft:ice_leaves_of_snow[x=1]", "minecraft:waterlogged_mud");

    @Test
    public void blockColoursKeepTheirFirstMatchingFamily() {
        StringJoiner colours = new StringJoiner(" ");
        for (String key : KEYS) {
            NativeBlockState state = mock(NativeBlockState.class);
            when(state.key()).thenReturn(key);
            colours.add(key + "=" + Integer.toHexString(TidalReachProbe.blockColor(state)));
        }

        assertEquals("minecraft:water=3060c0 minecraft:packed_ice=a0c0f0 minecraft:grass_block=60a040 minecraft:moss_block=60a040 minecraft:mossy_cobblestone=60a040 minecraft:sand=d8cc90 minecraft:red_sandstone=d8cc90 minecraft:gravel=908880 minecraft:mud=706860 minecraft:clay=706860 minecraft:dirt=806040 minecraft:podzol=806040 minecraft:mycelium=806040 minecraft:oak_leaves=306820 minecraft:oak_log=604020 minecraft:stripped_birch_wood=604020 minecraft:snow_block=f0f0f0 minecraft:stone=888888 minecraft:deepslate=888888 minecraft:andesite=888888 minecraft:diorite=888888 minecraft:granite=888888 minecraft:tuff=888888 minecraft:obsidian=70a050 minecraft:ice_leaves_of_snow[x=1]=a0c0f0 minecraft:waterlogged_mud=3060c0", colours.toString());
    }
}
