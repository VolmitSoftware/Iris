package art.arcane.iris.generation.subterrain;

import art.arcane.iris.pack.value.IrisRange;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.function.UnaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class SubterrainDefinitionValidationTest {
    private static final String PLACEMENT = "Invalid subterrain dimensions or placement settings";

    @Test
    public void shapeLimitsAcceptTheirEdgesAndRejectOneStepPast() {
        accepts(f -> f.setLength(16));
        rejects(PLACEMENT, f -> f.setLength(15));
        accepts(f -> f.setLength(2048));
        rejects(PLACEMENT, f -> f.setLength(2049));
        accepts(f -> f.setRadius(6));
        rejects(PLACEMENT, f -> f.setRadius(5));
        accepts(f -> f.setRadius(256).setSpacing(8192));
        rejects(PLACEMENT, f -> f.setRadius(257).setSpacing(8192));
        accepts(f -> f.setHeight(8).setFluidDepth(0));
        rejects(PLACEMENT, f -> f.setHeight(7).setFluidDepth(0));
        accepts(f -> f.setHeight(192));
        rejects(PLACEMENT, f -> f.setHeight(193));
        accepts(f -> f.setChimneyHeight(0));
        rejects(PLACEMENT, f -> f.setChimneyHeight(-1));
        accepts(f -> f.setChimneyHeight(96));
        rejects(PLACEMENT, f -> f.setChimneyHeight(97));
        rejects(PLACEMENT, f -> f.setId("bad id"));
    }

    @Test
    public void spacingProbabilityAndFluidLimitsAcceptTheirEdgesAndRejectOneStepPast() {
        accepts(f -> f.setSpacing(72));
        rejects(PLACEMENT, f -> f.setSpacing(71));
        accepts(f -> f.setSpacing(8192));
        rejects(PLACEMENT, f -> f.setSpacing(8193));
        accepts(f -> f.setProbability(0));
        rejects(PLACEMENT, f -> f.setProbability(-0.01));
        rejects(PLACEMENT, f -> f.setProbability(1.01));
        rejects(PLACEMENT, f -> f.setProbability(Double.NaN));
        accepts(f -> f.setFluidDepth(0));
        rejects(PLACEMENT, f -> f.setFluidDepth(-1));
        accepts(f -> f.setFluidDepth(10));
        rejects(PLACEMENT, f -> f.setFluidDepth(11));
    }

    @Test
    public void formationLimitsAcceptTheirEdgesAndRejectOneStepPast() {
        accepts(f -> f.setTerraceCount(2));
        rejects(PLACEMENT, f -> f.setTerraceCount(1));
        accepts(f -> f.setTerraceCount(16));
        rejects(PLACEMENT, f -> f.setTerraceCount(17));
        rejects(PLACEMENT, f -> f.setPillarSpacing(-1));
        accepts(f -> f.setPillarSpacing(128));
        rejects(PLACEMENT, f -> f.setPillarSpacing(129));
        rejects(PLACEMENT, f -> f.setFormationFraction(-0.01));
        accepts(f -> f.setFormationFraction(0.4));
        rejects(PLACEMENT, f -> f.setFormationFraction(0.41));
        rejects(PLACEMENT, f -> f.setFormationFraction(Double.NaN));
        accepts(f -> f.setFamily(IrisSubterrainFamily.TECTONIC_FAULT).setLength(200));
        rejects(PLACEMENT, f -> f.setFamily(IrisSubterrainFamily.TECTONIC_FAULT).setLength(199));
    }

    @Test
    public void rangeMaterialAndKeyChecksNameWhatIsWrong() {
        rejects("Invalid subterrain world Y range", f -> f.setWorldYRange(null));
        rejects("Invalid subterrain world Y range", f -> f.setWorldYRange(new IrisRange(10, 5)));
        accepts(f -> f.setSolid("minecraft:stone[axis=y]"));
        rejects("Invalid subterrain solid block state", f -> f.setSolid("minecraft:air"));
        rejects("Invalid subterrain solid block state", f -> f.setSolid("Stone!"));
        accepts(f -> f.setBiome(""));
        rejects("Invalid subterrain biome key", f -> f.setBiome("bad biome"));
        rejects("Invalid subterrain region key", f -> f.setAllowedRegions(new KList<String>().qadd("bad region")));
    }

    @Test
    public void definitionKeepsTheFeatureSettingsAndAnIdDerivedSalt() {
        SubterrainPlanner.Definition definition = SubterrainPlanner.Definition.from(feature().setId(" cenote ")
                .setWorldYRange(new IrisRange(-63.5, 95.5)));
        assertEquals("cenote", definition.id());
        assertEquals(IrisSubterrainFluid.WATER, definition.fluid());
        assertEquals(-63, definition.minY());
        assertEquals(95, definition.maxY());
        assertEquals(3613134592269202221L, definition.seedSalt());
        assertEquals(IrisSubterrainFluid.LAVA,
                SubterrainPlanner.Definition.from(feature().setFamily(IrisSubterrainFamily.LAVA_TUBE)).fluid());
    }

    private static void accepts(UnaryOperator<IrisSubterrainFeature> change) {
        SubterrainPlanner.Definition.from(change.apply(feature()));
    }

    private static void rejects(String reason, UnaryOperator<IrisSubterrainFeature> change) {
        IrisSubterrainFeature feature = change.apply(feature());
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> SubterrainPlanner.Definition.from(feature));
        assertTrue(failure.getMessage(), failure.getMessage().startsWith(reason));
    }

    private static IrisSubterrainFeature feature() {
        return new IrisSubterrainFeature().setId("cenote").setFamily(IrisSubterrainFamily.CENOTE)
                .setProbability(1).setWorldYRange(new IrisRange(-64, 96)).setBiome("subterranean/example")
                .setPillarSpacing(0).setFormationFraction(0);
    }
}
