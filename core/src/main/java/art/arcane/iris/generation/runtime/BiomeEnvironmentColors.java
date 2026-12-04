package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.value.IrisColor;
import art.arcane.iris.studio.render.RenderType;
import art.arcane.volmlib.util.math.M;

import java.awt.Color;

/** The preview colour of a column: its region's and biome's colours, shaded by how high its terrain reaches. */
final class BiomeEnvironmentColors {
    private BiomeEnvironmentColors() {
    }

    static Color preview(BiomeEnvironment environment, int terrainHeight, int worldHeight, Engine engine) {
        IrisRegion region = environment.region();
        IrisBiome biome = environment.biome();
        double heightFactor = M.lerpInverse(0, worldHeight, terrainHeight);
        Color irc = region.getColor(environment::data, RenderType.BIOME);
        Color ibc = biome.getColor(engine, RenderType.BIOME);
        Color rc = irc != null ? irc : Color.GREEN.darker();
        Color bc = ibc != null ? ibc : biome.isAquatic() ? Color.BLUE : Color.YELLOW;

        return IrisColor.blend(rc, bc, bc, Color.getHSBColor(0, 0, (float) heightFactor));
    }
}
