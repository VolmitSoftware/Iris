package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisBedShape;
import art.arcane.iris.generation.hydrology.config.IrisChannelEdge;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ContourProfileTest {
    private static final HydrologyTier.Bars BARS = new HydrologyTier.Bars(true, 1f, 0.7f);
    private static final int HEAD = 70;
    private static final double HALF_WIDTH = 6D;
    private static final double FLAT_SLOPE = 0D;
    private static final int MAX_FILL = 4;
    private static final HydrologyTier.Contour STILL = new HydrologyTier.Contour(1.35f, 0.55f, 0f, 0f, 6f, 2.5f);
    private final ContourProfile profile = new ContourProfile(1337L);

    @Test
    public void coreHoldsWaterOverABump() {
        assertTrue(column(contoured(IrisBedShape.SHALLOW), 0.5D * HALF_WIDTH * 0.55D, HEAD + 6D).wet());
    }

    @Test
    public void lowGroundFillsToTheSpread() {
        double nearSpread = HALF_WIDTH * 1.3D;
        assertTrue(column(contoured(IrisBedShape.SHALLOW), nearSpread, HEAD - 0.5D).wet());
    }

    @Test
    public void highGroundPastTheCoreIsLoweredButStaysDry() {
        double nearSpread = HALF_WIDTH * 1.3D;
        ContourProfile.Column column = column(contoured(IrisBedShape.SHALLOW), nearSpread, HEAD + 8D);
        assertFalse(column.wet());
        assertTrue(column.lowered() < HEAD + 8D);
        assertTrue(column.lowered() >= HEAD + 1D);
    }

    @Test
    public void groundFarBeyondTheEaseIsUntouched() {
        double far = HALF_WIDTH * 1.35D + 6D + 2.5D * HALF_WIDTH + 1D;
        assertEquals(HEAD + 12D, column(contoured(IrisBedShape.SHALLOW), far, HEAD + 12D).lowered(), 1e-9D);
    }

    @Test
    public void lowGroundBesideTheWaterIsRaisedIntoAShoulder() {
        double justPastSpread = HALF_WIDTH * 1.35D + 1D;
        ContourProfile.Column column = column(contoured(IrisBedShape.SHALLOW), justPastSpread, HEAD - 2D);
        assertFalse(column.wet());
        assertEquals(HEAD + 1D, column.lowered(), 1e-9D);
    }

    @Test
    public void shallowBedIsOneBlockPastTheCore() {
        HydrologyTier tier = contoured(IrisBedShape.SHALLOW);
        double depth = tier.depth((float) HALF_WIDTH);
        assertEquals(1, profile.bedCut(tier, HALF_WIDTH, depth, HALF_WIDTH, 0, 0));
        assertEquals(Math.round(depth), profile.bedCut(tier, HALF_WIDTH, depth, 0D, 0, 0));
    }

    @Test
    public void bowlBedStaysDeeperThanShallowPastTheCore() {
        HydrologyTier bowl = contoured(IrisBedShape.BOWL);
        HydrologyTier shallow = contoured(IrisBedShape.SHALLOW);
        double depth = bowl.depth((float) HALF_WIDTH);
        double pastCore = 0.7D * HALF_WIDTH;
        assertTrue(profile.bedCut(bowl, HALF_WIDTH, depth, pastCore, 0, 0) > profile.bedCut(shallow, HALF_WIDTH, depth, pastCore, 0, 0));
    }

    @Test
    public void barsStayOffUntilATierEnablesThem() {
        assertFalse(profile.pointBar(site(contoured(IrisBedShape.SHALLOW), 0.95D * HALF_WIDTH), 1D));
    }

    @Test
    public void barsLieOnTheInnerBankOfSharpBends() {
        HydrologyTier tier = contoured(IrisBedShape.SHALLOW, BARS);
        ContourProfile.Site bank = site(tier, 1.2D * HALF_WIDTH);
        assertTrue(profile.pointBar(bank, 1D));
        assertFalse("outer bank", profile.pointBar(bank, -1D));
        assertFalse("gentle bend", profile.pointBar(bank, 0.2D));
    }

    @Test
    public void sharperBendsPushTheBarFurtherIntoTheChannel() {
        HydrologyTier tier = contoured(IrisBedShape.SHALLOW, BARS);
        int sharp = 0;
        int gentle = 0;
        for (int step = 0; step <= 40; step++) {
            ContourProfile.Site site = site(tier, HALF_WIDTH * step / 40D);
            sharp += profile.pointBar(site, 1D) ? 1 : 0;
            gentle += profile.pointBar(site, 0.5D) ? 1 : 0;
        }
        assertTrue("sharp " + sharp + " gentle " + gentle, sharp > gentle);
    }

    @Test
    public void narrowChannelsGetNoBars() {
        HydrologyTier tier = contoured(IrisBedShape.SHALLOW, new HydrologyTier.Bars(true, (float) HALF_WIDTH + 1f, 0.7f));
        assertFalse(profile.pointBar(site(tier, 1.2D * HALF_WIDTH), 1D));
    }

    private static ContourProfile.Site site(HydrologyTier tier, double distance) {
        return new ContourProfile.Site(tier, HALF_WIDTH, distance, HEAD, HEAD, 0, 0);
    }

    private ContourProfile.Column column(HydrologyTier tier, double distance, double ground) {
        ContourProfile.Site site = new ContourProfile.Site(tier, HALF_WIDTH, distance, HEAD, ground, 0, 0);
        return profile.column(site, FLAT_SLOPE, 0D, MAX_FILL);
    }

    private static HydrologyTier contoured(IrisBedShape shape) {
        return contoured(shape, HydrologyTier.Bars.DEFAULT);
    }

    private static HydrologyTier contoured(IrisBedShape shape, HydrologyTier.Bars bars) {
        HydrologyTier.Form form = new HydrologyTier.Form(0f, 0f, 0, IrisChannelEdge.CONTOUR, STILL, new HydrologyTier.Bed(shape, 0f), false,
                HydrologyTier.Meander.DEFAULT, bars);
        return new HydrologyTier("river", 0f, (float) HALF_WIDTH, (float) HALF_WIDTH, 0f, 0.45f, 0, false, 6, 1, 0, IrisBankStyle.SMOOTH,
                new HydrologyTier.Estuary(0, 1f), new HydrologyTier.Delta(0, 0f, 0), new IrisHydrologyMaterials(), "water", List.of(), form);
    }
}
