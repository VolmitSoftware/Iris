package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisBedShape;
import art.arcane.iris.generation.hydrology.config.IrisChannelEdge;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ContourProfileTest {
    private static final HydrologyTier.Bars BARS = new HydrologyTier.Bars(true, 1f, 0.55f);
    private static final HydrologyTier.Contour STILL = new HydrologyTier.Contour(1.35f, 0f, 0f, 6f, 2.5f);
    private static final int HEAD = 70;
    private static final double HALF_WIDTH = 6D;
    private static final double REACH = 24D;
    private static final double EXACT = 1e-9D;
    private final ContourProfile profile = new ContourProfile(1337L);

    @Test
    public void waterSpreadsOverLowGroundOnly() {
        HydrologyTier tier = contoured(IrisBedShape.SHALLOW);
        assertEquals("low ground", 1.35D * HALF_WIDTH, profile.edge(site(tier, 0D), HEAD), 1e-6D);
        assertEquals("high ground", HALF_WIDTH, profile.edge(site(tier, 0D), HEAD + 10D), 1e-6D);
        assertEquals("ground that falls away below the water", HALF_WIDTH, profile.edge(site(tier, 0D), HEAD - 5D), 1e-6D);
    }

    @Test
    public void shorelineMovesSlowlyAlongTheChannel() {
        HydrologyTier tier = tier(IrisBedShape.SHALLOW, HydrologyTier.Contour.DEFAULT, HydrologyTier.Bars.DEFAULT);
        double widest = 0D;
        double narrowest = Double.MAX_VALUE;
        for (int x = 0; x < 400; x++) {
            double here = profile.edge(site(tier, 0D, x), HEAD + 1D);
            double next = profile.edge(site(tier, 0D, x + 1), HEAD + 1D);
            assertTrue("shoreline jumps at " + x, Math.abs(next - here) < 0.25D);
            widest = Math.max(widest, here);
            narrowest = Math.min(narrowest, here);
        }
        assertTrue("no variation", widest - narrowest > 0.5D);
    }

    @Test
    public void barsNarrowTheWaterInsideABendAndTheOutsideIsScoured() {
        HydrologyTier tier = tier(IrisBedShape.SHALLOW, STILL, BARS);
        double straight = profile.edge(site(tier, 0D), HEAD + 1D);
        assertTrue("inside", profile.edge(site(tier, 1D), HEAD + 1D) < 0.6D * straight);
        assertTrue("outside", profile.edge(site(tier, -1D), HEAD + 1D) > straight);
    }

    @Test
    public void barsGrowWithTheBend() {
        HydrologyTier tier = tier(IrisBedShape.SHALLOW, STILL, BARS);
        assertEquals("straight", 0D, profile.barWidth(site(tier, 0D)), EXACT);
        assertEquals("outside", 0D, profile.barWidth(site(tier, -1D)), EXACT);
        assertTrue("sharp bend", profile.barWidth(site(tier, 1D)) > profile.barWidth(site(tier, 0.6D)));
    }

    @Test
    public void barsRiseTowardTheirMiddle() {
        ContourProfile.Site site = site(tier(IrisBedShape.SHALLOW, STILL, BARS), 1D);
        ContourProfile.Land land = new ContourProfile.Land(HEAD + 8D, 0.1D, HEAD + 8D);
        double width = profile.barWidth(site);
        double middle = profile.bank(site, width / 2D, land, 0D, REACH);
        assertTrue("no rise from the water", middle > profile.bank(site, 0D, land, 0D, REACH) + 0.5D);
        assertTrue("no dip behind the bar", middle > profile.bank(site, width, land, 0D, REACH));
    }

    @Test
    public void straightShoresAlternateBetweenStepsAndSlopesAndOuterBanksStaySteep() {
        HydrologyTier tier = contoured(IrisBedShape.SHALLOW);
        ContourProfile.Land land = new ContourProfile.Land(HEAD + 12D, 0.2D, HEAD + 12D);
        int steps = 0;
        for (int x = 0; x < 1000; x++) {
            steps += Math.round(profile.bank(site(tier, 0D, x), 1D, land, 0D, REACH)) > HEAD ? 1 : 0;
            assertTrue("outer bank slides into the water at " + x, Math.round(profile.bank(site(tier, -1D, x), 1D, land, 0D, REACH)) > HEAD);
        }
        assertTrue("steps along " + steps + " of 1000 blocks", steps > 200 && steps < 800);
    }

    @Test
    public void tiersWithoutBarsAndNarrowChannelsGetNone() {
        HydrologyTier narrow = tier(IrisBedShape.SHALLOW, STILL, new HydrologyTier.Bars(true, (float) HALF_WIDTH + 1f, 0.55f));
        assertEquals("narrow", 0D, profile.barWidth(site(narrow, 1D)), EXACT);
        assertEquals("disabled", 0D, profile.barWidth(site(contoured(IrisBedShape.SHALLOW), 1D)), EXACT);
    }

    @Test
    public void bankClimbsAwayFromTheWaterAndEndsAtTheNaturalGround() {
        ContourProfile.Site site = site(contoured(IrisBedShape.SHALLOW), 0D);
        ContourProfile.Land land = new ContourProfile.Land(HEAD + 12D, 0.3D, HEAD + 12D);
        double previous = HEAD;
        for (double gap = 0D; gap <= REACH; gap += 0.5D) {
            double ground = profile.bank(site, gap, land, 0D, REACH);
            assertTrue("dips at " + gap, ground >= previous - EXACT);
            assertTrue("above the natural ground at " + gap, ground <= land.exact() + EXACT);
            previous = ground;
        }
        assertEquals(land.exact(), previous, EXACT);
    }

    @Test
    public void outerBankIsSteeperThanTheInnerBank() {
        HydrologyTier tier = contoured(IrisBedShape.SHALLOW);
        ContourProfile.Land land = new ContourProfile.Land(HEAD + 12D, 0.4D, HEAD + 12D);
        double inner = profile.bank(site(tier, 1D), 4D, land, 0D, REACH);
        double outer = profile.bank(site(tier, -1D), 4D, land, 0D, REACH);
        assertTrue("inner " + inner + " outer " + outer, outer > inner + 1D);
    }

    @Test
    public void groundBesideTheWaterHoldsItBack() {
        ContourProfile.Land deep = new ContourProfile.Land(HEAD - 20D, 0D, HEAD - 20D);
        ContourProfile.Site site = site(contoured(IrisBedShape.SHALLOW), 0D);
        assertEquals(HEAD, profile.hold(site, 1D, deep, REACH), EXACT);
        assertTrue("levee falls away", profile.hold(site, 10D, deep, REACH) < HEAD);
    }

    @Test
    public void flatGroundJustBelowTheWaterIsFilledAcrossTheBank() {
        ContourProfile.Site site = site(contoured(IrisBedShape.SHALLOW), 0D);
        ContourProfile.Land low = new ContourProfile.Land(HEAD - 1D, 0D, HEAD - 1D);
        ContourProfile.Land steep = new ContourProfile.Land(HEAD - 1D, 1D, HEAD - 1D);
        assertTrue("meadow", profile.hold(site, 10D, low, REACH) > HEAD);
        assertEquals("hillside", HEAD - 1D, profile.hold(site, 10D, steep, REACH), EXACT);
        assertEquals("past the bank", HEAD - 1D, profile.hold(site, REACH, low, REACH), EXACT);
    }

    @Test
    public void shallowBedSlopesFromOneBlockAtTheShoreToFullDepth() {
        HydrologyTier shallow = contoured(IrisBedShape.SHALLOW);
        HydrologyTier bowl = contoured(IrisBedShape.BOWL);
        double depth = shallow.depth((float) HALF_WIDTH);
        assertEquals(1, profile.bedCut(shallow, depth, 1D, 0, 0));
        assertEquals(Math.round(depth), profile.bedCut(shallow, depth, 0D, 0, 0));
        assertTrue(profile.bedCut(bowl, 8D, 0.75D, 0, 0) > profile.bedCut(shallow, 8D, 0.75D, 0, 0));
    }

    private static ContourProfile.Site site(HydrologyTier tier, double inside) {
        return site(tier, inside, 0);
    }

    private static ContourProfile.Site site(HydrologyTier tier, double inside, int x) {
        return new ContourProfile.Site(tier, HALF_WIDTH, HALF_WIDTH, inside, 1D, HEAD, HEAD, x, 0);
    }

    private static HydrologyTier contoured(IrisBedShape shape) {
        return tier(shape, STILL, HydrologyTier.Bars.DEFAULT);
    }

    private static HydrologyTier tier(IrisBedShape shape, HydrologyTier.Contour contour, HydrologyTier.Bars bars) {
        HydrologyTier.Form form = new HydrologyTier.Form(0f, 0f, 0, IrisChannelEdge.CONTOUR, contour, new HydrologyTier.Bed(shape, 0f), false,
                HydrologyTier.Meander.DEFAULT, bars, HydrologyTier.Rocks.DEFAULT);
        return new HydrologyTier("river", 0f, (float) HALF_WIDTH, (float) HALF_WIDTH, 0f, 0.45f, 0, false, 6, 1, 0, IrisBankStyle.SMOOTH,
                new HydrologyTier.Estuary(0, 1f), new HydrologyTier.Delta(0, 0f, 0), new IrisHydrologyMaterials(), "water", List.of(), form);
    }
}
