package art.arcane.iris.generation.hydrology.raster;

import art.arcane.iris.generation.hydrology.config.IrisBedShape;
import art.arcane.iris.generation.hydrology.grid.ValueNoise;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;

/**
 * The ground and water beside a channel whose tier has edge CONTOUR. Inside the spread the ground is lowered to a floor that rises from
 * just under the bank level at the core to above it at the spread, so water fills every column whose lowered ground reaches the bank
 * level. Beyond the spread the ground eases back into the natural slope.
 */
final class ContourProfile {
    private static final double MIN_CORE = 0.6D;
    private static final double MIN_SPREAD_PAST_CORE = 0.8D;
    private static final double FLOOR_BELOW_BANK = 0.4D;
    private static final double FLOOR_RISE_ACROSS = 1.9D;
    private static final double PLAIN_ABOVE_BANK = 1.5D;
    private static final double PLAIN_JAG_SHARE = 0.5D;
    private static final double RISE_PER_SLOPE = 0.9D;
    private static final double MIN_RISE = 0.25D;
    private static final double MAX_RISE = 2.5D;
    private static final double SHOULDER_REACH = 3D;
    private static final double NOISE_PEAK = HydrologyTier.Contour.WOBBLE_PEAK;
    private static final int WOBBLE_SCALE = 40;
    private static final int JAG_SCALE = 4;
    private static final int BED_SCALE = 6;
    private static final double BAR_MIN_INSIDE = 0.35D;
    private static final double BAR_EDGE_JAG = 1.2D;
    private static final int BAR_SCALE = 5;
    private static final long SALT_BAR = 0x434f4e424152L;
    private static final long SALT_WOBBLE = 0x434f4e574f42L;
    private static final long SALT_JAG = 0x434f4e4a4147L;
    private static final long SALT_BED = 0x434f4e424544L;

    private final long seed;

    ContourProfile(long seed) {
        this.seed = seed;
    }

    record Site(HydrologyTier tier, double halfWidth, double distance, int head, double ground, int x, int z) {
    }

    record Column(double lowered, boolean wet) {
    }

    Column column(Site site, double slope, double floodplain, int maxFill) {
        HydrologyTier.Contour contour = site.tier().form().contour();
        double core = core(contour, site.halfWidth());
        double outer = outer(contour, site.halfWidth(), core, site.x(), site.z());
        double bank = site.head() + site.tier().inset();
        double jag = contour.jag() * noise(SALT_JAG, site.x(), site.z(), JAG_SCALE);
        double distance = site.distance();
        double floor;
        double keep;
        if (distance <= outer) {
            floor = bank - FLOOR_BELOW_BANK + FLOOR_RISE_ACROSS * (Math.max(0D, distance - core) / (outer - core)) + jag;
            keep = 1D;
        } else {
            double pastPlain = Math.max(0D, distance - outer - floodplain);
            floor = bank + PLAIN_ABOVE_BANK + pastPlain * rise(slope) + PLAIN_JAG_SHARE * jag;
            keep = easeOut((distance - outer) / easeReach(contour, site.halfWidth(), outer, floodplain));
        }
        double lowered = site.ground() - keep * Math.max(0D, site.ground() - floor);
        boolean wet = distance <= core || distance <= outer && Math.floor(lowered) <= bank;
        if (!wet && distance <= outer + SHOULDER_REACH) {
            lowered = Math.max(lowered, Math.min(bank + 1D, site.ground() + maxFill));
        }
        return new Column(lowered, wet);
    }

    /** A gravel bar on the inner bank of a bend: the sharper the bend, the further it reaches into the channel. */
    boolean pointBar(Site site, double inside) {
        HydrologyTier.Bars bars = site.tier().form().bars();
        if (!bars.enabled() || site.halfWidth() < bars.minHalfWidth() || inside < BAR_MIN_INSIDE) {
            return false;
        }
        double core = core(site.tier().form().contour(), site.halfWidth());
        double reach = bars.reach() * (inside - BAR_MIN_INSIDE) / (1D - BAR_MIN_INSIDE);
        double edge = Math.max(0.5D * core, site.halfWidth() * (1D - reach)) + BAR_EDGE_JAG * noise(SALT_BAR, site.x(), site.z(), BAR_SCALE);
        return site.distance() >= edge;
    }

    /** Blocks of bed under the water, for tiers with a contour edge or a shallow bed. */
    int bedCut(HydrologyTier tier, double halfWidth, double depth, double distance, int x, int z) {
        HydrologyTier.Form form = tier.form();
        HydrologyTier.Contour contour = form.contour();
        double core = core(contour, halfWidth);
        double span = form.bed().shape() == IrisBedShape.SHALLOW ? core
                : form.contoured() ? outer(contour, halfWidth, core, x, z) : halfWidth;
        double across = Math.min(1D, distance / Math.max(span, 1e-6D));
        double cut = depth * (1D - across * across) + form.bed().noise() * noise(SALT_BED, x, z, BED_SCALE);
        return (int) Math.max(1L, Math.round(cut));
    }

    /** Today's bowl cut with the tier's extra bed noise on top. */
    int roughen(HydrologyTier tier, int cut, int x, int z) {
        float strength = tier.form().bed().noise();
        if (strength == 0f) {
            return cut;
        }
        return (int) Math.max(1L, Math.round(cut + strength * noise(SALT_BED, x, z, BED_SCALE)));
    }

    private static double core(HydrologyTier.Contour contour, double halfWidth) {
        return Math.max(MIN_CORE, halfWidth * contour.core());
    }

    private double outer(HydrologyTier.Contour contour, double halfWidth, double core, int x, int z) {
        double spread = contour.spread() + contour.wobble() * noise(SALT_WOBBLE, x, z, WOBBLE_SCALE);
        return Math.max(core + MIN_SPREAD_PAST_CORE, halfWidth * spread);
    }

    private static double easeReach(HydrologyTier.Contour contour, double halfWidth, double outer, double floodplain) {
        double reach = contour.cutReach() + contour.cutReachPerWidth() * halfWidth + floodplain;
        double room = halfWidth + HydrologyTier.MAX_BANK_REACH - outer;
        return Math.max(1D, Math.min(reach, room));
    }

    private static double rise(double slope) {
        return Math.clamp(RISE_PER_SLOPE * slope, MIN_RISE, MAX_RISE);
    }

    private static double easeOut(double u) {
        double x = Math.clamp(u, 0D, 1D);
        return 1D - x * x * (3D - 2D * x);
    }

    private double noise(long salt, int x, int z, int scale) {
        return NOISE_PEAK * ValueNoise.at(seed, salt, x, z, scale);
    }
}
