package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.decoration.IrisDecorationPart;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.hydrology.config.IrisCavePoolPolicy;
import art.arcane.iris.generation.hydrology.config.IrisCrevasseBottom;
import art.arcane.iris.generation.hydrology.config.IrisCrevasses;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyPolicy;
import art.arcane.iris.generation.hydrology.plan.HydrologySettings;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisServices;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class CavePoliciesTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final IrisDimension dimension = new IrisDimension();
    private final IrisRegion region = new IrisRegion();
    private final IrisBiome plain = new IrisBiome();
    private final IrisBiome ice = new IrisBiome();

    @Test
    public void aPackWithoutCavePoliciesAsksForNoneAnywhere() {
        CavePolicies policies = compile();
        assertTrue(policies.empty());
        assertEquals(0D, policies.crevasseChance(), 0D);
        assertFalse(policies.planted());
        assertNull(policies.at(plain, region));
        assertNull(policies.at(null, null));
        assertEquals(0.15F, policies.density(), 0F);
    }

    @Test
    public void everyPoolValueFallsBackOnItsOwn() {
        IrisMaterialPalette bed = palette("minecraft:sulfur");
        IrisMaterialPalette rim = palette("minecraft:calcite");
        dimension.setHydrologyPolicy(new IrisHydrologyPolicy().setCavePools(new IrisCavePoolPolicy().setMaxDepth(6).setRim(rim).setRimWidth(3)));
        region.setHydrologyPolicy(new IrisHydrologyPolicy().setFluid("water").setCavePools(new IrisCavePoolPolicy().setMaxArea(900).setMaxDepth(7)));
        ice.setHydrologyPolicy(new IrisHydrologyPolicy().setCavePools(new IrisCavePoolPolicy().setDensity(3D).setBed(bed)
                .setRadius(new KList<>(8, 22)).setCut(2).setSteps(4)));

        CavePolicies policies = compile();
        assertFalse(policies.empty());
        assertEquals("candidate sites are drawn for the busiest biome", 3F, policies.density(), 0F);
        CavePolicy policy = policies.at(ice, region);
        assertEquals("water", policy.fluid());
        CavePolicy.Pools pools = policy.pools();
        assertEquals(3F, pools.density(), 0F);
        assertSame(bed, pools.bed());
        assertSame("the rim comes from the dimension", rim, pools.rim());
        assertEquals(3, pools.rimWidth());
        assertEquals("the region is nearer than the dimension", 7, pools.maxDepth());
        assertEquals(900, pools.maxArea());
        assertEquals("what nobody sets comes from hydrology.underground.cavePools", 6, pools.minArea());
        assertEquals(new HydrologySettings.IntRange(0, 1), pools.freeboard());
        assertEquals(new HydrologySettings.IntRange(8, 22), pools.radius());
        assertEquals(2, pools.cut());
        assertEquals(4, pools.steps());
        assertNull(pools.crust());
        assertEquals(1D, pools.crustCover(), 0D);
        assertFalse(pools.plants().grow());

        CavePolicy.Pools outside = policies.at(plain, null).pools();
        assertEquals(0.15F, outside.density(), 0F);
        assertEquals(new HydrologySettings.IntRange(15, 15), outside.radius());
        assertEquals(0, outside.cut());
        assertEquals(1, outside.steps());
        assertSame("one answer per biome and region", policy, policies.at(ice, region));
    }

    @Test
    public void crevassesAreInheritedWhole() {
        region.setHydrologyPolicy(new IrisHydrologyPolicy().setCrevasses(new IrisCrevasses().setChance(0.5D).setLid(palette("minecraft:ice"))));
        ice.setHydrologyPolicy(new IrisHydrologyPolicy().setCrevasses(new IrisCrevasses().setBottom(new IrisCrevasseBottom().setFluid("water"))));

        CavePolicies policies = compile();
        assertEquals(0.5D, policies.crevasseChance(), 0D);
        assertEquals(0.5D, policies.at(plain, region).crevasses().chance(), 0D);
        assertNotNull(policies.at(plain, region).crevasses().lid());
        CavePolicy.Crevasses own = policies.at(ice, region).crevasses();
        assertEquals(0.12D, own.chance(), 0D);
        assertNull("a scope that sets crevasses replaces the inherited ones", own.lid());
        assertEquals("water", own.fluid());
        assertEquals(new HydrologySettings.IntRange(18, 34), own.length());
        assertEquals(new HydrologySettings.IntRange(2, 4), own.width());
        assertEquals(new HydrologySettings.IntRange(7, 11), own.depth());
        assertEquals(new HydrologySettings.IntRange(1, 2), own.bottomDepth());
        assertSame("scopes that inherit the same block share it", policies.at(plain, region).crevasses(), policies.at(null, region).crevasses());
        assertNull("pools stay the dimension's own", policies.at(ice, region).pools());
        assertNull(policies.at(plain, null));
    }

    @Test
    public void aBiomeLoadedAgainKeepsItsSettings() {
        ice.setLoadKey("carving/ice");
        region.setLoadKey("frozen");
        ice.setHydrologyPolicy(new IrisHydrologyPolicy().setCrevasses(new IrisCrevasses().setChance(0.4D)).setCavePools(new IrisCavePoolPolicy().setCut(2)));
        region.setHydrologyPolicy(new IrisHydrologyPolicy().setFluid("water"));
        CavePolicies policies = compile();
        IrisBiome again = new IrisBiome().setHydrologyPolicy(new IrisHydrologyPolicy().setCrevasses(new IrisCrevasses().setChance(0.4D)));
        again.setLoadKey("carving/ice");
        IrisRegion regionAgain = new IrisRegion();
        regionAgain.setLoadKey("frozen");
        assertSame(policies.at(ice, region), policies.at(again, regionAgain));
    }

    @Test
    public void aCaveThatPaintsItsOwnBiomeTakesPoolsAndCracksFromIt() {
        ice.setLoadKey("carving/ice");
        ice.setHydrologyPolicy(new IrisHydrologyPolicy().setFluid("water").setCrevasses(new IrisCrevasses()).setCavePools(new IrisCavePoolPolicy().setCut(2)));
        plain.setLoadKey("carving/plain");
        plain.setHydrologyPolicy(new IrisHydrologyPolicy().setCavePools(new IrisCavePoolPolicy().setCut(4)));
        CavePolicies policies = compile();
        CavePolicy painted = policies.at("carving/ice", plain, region);
        assertEquals(2, painted.pools().cut());
        assertNotNull(painted.crevasses());
        assertNull("the fluid stays that of the cave biome there", painted.fluid());
        assertSame(policies.at(plain, region), policies.at("", plain, region));
        assertSame("a biome no cave of the dimension holds", policies.at(plain, region), policies.at("carving/gone", plain, region));
        assertNull(policies.at("carving/ice", plain, region).pools().bed());
    }

    @Test
    public void biomesThatNamedCavesPaintCountAsCaveBiomes() throws Exception {
        File pack = temporaryFolder.newFolder("pack");
        write(pack, "dimensions/main.json", "{\"regions\": [\"region\"], \"caves\": [\"blue\"], \"hydrology\": {\"enabled\": true}}");
        write(pack, "regions/region.json", "{\"landBiomes\": [\"plains\"], \"caveBiomes\": [\"hollow\"]}");
        write(pack, "caves/blue.json", "{\"biome\": \"ice\", \"cavern\": {}}");
        write(pack, "biomes/plains.json", "{\"name\": \"Plains\"}");
        write(pack, "biomes/hollow.json", "{\"name\": \"Hollow\"}");
        write(pack, "biomes/ice.json", "{\"name\": \"Ice\", \"children\": [\"deep\"], \"hydrologyPolicy\": {\"crevasses\": {}}}");
        write(pack, "biomes/deep.json", "{\"name\": \"Deep\"}");
        IrisSettings previous = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        IrisServices.register(PreservationRegistry.class, mock(PreservationRegistry.class));
        IrisData data = IrisData.openRuntime(pack);
        try {
            IrisDimension main = data.getDimensionLoader().load("main");
            Collection<IrisBiome> caves = CavePolicies.caveBiomes(main, () -> data);
            assertEquals(Set.of("hollow", "ice", "deep"), caves.stream().map(IrisBiome::getLoadKey).collect(Collectors.toSet()));
            assertTrue(CavePolicies.crevasses(main, () -> data));
        } finally {
            data.close();
            IrisServices.remove(PreservationRegistry.class);
            IrisSettings.settings = previous;
        }
    }

    @Test
    public void everyLimitIsNamedWithTheFieldThatBreaksIt() {
        assertProblem(pools -> pools.setRadius(new KList<>(8, 23)),
                "x.cavePools.radius must stay within 1..22, got [8, 23]: with its walls a pool of radius 22 fills the three by three chunks it may write to");
        assertProblem(pools -> pools.setRadius(new KList<>(0, 5)), "x.cavePools.radius must stay within 1..22, got [0, 5]");
        assertProblem(pools -> pools.setRadius(new KList<>(9, 5)), "x.cavePools.radius has its min above its max");
        assertProblem(pools -> pools.setRadius(new KList<>(9)), "x.cavePools.radius must be written as [min, max]");
        assertProblem(pools -> pools.setMaxArea(2026), "x.cavePools.maxArea must stay within 1..2025, got 2026");
        assertProblem(pools -> pools.setMinArea(500), "x.cavePools.minArea 500 is above maxArea 400");
        assertProblem(pools -> pools.setFreeboard(new KList<>(0, 4)), "x.cavePools.freeboard max 4 must stay below maxDepth 4");
        assertProblem(pools -> pools.setMaxDepth(1), "x.cavePools.freeboard max 1 must stay below maxDepth 1");
        assertProblem(pools -> pools.setMaxDepth(17), "x.cavePools.maxDepth must stay within 1..16, got 17");
        assertProblem(pools -> pools.setDensity(9D), "x.cavePools.density must stay within 0..8, got 9.0");
        assertProblem(pools -> pools.setStreamChance(-1D), "x.cavePools.streamChance must stay within 0..1, got -1.0");
        assertProblem(pools -> pools.setCut(5), "x.cavePools.cut must stay within 0..4, got 5");
        assertProblem(pools -> pools.setCut(1).setSteps(9), "x.cavePools.steps must stay within 1..8, got 9");
        assertProblem(pools -> pools.setSteps(3), "x.cavePools.steps needs a cut of 1 or more: each step stands cut blocks above the last");
        assertProblem(pools -> pools.setRimWidth(0), "x.cavePools.rimWidth must stay within 1..6, got 0");
        assertProblem(pools -> pools.setCrustCover(1.5D), "x.cavePools.crustCover must stay within 0..1, got 1.5");
        assertProblem(pools -> pools.setCrust(new IrisMaterialPalette().qclear()), "x.cavePools.crust has no blocks: its palette is empty");
        assertProblem(pools -> pools.setDecorators(new KList<>(new IrisDecorator().setPartOf(IrisDecorationPart.CEILING))),
                "x.cavePools.decorators[0].partOf is CEILING");
        assertEquals(List.of(), problems(new IrisHydrologyPolicy().setCavePools(new IrisCavePoolPolicy().setRadius(new KList<>(1, 22))
                .setMaxArea(2025).setMaxDepth(16).setFreeboard(new KList<>(0, 15)).setCut(4).setSteps(8).setRimWidth(6).setCrustCover(0D))));

        assertCrevasseProblem(crevasses -> crevasses.setLength(new KList<>(7, 20)), "x.crevasses.length must stay within 8..40, got [7, 20]");
        assertCrevasseProblem(crevasses -> crevasses.setWidth(new KList<>(1, 3)), "x.crevasses.width must stay within 2..8, got [1, 3]");
        assertCrevasseProblem(crevasses -> crevasses.setDepth(new KList<>(4, 25)), "x.crevasses.depth must stay within 3..24, got [4, 25]");
        assertCrevasseProblem(crevasses -> crevasses.setLength(new KList<>(10, 20)),
                "x.crevasses.depth min 7 needs a length min of 11 or more: one end of a crack slopes out");
        assertCrevasseProblem(crevasses -> crevasses.setChance(2D), "x.crevasses.chance must stay within 0..1, got 2.0");
        assertCrevasseProblem(crevasses -> crevasses.setForkChance(2D), "x.crevasses.forkChance must stay within 0..1, got 2.0");
        assertCrevasseProblem(crevasses -> crevasses.setLidCover(-0.5D), "x.crevasses.lidCover must stay within 0..1, got -0.5");
        assertCrevasseProblem(crevasses -> crevasses.setWalls(new IrisMaterialPalette().qclear()), "x.crevasses.walls has no blocks");
        assertCrevasseProblem(crevasses -> crevasses.setBottom(new IrisCrevasseBottom().setFluid("water").setFill(palette("minecraft:powder_snow"))),
                "x.crevasses.bottom names both a fluid and a fill; keep one of them");
        assertCrevasseProblem(crevasses -> crevasses.setBottom(new IrisCrevasseBottom().setDepth(new KList<>(1, 7))),
                "x.crevasses.bottom.depth must stay within 1..6, got [1, 7]");
        assertCrevasseProblem(crevasses -> crevasses.setDepth(new KList<>(4, 8))
                        .setBottom(new IrisCrevasseBottom().setFluid("water").setDepth(new KList<>(1, 3))),
                "x.crevasses.bottom.depth max 3 must stay at least 2 below the depth min 4");
    }

    @Test
    public void theEngineRefusesWhatTheValidatorReports() {
        ice.setLoadKey("ice");
        ice.setHydrologyPolicy(new IrisHydrologyPolicy().setCavePools(new IrisCavePoolPolicy().setCut(9)));
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, this::compile);
        assertEquals("biome 'ice' hydrologyPolicy.cavePools.cut must stay within 0..4, got 9", failure.getMessage());

        ice.setHydrologyPolicy(new IrisHydrologyPolicy().setCrevasses(new IrisCrevasses().setBottom(new IrisCrevasseBottom().setFluid("magma"))));
        failure = assertThrows(IllegalArgumentException.class, this::compile);
        assertEquals("Unknown hydrology fluid profile 'magma' in biome 'ice' hydrologyPolicy.crevasses.bottom.fluid; fluids defines [water]",
                failure.getMessage());
    }

    @Test
    public void mixedRegionAndBiomeValuesNeverContradictEachOther() {
        region.setHydrologyPolicy(new IrisHydrologyPolicy().setCavePools(new IrisCavePoolPolicy().setMinArea(300).setFreeboard(new KList<>(2, 3))));
        ice.setHydrologyPolicy(new IrisHydrologyPolicy().setCavePools(new IrisCavePoolPolicy().setMaxArea(100).setMaxDepth(2)));
        CavePolicy.Pools pools = compile().at(ice, region).pools();
        assertEquals(100, pools.minArea());
        assertEquals(new HydrologySettings.IntRange(1, 1), pools.freeboard());
    }

    private void assertProblem(Consumer<IrisCavePoolPolicy> change, String expected) {
        IrisCavePoolPolicy pools = new IrisCavePoolPolicy();
        change.accept(pools);
        assertSingle(problems(new IrisHydrologyPolicy().setCavePools(pools)), expected);
    }

    private void assertCrevasseProblem(Consumer<IrisCrevasses> change, String expected) {
        IrisCrevasses crevasses = new IrisCrevasses();
        change.accept(crevasses);
        assertSingle(problems(new IrisHydrologyPolicy().setCrevasses(crevasses)), expected);
    }

    private static void assertSingle(List<String> problems, String expected) {
        assertEquals(problems.toString(), 1, problems.size());
        assertTrue(problems.getFirst(), problems.getFirst().startsWith(expected));
    }

    private List<String> problems(IrisHydrologyPolicy policy) {
        List<String> problems = new ArrayList<>();
        CavePolicyChecks.check("x", policy, dimension.getHydrologyPolicy(), new IrisHydrology().getUnderground().getCavePools(), null, problems::add);
        return problems;
    }

    private CavePolicies compile() {
        HydrologySettings settings = HydrologySettings.compile(new IrisHydrology().setEnabled(true), 1337L, 63, 0, 384);
        dimension.setHydrology(new IrisHydrology().setEnabled(true));
        return CavePolicies.compile(settings, dimension, List.of(region), List.of(plain, ice), null);
    }

    private static void write(File pack, String path, String json) throws Exception {
        Path file = pack.toPath().resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, json);
    }

    private static IrisMaterialPalette palette(String block) {
        return new IrisMaterialPalette().qclear().qadd(block);
    }
}
