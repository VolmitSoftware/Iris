package art.arcane.iris.generation.hydrology.plan;

import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.decoration.IrisDecorationPart;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.hydrology.config.IrisFluidProfile;
import art.arcane.iris.generation.hydrology.config.IrisBankStyle;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyTier;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyMaterials;
import art.arcane.iris.generation.hydrology.config.IrisGrottos;
import art.arcane.iris.generation.hydrology.config.IrisHydrologyUnderground;
import art.arcane.iris.generation.hydrology.config.IrisSinkingRivers;
import art.arcane.iris.generation.hydrology.config.IrisMeanderShape;
import art.arcane.iris.generation.hydrology.config.IrisSeaInlets;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.schema.annotation.MinNumber;
import art.arcane.iris.pack.schema.annotation.MaxNumber;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class HydrologySettingsTest {
    private static final long SEED = 1337L;
    private static final int SEA_LEVEL = 62;
    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;
    private static final long DEFAULT_FINGERPRINT = -4563855043192680537L;

    @Test
    public void densityIsBoundedAndChangesThePlanIdentity() {
        HydrologySettings full = compile(new IrisHydrology());
        HydrologySettings half = compile(new IrisHydrology().setDensity(0.5D));
        assertEquals(1f, full.density(), 0f);
        assertEquals(0.5f, half.density(), 0f);
        assertTrue(full.fingerprint() != half.fingerprint());
        assertEquals(full.tiers(), half.tiers());
        for (double invalid : new double[]{-0.01D, 1.01D, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertRejected(new IrisHydrology().setDensity(invalid), "density");
        }
    }

    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void everyPartOfTheRiverShapeChangesThePlanIdentityOnlyOnceItIsOn() {
        long plain = compile(new IrisHydrology()).fingerprint();
        assertEquals("disabled riverbed", plain, edited(tier -> tier.getRiverbed().setWater(0.5D)));
        assertEquals("disabled falls", plain, edited(tier -> tier.getFalls().setRun(1D)));
        assertEquals("disabled valley", plain, edited(tier -> tier.getValley().setSlope(0.5D)));
        List<Consumer<IrisHydrologyTier>> parts = List.of(
                tier -> tier.getMeander().setShape(IrisMeanderShape.WINDING),
                tier -> tier.getMeander().setShape(IrisMeanderShape.WINDING).setBendLength(new KList<>(50D, 200D)),
                tier -> tier.getMeander().setShape(IrisMeanderShape.WINDING).setSmoothing(0.1D),
                tier -> tier.getRiverbed().setEnabled(true),
                tier -> tier.getRiverbed().setEnabled(true).setArms(0D),
                tier -> tier.getValley().setEnabled(true),
                tier -> tier.getValley().setEnabled(true).setPlain(12D),
                tier -> tier.getSource().setGrowth(160),
                tier -> tier.getSource().setMinLength(70),
                tier -> tier.setCleanShores(true),
                tier -> tier.getFalls().setEnabled(true),
                tier -> tier.getFalls().setEnabled(true).setRun(0D));
        Set<Long> fingerprints = new HashSet<>(List.of(plain));
        parts.forEach(part -> fingerprints.add(edited(part)));
        assertEquals(parts.size() + 1, fingerprints.size());
    }

    @Test
    public void riverShapeSettingsAreBounded() {
        assertTierRejected(tier -> tier.getMeander().setSmoothing(0.6D), "meander.smoothing");
        assertTierRejected(tier -> tier.getMeander().setBendLength(new KList<>(10D, 200D)), "meander.bendLength");
        assertTierRejected(tier -> tier.getMeander().setBendLength(new KList<>(40D, 400D)), "meander.bendLength");
        assertTierRejected(tier -> tier.getRiverbed().setWater(0D), "riverbed.water");
        assertTierRejected(tier -> tier.getRiverbed().setArmSize(new KList<>(0.2D, 1.5D)), "riverbed.armSize");
        assertTierRejected(tier -> tier.getValley().setReach(200D), "valley.reach");
        assertTierRejected(tier -> tier.getValley().setSlope(Double.NaN), "valley.slope");
        assertTierRejected(tier -> tier.getSource().setGrowth(0), "source.growth");
        assertTierRejected(tier -> tier.getSource().setMinLength(-1), "source.minLength");
        assertTierRejected(tier -> tier.getFalls().setRun(3D), "falls.run");
        assertTierRejected(tier -> tier.getFalls().setSize(1D), "falls.size");
        assertTierRejected(tier -> tier.getFalls().setRocks(1.1D), "falls.rocks");
    }

    @Test
    public void everyRiverShapeNumberIsHeldToItsSchemaBounds() throws IllegalAccessException {
        IrisHydrologyTier written = new IrisHydrologyTier();
        int checked = 0;
        for (Object part : List.of(written.getContour(), written.getBed(), written.getMeander(), written.getBars(), written.getRocks(),
                written.getRiverbed(), written.getValley(), written.getSource(), written.getFalls())) {
            for (Field field : part.getClass().getDeclaredFields()) {
                MinNumber least = field.getAnnotation(MinNumber.class);
                MaxNumber most = field.getAnnotation(MaxNumber.class);
                if (least == null || most == null) {
                    continue;
                }
                assertOutside(part.getClass(), field, least.value() - 1D);
                assertOutside(part.getClass(), field, most.value() + 1D);
                checked++;
            }
        }
        assertEquals(35, checked);
        assertTierRejected(tier -> tier.setWidthVariation(0.7D), "widthVariation");
        assertTierRejected(tier -> tier.setBendAsymmetry(-0.1D), "bendAsymmetry");
        assertTierRejected(tier -> tier.setFloodplain(33), "floodplain");
    }

    private static void assertOutside(Class<?> part, Field number, double value) throws IllegalAccessException {
        IrisHydrology config = new IrisHydrology();
        IrisHydrologyTier tier = config.getTiers().get(1);
        for (Field holder : IrisHydrologyTier.class.getDeclaredFields()) {
            if (holder.getType() == part) {
                holder.setAccessible(true);
                number.setAccessible(true);
                if (number.getType() == int.class) {
                    number.setInt(holder.get(tier), (int) value);
                } else {
                    number.setDouble(holder.get(tier), value);
                }
                assertRejected(config, "tiers[1]." + holder.getName() + "." + number.getName());
                return;
            }
        }
        throw new AssertionError("No tier key holds " + part.getSimpleName());
    }

    @Test
    public void aTierWithoutShapeKeysHasThePlainForm() {
        HydrologySettings settings = compile(new IrisHydrology());
        settings.tiers().forEach(tier -> assertEquals(tier.name(), HydrologyTier.Form.PLAIN, tier.form()));
        assertEquals(HydrologyTier.Form.PLAIN, settings.tidalTier().form());
    }

    private static long edited(Consumer<IrisHydrologyTier> edit) {
        IrisHydrology config = new IrisHydrology();
        edit.accept(config.getTiers().get(1));
        return compile(config).fingerprint();
    }

    private static void assertTierRejected(Consumer<IrisHydrologyTier> edit, String field) {
        IrisHydrology config = new IrisHydrology();
        edit.accept(config.getTiers().get(1));
        assertRejected(config, field);
    }

    @Test
    public void climateIsBoundedAndOnlyEnabledZonesChangeThePlanIdentity() {
        HydrologySettings plain = compile(new IrisHydrology());
        IrisHydrology disabled = new IrisHydrology();
        disabled.getClimate().setDryness(0.8D).setTransition(0.3D);
        assertEquals(plain.fingerprint(), compile(disabled).fingerprint());
        IrisHydrology zoned = new IrisHydrology();
        zoned.getClimate().setEnabled(true);
        IrisHydrology drier = new IrisHydrology();
        drier.getClimate().setEnabled(true).setDryness(0.6D);
        IrisHydrology larger = new IrisHydrology();
        larger.getClimate().setEnabled(true).getStyle().setZoom(48D);
        Set<Long> fingerprints = new HashSet<>(List.of(plain.fingerprint(), compile(zoned).fingerprint(), compile(drier).fingerprint(),
                compile(larger).fingerprint()));
        assertEquals(4, fingerprints.size());
        for (double invalid : new double[]{-0.01D, 1.01D, Double.NaN}) {
            IrisHydrology dryness = new IrisHydrology();
            dryness.getClimate().setDryness(invalid);
            assertRejected(dryness, "climate.dryness");
            IrisHydrology transition = new IrisHydrology();
            transition.getClimate().setTransition(invalid);
            assertRejected(transition, "climate.transition");
            IrisHydrology dryRainfall = new IrisHydrology();
            dryRainfall.getClimate().setDryRainfall(invalid);
            assertRejected(dryRainfall, "climate.dryRainfall");
        }
    }

    @Test
    public void climateWetnessFadesFromDryToWetZones() {
        HydrologySettings.Climate off = compile(new IrisHydrology()).climate();
        assertEquals(1D, off.wetness(0D), 0D);
        IrisHydrology sharp = new IrisHydrology();
        sharp.getClimate().setEnabled(true).setDryness(0.5D).setTransition(0D);
        HydrologySettings.Climate edge = compile(sharp).climate();
        assertEquals(0D, edge.wetness(0.49D), 0D);
        assertEquals(1D, edge.wetness(0.5D), 0D);
        IrisHydrology soft = new IrisHydrology();
        soft.getClimate().setEnabled(true).setDryness(0.5D).setTransition(0.2D).setDryRainfall(0.25D);
        HydrologySettings.Climate faded = compile(soft).climate();
        assertEquals(0.25D, faded.wetness(0.3D), 1e-9D);
        assertEquals(0.625D, faded.wetness(0.5D), 1e-9D);
        assertEquals(1D, faded.wetness(0.7D), 1e-9D);
        assertTrue(faded.wetness(0.45D) < faded.wetness(0.55D));
        IrisHydrology wet = new IrisHydrology();
        wet.getClimate().setEnabled(true).setDryness(0D);
        assertEquals(1D, compile(wet).climate().wetness(0D), 0D);
    }

    @Test
    public void tierForPicksHighestTierBelowCatchment() {
        HydrologySettings settings = compile(new IrisHydrology());
        assertEquals("stream", settings.tierFor(1500f).name());
        assertEquals("stream", settings.tierFor(19_999f).name());
        assertEquals("river", settings.tierFor(20_000f).name());
        assertEquals("river", settings.tierFor(319_999f).name());
        assertEquals("major", settings.tierFor(320_000f).name());
        assertEquals("major", settings.tierFor(4_194_304f).name());
        assertEquals("stream", settings.tierFor(10f).name());
    }

    @Test
    public void tiersCompileInCatchmentOrder() {
        IrisHydrology reversed = new IrisHydrology();
        Collections.reverse(reversed.getTiers());
        HydrologySettings settings = compile(reversed);
        assertEquals(List.of("stream", "river", "major"), names(settings.tiers()));
        assertEquals(compile(new IrisHydrology()).fingerprint(), settings.fingerprint());
    }

    @Test
    public void majorTierIsHighestCatchmentTier() {
        IrisHydrology reversed = new IrisHydrology();
        Collections.reverse(reversed.getTiers());
        assertEquals("major", compile(reversed).majorTier().name());
        IrisHydrology single = new IrisHydrology();
        single.getTiers().removeIf(tier -> !"stream".equals(tier.getName()));
        assertEquals("stream", compile(single).majorTier().name());
    }

    @Test
    public void halfWidthFollowsSqrtCatchmentAndClamps() {
        HydrologySettings settings = compile(new IrisHydrology());
        HydrologyTier stream = settings.tiers().get(0);
        HydrologyTier river = settings.tiers().get(1);
        assertEquals(0.5f + (float) Math.sqrt(0.6D), stream.halfWidth(1500f), 1e-5f);
        assertEquals(2f, river.halfWidth(0f), 0f);
        assertEquals(2f, river.halfWidth(-50f), 0f);
        assertEquals(2f + (float) Math.sqrt(8D), river.halfWidth(20_000f), 1e-5f);
        assertEquals(8f, river.halfWidth(90_000f), 1e-5f);
        assertEquals(8f, river.halfWidth(1_000_000f), 0f);

        IrisHydrology wide = new IrisHydrology();
        wide.getTiers().get(1).setWidthFactor(2D);
        HydrologyTier wideRiver = compile(wide).tiers().get(1);
        assertEquals(6f, wideRiver.halfWidth(10_000f), 1e-5f);
        assertEquals(8f, wideRiver.halfWidth(40_000f), 1e-5f);
    }

    @Test
    public void depthScalesHalfWidthWithOneBlockFloor() {
        HydrologySettings settings = compile(new IrisHydrology());
        assertEquals(1f, settings.tiers().get(0).depth(2f), 0f);
        assertEquals(1.8f, settings.tiers().get(1).depth(4f), 1e-5f);
        assertEquals(8f, settings.tiers().get(2).depth(16f), 1e-5f);
    }

    @Test
    public void fingerprintChangesWhenTierPondOrDrainageFieldChanges() {
        List<Long> fingerprints = new ArrayList<>();
        fingerprints.add(compile(new IrisHydrology()).fingerprint());

        IrisHydrology tierInset = new IrisHydrology();
        tierInset.getTiers().get(1).setInset(3);
        fingerprints.add(compile(tierInset).fingerprint());

        IrisHydrology tierName = new IrisHydrology();
        tierName.getTiers().get(0).setName("creek");
        fingerprints.add(compile(tierName).fingerprint());

        IrisHydrology tierHalfWidth = new IrisHydrology();
        tierHalfWidth.getTiers().get(2).setHalfWidth(new KList<>(8D, 20D));
        fingerprints.add(compile(tierHalfWidth).fingerprint());

        IrisHydrology tierMaterials = new IrisHydrology();
        tierMaterials.getTiers().get(1).getMaterials().setBed(new IrisMaterialPalette().qclear().qadd("minecraft:gravel"));
        fingerprints.add(compile(tierMaterials).fingerprint());

        IrisHydrology pondDensity = new IrisHydrology();
        pondDensity.getPonds().getSeeded().setDensity(5D);
        fingerprints.add(compile(pondDensity).fingerprint());

        IrisHydrology pondFreeboard = new IrisHydrology();
        pondFreeboard.getPonds().setFreeboard(new KList<>(1, 4));
        fingerprints.add(compile(pondFreeboard).fingerprint());

        IrisHydrology pondDams = new IrisHydrology();
        pondDams.getPonds().getDams().setEnabled(true);
        fingerprints.add(compile(pondDams).fingerprint());

        IrisHydrology drainageBreach = new IrisHydrology();
        drainageBreach.getDrainage().setBreachDepth(25);
        fingerprints.add(compile(drainageBreach).fingerprint());

        IrisHydrology drainageThinning = new IrisHydrology();
        drainageThinning.getDrainage().setWetnessThinning(false);
        fingerprints.add(compile(drainageThinning).fingerprint());

        IrisHydrology drainageRelief = new IrisHydrology();
        drainageRelief.getDrainage().setHeadRelief(2D);
        fingerprints.add(compile(drainageRelief).fingerprint());

        IrisHydrology fluidPalette = new IrisHydrology();
        fluidPalette.getFluids().get(0).getPalette().qclear().qadd("minecraft:lava");
        fingerprints.add(compile(fluidPalette).fingerprint());

        IrisHydrology cavePools = new IrisHydrology();
        cavePools.getUnderground().getCavePools().setMaxDepth(5);
        fingerprints.add(compile(cavePools).fingerprint());

        IrisHydrology lakes = new IrisHydrology();
        lakes.getLakes().setMinArea(131072);
        fingerprints.add(compile(lakes).fingerprint());

        IrisHydrology deformation = new IrisHydrology();
        deformation.getDeformation().setBankNoise(0.3D);
        fingerprints.add(compile(deformation).fingerprint());

        IrisHydrology seaInlets = new IrisHydrology();
        seaInlets.getUnderground().getSeaInlets().setSpacing(256);
        fingerprints.add(compile(seaInlets).fingerprint());
        IrisHydrology grottos = new IrisHydrology();
        grottos.getUnderground().getGrottos().setSpacing(320);
        fingerprints.add(compile(grottos).fingerprint());
        IrisHydrology rougher = new IrisHydrology();
        rougher.getUnderground().getGrottos().setRoughness(0.2D);
        fingerprints.add(compile(rougher).fingerprint());
        List<Consumer<IrisHydrologyUnderground>> caves = List.of(
                underground -> underground.getGrottos().setArms(0),
                underground -> underground.getGrottos().setLinkChance(0.1D),
                underground -> underground.getGrottos().setBiome("caves/sea"),
                underground -> underground.setPassages("shapes/passages"),
                underground -> underground.getSinkingRivers().setEnabled(false),
                underground -> underground.getSinkingRivers().setChance(0.2D),
                underground -> underground.getSinkingRivers().setDrop(new KList<>(40, 90)),
                underground -> underground.getSinkingRivers().setLowestY(-60),
                underground -> underground.getSinkingRivers().setLinkChance(0.2D),
                underground -> underground.getSinkingRivers().setBiome("caves/deep"));
        for (Consumer<IrisHydrologyUnderground> tweak : caves) {
            IrisHydrology config = new IrisHydrology();
            tweak.accept(config.getUnderground());
            fingerprints.add(compile(config).fingerprint());
        }

        IrisHydrology shoreDepth = new IrisHydrology();
        shoreDepth.getPonds().getMaterials().setShoreDepth(3);
        fingerprints.add(compile(shoreDepth).fingerprint());

        IrisHydrology gravityBlocks = new IrisHydrology();
        gravityBlocks.getTiers().get(0).getMaterials().setAllowGravityBlocks(false);
        fingerprints.add(compile(gravityBlocks).fingerprint());

        IrisHydrology estuaryLength = new IrisHydrology();
        estuaryLength.getTiers().get(2).getEstuary().setLength(64);
        fingerprints.add(compile(estuaryLength).fingerprint());

        IrisHydrology estuaryFlare = new IrisHydrology();
        estuaryFlare.getTiers().get(2).getEstuary().setFlare(3D);
        fingerprints.add(compile(estuaryFlare).fingerprint());

        IrisHydrology deltaChannels = new IrisHydrology();
        deltaChannels.getTiers().get(2).getDelta().setChannels(3);
        fingerprints.add(compile(deltaChannels).fingerprint());

        IrisHydrology deltaSpread = new IrisHydrology();
        deltaSpread.getTiers().get(2).getDelta().setSpreadDegrees(50D);
        fingerprints.add(compile(deltaSpread).fingerprint());

        IrisHydrology deltaLength = new IrisHydrology();
        deltaLength.getTiers().get(2).getDelta().setLength(96);
        fingerprints.add(compile(deltaLength).fingerprint());

        fingerprints.add(HydrologySettings.compile(new IrisHydrology(), SEED + 1L, SEA_LEVEL, MIN_Y, MAX_Y).fingerprint());
        fingerprints.add(HydrologySettings.compile(new IrisHydrology(), SEED, SEA_LEVEL + 1, MIN_Y, MAX_Y).fingerprint());

        Set<Long> distinct = new HashSet<>(fingerprints);
        assertEquals(fingerprints.size(), distinct.size());
    }

    @Test
    public void fingerprintStableAcrossCompiles() {
        long first = compile(new IrisHydrology()).fingerprint();
        long second = compile(new IrisHydrology()).fingerprint();
        assertEquals(first, second);
        assertEquals("fingerprint must be identical in every JVM run", DEFAULT_FINGERPRINT, first);
    }

    @Test
    public void stepHeightIsBoundedAndChangesThePlanIdentity() {
        HydrologySettings defaults = compile(new IrisHydrology());
        defaults.tiers().forEach(tier -> assertEquals(tier.name(), 2, tier.stepHeight()));
        IrisHydrology fine = new IrisHydrology();
        fine.getTiers().forEach(tier -> tier.setStepHeight(1));
        HydrologySettings compiled = compile(fine);
        compiled.tiers().forEach(tier -> assertEquals(tier.name(), 1, tier.stepHeight()));
        assertNotEquals(defaults.fingerprint(), compiled.fingerprint());
        for (int outside : new int[]{0, 3}) {
            IrisHydrology config = new IrisHydrology();
            config.getTiers().get(0).setStepHeight(outside);
            IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> compile(config));
            assertTrue(failure.getMessage(), failure.getMessage().contains("stepHeight"));
        }
    }

    @Test
    public void aLargerTierCannotTakeASmallerStepThanItsFeeders() {
        IrisHydrology streamsOnly = new IrisHydrology();
        streamsOnly.setTiers(new KList<>(new IrisHydrologyTier().setName("stream").setStepHeight(1),
                new IrisHydrologyTier().setName("river").setMinCatchment(20000D).setHalfWidth(new KList<>(2D, 8D)).setStepHeight(2)));
        assertEquals(1, compile(streamsOnly).tiers().get(0).stepHeight());
        IrisHydrology upsideDown = new IrisHydrology();
        upsideDown.setTiers(new KList<>(new IrisHydrologyTier().setName("stream").setStepHeight(2),
                new IrisHydrologyTier().setName("river").setMinCatchment(20000D).setHalfWidth(new KList<>(2D, 8D)).setStepHeight(1)));
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> compile(upsideDown));
        assertTrue(failure.getMessage(), failure.getMessage().contains("stepHeight"));
    }

    @Test
    public void schedulingKnobsDoNotChangeTheFingerprint() {
        HydrologySettings eager = compile(new IrisHydrology().setPrefetchRings(4));
        HydrologySettings inMemory = compile(new IrisHydrology().setPersist(false));
        HydrologySettings both = compile(new IrisHydrology().setPrefetchRings(0).setPersist(false));
        assertEquals(4, eager.prefetchRings());
        assertFalse(inMemory.persist());
        assertEquals(DEFAULT_FINGERPRINT, eager.fingerprint());
        assertEquals(DEFAULT_FINGERPRINT, inMemory.fingerprint());
        assertEquals(DEFAULT_FINGERPRINT, both.fingerprint());
    }

    @Test
    public void compileRejectsUnknownFluidProfile() {
        IrisHydrology config = new IrisHydrology();
        config.getTiers().get(2).setFluid("lava");
        assertRejected(config, "lava");
    }

    @Test
    public void seamsLeaveTheFingerprintAlone() {
        assertEquals(compile(lavaAndCrust(null)).fingerprint(), compile(lavaAndCrust("crust")).fingerprint());
        assertEquals(Map.of("lava", "crust"), compile(lavaAndCrust("crust")).seams());
        assertTrue(compile(lavaAndCrust(null)).seams().isEmpty());
    }

    @Test
    public void compileRejectsAnUnknownSeam() {
        assertRejected(lavaAndCrust("ash"), "ash");
    }

    @Test
    public void compileRejectsASeamThatAlsoFillsWater() {
        IrisHydrology tier = lavaAndCrust("crust");
        tier.getTiers().get(2).setFluid("crust");
        assertRejected(tier, "crust");

        IrisHydrology ponds = lavaAndCrust("crust");
        ponds.getPonds().setFluid("crust");
        assertRejected(ponds, "crust");

        IrisHydrology chained = lavaAndCrust("crust");
        chained.getFluids().get(2).setSeam("lava");
        assertRejected(chained, "crust");
    }

    @Test
    public void compileRejectsMalformedRange() {
        IrisHydrology inverted = new IrisHydrology();
        inverted.getTiers().get(1).setHalfWidth(new KList<>(8D, 2D));
        assertRejected(inverted, "tiers[1].halfWidth");

        IrisHydrology threeValues = new IrisHydrology();
        threeValues.getPonds().getSeeded().setRadius(new KList<>(6, 12, 24));
        assertRejected(threeValues, "ponds.seeded.radius");

        IrisHydrology zeroWidth = new IrisHydrology();
        zeroWidth.getTiers().get(0).setHalfWidth(new KList<>(0D, 2D));
        assertRejected(zeroWidth, "tiers[0].halfWidth");

        IrisHydrology zeroRadius = new IrisHydrology();
        zeroRadius.getPonds().getSeeded().setRadius(new KList<>(0, 24));
        assertRejected(zeroRadius, "ponds.seeded.radius");

        IrisHydrology negativeFreeboard = new IrisHydrology();
        negativeFreeboard.getPonds().setFreeboard(new KList<>(-1, 3));
        assertRejected(negativeFreeboard, "ponds.freeboard");

        IrisHydrology negativeCaveFreeboard = new IrisHydrology();
        negativeCaveFreeboard.getUnderground().getCavePools().setFreeboard(new KList<>(-2, 1));
        assertRejected(negativeCaveFreeboard, "underground.cavePools.freeboard");

        IrisHydrology zeroFreeboard = new IrisHydrology();
        zeroFreeboard.getPonds().setFreeboard(new KList<>(0, 0));
        assertEquals(0, compile(zeroFreeboard).ponds().freeboard().min());
    }

    @Test
    public void compileRejectsInvertedAreaPairs() {
        IrisHydrology lakes = new IrisHydrology();
        lakes.getLakes().setMinArea(5_000_000);
        assertRejected(lakes, "lakes.minArea");

        IrisHydrology natural = new IrisHydrology();
        natural.getPonds().getNatural().setMaxArea(128);
        assertRejected(natural, "ponds.natural.minArea");

        IrisHydrology cavePools = new IrisHydrology();
        cavePools.getUnderground().getCavePools().setMinArea(500);
        assertRejected(cavePools, "underground.cavePools.minArea");
    }

    @Test
    public void compileBoundsTheSeededCupDensity() {
        for (double invalid : new double[]{-0.5D, 64.5D, Double.NaN, Double.POSITIVE_INFINITY}) {
            IrisHydrology config = new IrisHydrology();
            config.getPonds().getSeeded().setDensity(invalid);
            assertRejected(config, "ponds.seeded.density must stay within 0..64, got " + invalid);
        }
        IrisHydrology densest = new IrisHydrology();
        densest.getPonds().getSeeded().setDensity(64D);
        assertEquals(64f, compile(densest).ponds().seeded().density(), 0f);
    }

    @Test
    public void compileRejectsAFillEpsilonThatIsNotPositiveAsAFloat() {
        for (double invalid : new double[]{0D, -0.001D, 1e-50D, Double.MIN_VALUE, 1e300D, Double.NaN, Double.POSITIVE_INFINITY}) {
            IrisHydrology config = new IrisHydrology();
            config.getDrainage().setFillEpsilon(invalid);
            assertRejected(config, "drainage.fillEpsilon must be a finite value above 0");
        }
        IrisHydrology finest = new IrisHydrology();
        finest.getDrainage().setFillEpsilon(0.00001D);
        assertEquals(0.00001f, compile(finest).drainage().fillEpsilon(), 0f);
    }

    @Test
    public void compileRejectsCavePoolsThatReachPastTheNeighbouringChunks() {
        IrisHydrology wide = new IrisHydrology();
        wide.getUnderground().getCavePools().setRadius(HydrologySettings.MAX_CAVE_POOL_RADIUS + 1);
        assertRejected(wide, "underground.cavePools.radius");

        IrisHydrology flat = new IrisHydrology();
        flat.getUnderground().getCavePools().setMaxDepth(0);
        assertRejected(flat, "underground.cavePools.maxDepth");

        IrisHydrology widest = new IrisHydrology();
        widest.getUnderground().getCavePools().setRadius(HydrologySettings.MAX_CAVE_POOL_RADIUS);
        compile(widest);

        IrisHydrology disabled = new IrisHydrology();
        disabled.getUnderground().getCavePools().setEnabled(false).setRadius(64).setMaxDepth(0);
        compile(disabled);
    }

    @Test
    public void compileRejectsNegativeBankBand() {
        IrisHydrology config = new IrisHydrology();
        config.getTiers().get(1).setBankBand(-1);
        assertRejected(config, "tiers[1].bankBand");
    }

    @Test
    public void compileRejectsBankBandAbove64() {
        IrisHydrology config = new IrisHydrology();
        config.getTiers().get(1).setBankBand(65);
        assertRejected(config, "tiers[1].bankBand");

        IrisHydrology widest = new IrisHydrology();
        widest.getTiers().get(1).setBankBand(64);
        assertEquals(64, compile(widest).tiers().get(1).bankBand());
    }

    @Test
    public void compileRejectsAnEstuaryOutsideItsBounds() {
        for (int length : new int[]{-1, 257}) {
            IrisHydrology config = new IrisHydrology();
            config.getTiers().get(1).getEstuary().setLength(length);
            assertRejected(config, "tiers[1].estuary.length");
        }
        for (double flare : new double[]{0.99D, 4.01D, Double.NaN}) {
            IrisHydrology config = new IrisHydrology();
            config.getTiers().get(2).getEstuary().setFlare(flare);
            assertRejected(config, "tiers[2].estuary.flare");
        }
        IrisHydrology missing = new IrisHydrology();
        missing.getTiers().get(0).setEstuary(null);
        assertRejected(missing, "tiers[0].estuary");

        IrisHydrology widest = new IrisHydrology();
        widest.getTiers().get(0).getEstuary().setLength(0).setFlare(1D);
        widest.getTiers().get(1).getEstuary().setLength(256).setFlare(4D);
        HydrologySettings compiled = compile(widest);
        assertEquals(new HydrologyTier.Estuary(0, 1f), compiled.tiers().get(0).estuary());
        assertEquals(new HydrologyTier.Estuary(256, 4f), compiled.tiers().get(1).estuary());
        assertEquals(new HydrologyTier.Estuary(48, 2.5f), compiled.tiers().get(2).estuary());
    }

    @Test
    public void compileRejectsADeltaOutsideItsBounds() {
        for (int channels : new int[]{-1, 1, 5}) {
            IrisHydrology config = new IrisHydrology();
            config.getTiers().get(2).getDelta().setChannels(channels);
            assertRejected(config, "tiers[2].delta of tier 'major' has channels " + channels);
        }
        for (double spread : new double[]{9.99D, 80.01D, Double.NaN}) {
            IrisHydrology config = new IrisHydrology();
            config.getTiers().get(1).getDelta().setSpreadDegrees(spread);
            assertRejected(config, "tiers[1].delta of tier 'river' has spreadDegrees");
        }
        for (int length : new int[]{7, 385}) {
            IrisHydrology config = new IrisHydrology();
            config.getTiers().get(0).getDelta().setLength(length);
            assertRejected(config, "tiers[0].delta of tier 'stream' has length " + length);
        }
        IrisHydrology missing = new IrisHydrology();
        missing.getTiers().get(0).setDelta(null);
        assertRejected(missing, "tiers[0].delta of tier 'stream' must be an object");

        IrisHydrology wide = new IrisHydrology();
        wide.getTiers().get(2).setHalfWidth(new KList<>(8D, 64D)).setBankBand(64).getDelta().setLength(384).setChannels(2);
        assertRejected(wide, "tiers[2].delta of tier 'major' reaches 515 blocks");
        wide.getTiers().get(2).getDelta().setChannels(0);
        assertEquals(new HydrologyTier.Delta(0, 35f, 384), compile(wide).tiers().get(2).delta());

        IrisHydrology bounds = new IrisHydrology();
        bounds.getTiers().get(0).getDelta().setChannels(2).setSpreadDegrees(10D).setLength(8);
        bounds.getTiers().get(1).getDelta().setChannels(4).setSpreadDegrees(80D).setLength(384);
        HydrologySettings compiled = compile(bounds);
        assertEquals(new HydrologyTier.Delta(2, 10f, 8), compiled.tiers().get(0).delta());
        assertEquals(new HydrologyTier.Delta(4, 80f, 384), compiled.tiers().get(1).delta());
        assertEquals(new HydrologyTier.Delta(0, 35f, 64), compiled.tiers().get(2).delta());
    }

    @Test
    public void compileRejectsHalfWidthAbove64() {
        IrisHydrology config = new IrisHydrology();
        config.getTiers().get(2).setHalfWidth(new KList<>(8D, 65D));
        assertRejected(config, "tiers[2].halfWidth");

        IrisHydrology widest = new IrisHydrology();
        widest.getTiers().get(2).setHalfWidth(new KList<>(8D, 64D));
        assertEquals(64f, compile(widest).tiers().get(2).maxHalfWidth(), 0f);
    }

    @Test
    public void compileRejectsDuplicateTierCatchment() {
        IrisHydrology config = new IrisHydrology();
        config.getTiers().get(2).setMinCatchment(20000D);
        assertRejected(config, "minCatchment");
    }

    @Test
    public void compileRejectsFluidWithoutPalette() throws Exception {
        IrisData data = IrisData.openDatapackCompiler(temporary.newFolder("pack"));
        try {
            IrisHydrology stringPalette = data.getGson().fromJson(
                    "{\"fluids\":[{\"name\":\"water\",\"palette\":\"minecraft:water\"}]}", IrisHydrology.class);
            assertNull(stringPalette.getFluids().get(0).getPalette());
            assertRejected(stringPalette, "fluids[0].palette");

            IrisHydrology emptyPalette = data.getGson().fromJson(
                    "{\"fluids\":[{\"name\":\"water\",\"palette\":{\"palette\":[]}}]}", IrisHydrology.class);
            assertRejected(emptyPalette, "fluids[0].palette");
        } finally {
            data.close();
        }
    }

    @Test
    public void compileRejectsEmptyOrMisspeltPaletteObjects() throws Exception {
        IrisData data = IrisData.openDatapackCompiler(temporary.newFolder("pack"));
        try {
            assertMissingBlocks(data.getGson().fromJson("{\"fluids\":[{\"name\":\"water\",\"palette\":{}}]}", IrisHydrology.class),
                    "fluids[0].palette");
            assertMissingBlocks(data.getGson().fromJson(
                    "{\"fluids\":[{\"name\":\"water\",\"palette\":{\"blocks\":[{\"block\":\"minecraft:water\"}]}}]}",
                    IrisHydrology.class), "fluids[0].palette");
            IrisHydrology tierBed = new IrisHydrology();
            tierBed.getTiers().get(2).setMaterials(data.getGson().fromJson("{\"bed\":{}}",
                    IrisHydrologyMaterials.class));
            assertMissingBlocks(tierBed, "tiers[2].materials.bed");
            IrisHydrology pondShore = new IrisHydrology();
            pondShore.getPonds().setMaterials(data.getGson().fromJson("{\"shore\":{\"palete\":[{\"block\":\"minecraft:sand\"}]}}",
                    IrisHydrologyMaterials.class));
            assertMissingBlocks(pondShore, "ponds.materials.shore");
            IrisHydrology pondBank = new IrisHydrology();
            pondBank.getPonds().getMaterials().setBank(new IrisMaterialPalette().qclear());
            assertMissingBlocks(pondBank, "ponds.materials.bank");
            IrisHydrology unsetBank = new IrisHydrology();
            unsetBank.getPonds().getMaterials().setBank(new IrisMaterialPalette());
            assertMissingBlocks(unsetBank, "ponds.materials.bank");
            IrisHydrology emptyList = new IrisHydrology();
            emptyList.getTiers().get(0).setMaterials(data.getGson().fromJson("{\"shore\":{\"palette\":[]}}", IrisHydrologyMaterials.class));
            assertMissingBlocks(emptyList, "tiers[0].materials.shore");

            for (String stone : List.of("STONE", "stone", "Stone", "minecraft:stone")) {
                IrisHydrology written = new IrisHydrology();
                written.getPonds().setMaterials(data.getGson().fromJson("{\"bed\":{\"palette\":[{\"block\":\"" + stone + "\"}]}}",
                        IrisHydrologyMaterials.class));
                written.getTiers().get(1).setMaterials(data.getGson().fromJson("{\"bank\":{\"palette\":[{\"block\":\"" + stone + "\"}]}}",
                        IrisHydrologyMaterials.class));
                written.getFluids().get(0).setPalette(data.getGson().fromJson("{\"palette\":[{\"block\":\"" + stone + "\"}]}",
                        IrisMaterialPalette.class));
                HydrologySettings settings = compile(written);
                assertEquals(stone, settings.ponds().materials().getBed().getPalette().get(0).getBlock());
                assertEquals(stone, settings.tiers().get(1).materials().getBank().getPalette().get(0).getBlock());
                assertEquals(List.of(stone), blocks(settings.fluids().get("water")));
            }
        } finally {
            data.close();
        }
    }

    @Test
    public void compiledSettingsKeepTheirOwnCopyOfMaterialsAndPalettes() {
        IrisHydrology config = new IrisHydrology();
        config.getTiers().get(1).getMaterials().setBed(new IrisMaterialPalette().qclear().qadd("minecraft:gravel"));
        config.getPonds().getMaterials().setShore(new IrisMaterialPalette().qclear().qadd("minecraft:sand"));
        HydrologySettings settings = compile(config);

        config.getTiers().get(1).getMaterials().getBed().qadd("minecraft:dirt");
        config.getTiers().get(1).getMaterials().setShoreDepth(7);
        config.getPonds().getMaterials().getShore().qclear().qadd("minecraft:red_sand");
        config.getFluids().get(0).getPalette().qclear().qadd("minecraft:lava");

        HydrologyTier river = settings.tiers().get(1);
        assertEquals(List.of("minecraft:gravel"), blocks(river.materials().getBed()));
        assertEquals(2, river.materials().getShoreDepth());
        assertEquals(List.of("minecraft:sand"), blocks(settings.ponds().materials().getShore()));
        assertEquals(List.of("minecraft:water"), blocks(settings.fluids().get("water")));
        assertNotSame(config.getTiers().get(1).getMaterials(), river.materials());
        assertNotSame(config.getFluids().get(0).getPalette(), settings.fluids().get("water"));
    }

    @Test
    public void waterDecoratorsCompileAsTheirOwnCopiesWithoutChangingTheFingerprint() throws Exception {
        IrisData data = IrisData.openDatapackCompiler(temporary.newFolder("decorators"));
        try {
            IrisHydrology config = data.getGson().fromJson("""
                    {"tiers": [{"name": "stream", "decorators": [
                        {"partOf": "SEA_FLOOR", "chance": 0.2, "stackMin": 2, "stackMax": 6,
                         "palette": [{"block": "minecraft:kelp_plant"}], "topPalette": [{"block": "minecraft:kelp"}]},
                        {"partOf": "SHORE_LINE", "chance": 0.1, "palette": [{"block": "minecraft:sugar_cane", "data": {"age": 0}}]}]}],
                     "ponds": {"decorators": [{"partOf": "SEA_SURFACE", "chance": 0.05, "palette": [{"block": "minecraft:lily_pad"}]}]}}
                    """, IrisHydrology.class);
            HydrologySettings settings = compile(config);

            List<IrisDecorator> stream = settings.tiers().get(0).decorators();
            assertEquals(2, stream.size());
            assertEquals(IrisDecorationPart.SEA_FLOOR, stream.get(0).getPartOf());
            assertEquals("minecraft:kelp", stream.get(0).getTopPalette().get(0).getBlock());
            assertEquals("minecraft:sugar_cane[age=0]", stream.get(1).getPalette().get(0).stateKey());
            assertEquals(List.of(IrisDecorationPart.SEA_SURFACE), settings.ponds().decorators().stream().map(IrisDecorator::getPartOf).toList());
            assertEquals("minecraft:lily_pad", settings.ponds().decorators().get(0).getPalette().get(0).getBlock());
            assertNotSame(config.getTiers().get(0).getDecorators().get(0), stream.get(0));

            config.getTiers().get(0).getDecorators().get(0).setStackMax(40);
            config.getPonds().getDecorators().clear();
            assertEquals(6, stream.get(0).getStackMax());
            assertEquals(1, settings.ponds().decorators().size());
            assertEquals(List.of(), compile(new IrisHydrology()).ponds().decorators());
            assertEquals(List.of(), compile(new IrisHydrology()).tiers().get(2).decorators());
            config.getTiers().get(0).getDecorators().clear();
            assertEquals(settings.fingerprint(), compile(config).fingerprint());
            IrisHydrology planted = new IrisHydrology();
            planted.getPonds().setDecorators(new KList<>(decorator(IrisDecorationPart.SEA_SURFACE, "minecraft:lily_pad")));
            assertEquals(DEFAULT_FINGERPRINT, compile(planted).fingerprint());
        } finally {
            data.close();
        }
    }

    @Test
    public void anOmittedOrMisspeltDecoratorPaletteIsRejectedInsteadOfGrowingGrass() throws Exception {
        IrisData data = IrisData.openDatapackCompiler(temporary.newFolder("omitted"));
        try {
            for (String json : List.of("{\"partOf\": \"SHORE_LINE\"}", "{\"partOf\": \"SEA_SURFACE\", \"palete\": [{\"block\": \"minecraft:lily_pad\"}]}")) {
                IrisHydrology config = new IrisHydrology();
                config.getPonds().setDecorators(new KList<>(data.getGson().fromJson(json, IrisDecorator.class)));
                IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> compile(config));
                assertTrue(failure.getMessage(), failure.getMessage().startsWith("Hydrology ponds.decorators[0].palette is missing or misspelt"));
            }
        } finally {
            data.close();
        }
    }

    @Test
    public void compileRejectsWaterDecoratorsThatCannotGrowSafely() {
        assertDecoratorRejected(decorator(IrisDecorationPart.NONE, "minecraft:fern"), "tiers[1].decorators[0].partOf is NONE");
        assertDecoratorRejected(decorator(IrisDecorationPart.CEILING, "minecraft:fern"), "tiers[1].decorators[0].partOf is CEILING");
        assertDecoratorRejected(decorator(IrisDecorationPart.SHORE_LINE).setPalette(new KList<>()), "tiers[1].decorators[0].palette has no blocks");
        assertDecoratorRejected(decorator(IrisDecorationPart.SHORE_LINE).setPalette(null), "tiers[1].decorators[0].palette has no blocks");
        assertDecoratorRejected(decorator(IrisDecorationPart.SHORE_LINE, " "), "tiers[1].decorators[0].palette[0] names no block");
        assertDecoratorRejected(decorator(IrisDecorationPart.SEA_FLOOR, "minecraft:kelp_plant").setTopPalette(new KList<>(new IrisBlockData(""))),
                "tiers[1].decorators[0].topPalette[0] names no block");
        assertDecoratorRejected(decorator(IrisDecorationPart.SHORE_LINE, "minecraft:fern").setForceBlock(new IrisBlockData("minecraft:air")),
                "tiers[1].decorators[0].forceBlock is not allowed");
        assertDecoratorRejected(decorator(IrisDecorationPart.SHORE_LINE, "minecraft:fern").setChance(1.5D), "tiers[1].decorators[0].chance");
        assertDecoratorRejected(decorator(IrisDecorationPart.SEA_FLOOR, "minecraft:kelp_plant").setStackMin(4).setStackMax(2),
                "tiers[1].decorators[0] needs 1 <= stackMin <= stackMax");
        assertDecoratorRejected(decorator(IrisDecorationPart.SHORE_LINE, "grass"), "tiers[1].decorators[0].palette is missing or misspelt");
        KList<IrisDecorator> holed = new KList<>();
        holed.add((IrisDecorator) null);
        IrisHydrology ponds = new IrisHydrology();
        ponds.getPonds().setDecorators(holed);
        assertRejected(ponds, "ponds.decorators[0] is empty");
    }

    private static void assertDecoratorRejected(IrisDecorator decorator, String message) {
        IrisHydrology config = new IrisHydrology();
        config.getTiers().get(1).setDecorators(new KList<>(decorator));
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> compile(config));
        assertTrue(failure.getMessage(), failure.getMessage().startsWith("Hydrology " + message));
    }

    private static IrisDecorator decorator(IrisDecorationPart part, String... blocks) {
        KList<IrisBlockData> palette = new KList<>();
        for (String block : blocks) {
            palette.add(new IrisBlockData(block));
        }
        return new IrisDecorator().setPartOf(part).setPalette(palette);
    }

    private static void assertRejected(IrisHydrology config, String field) {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> compile(config));
        assertTrue(failure.getMessage(), failure.getMessage().contains(field));
    }

    @Test
    public void seaInletDefaultsDescribeAFunnelReachingInland() {
        HydrologySettings.SeaInlets inlets = compile(new IrisHydrology()).underground().seaInlets();
        assertTrue(inlets.enabled());
        assertEquals(160, inlets.spacing());
        assertEquals(new HydrologySettings.IntRange(64, 256), inlets.length());
        assertEquals(44, inlets.maximumBankHeight());
        assertEquals(new HydrologySettings.FloatRange(13f, 15f), inlets.mouthHalfWidth());
        assertEquals(new HydrologySettings.FloatRange(2.5f, 3f), inlets.headHalfWidth());
        assertEquals(1.4f, inlets.taper(), 0f);
        assertEquals(0.18f, inlets.widthVariation(), 1e-6f);
        assertEquals(4f, inlets.meanderWidth(), 0f);
        assertEquals(new HydrologySettings.IntRange(2, 5), inlets.depth());
        assertEquals(32, inlets.bankBand());
        assertEquals(IrisBankStyle.SMOOTH, inlets.bankStyle());
    }

    @Test
    public void seaInletRangesAreBounded() {
        compile(inlets(config -> config.setMouthHalfWidth(new KList<>(8D, 32D)).setHeadHalfWidth(new KList<>(1D, 8D)).setDepth(new KList<>(2, 16))));
        List<IrisHydrology> rejected = List.of(
                inlets(config -> config.setMouthHalfWidth(new KList<>(1.5D, 14D)).setHeadHalfWidth(new KList<>(1D, 1.5D))),
                inlets(config -> config.setMouthHalfWidth(new KList<>(10D, 33D))),
                inlets(config -> config.setHeadHalfWidth(new KList<>(0.5D, 3D))),
                inlets(config -> config.setHeadHalfWidth(new KList<>(2D, 9D))),
                inlets(config -> config.setDepth(new KList<>(2, 17))),
                inlets(config -> config.setDepth(new KList<>(1, 5))),
                inlets(config -> config.setMaximumBankHeight(1)),
                inlets(config -> config.setMaximumBankHeight(129)),
                inlets(config -> config.setTaper(0.4D)),
                inlets(config -> config.setTaper(4.1D)),
                inlets(config -> config.setWidthVariation(-0.1D)),
                inlets(config -> config.setWidthVariation(0.6D)),
                inlets(config -> config.setMeanderWidth(0.5D)),
                inlets(config -> config.setMeanderWidth(17D)),
                inlets(config -> config.setBankBand(3)),
                inlets(config -> config.setBankBand(65)));
        for (IrisHydrology config : rejected) {
            IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> compile(config));
            assertTrue(failure.getMessage(), failure.getMessage().contains("underground.seaInlets"));
        }
        IllegalArgumentException belowWorld = assertThrows(IllegalArgumentException.class,
                () -> HydrologySettings.compile(inlets(config -> config.setDepth(new KList<>(2, 16))), SEED, MIN_Y + 16, MIN_Y, MAX_Y));
        assertTrue(belowWorld.getMessage(), belowWorld.getMessage().contains("world bottom"));
    }

    @Test
    public void seaInletMouthMustBeWiderThanItsHead() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> compile(inlets(config -> config.setMouthHalfWidth(new KList<>(4D, 14D)).setHeadHalfWidth(new KList<>(2D, 5D)))));
        assertTrue(failure.getMessage(), failure.getMessage().contains("mouthHalfWidth"));
    }

    @Test
    public void grottoKnobsAreBounded() {
        List<Consumer<IrisGrottos>> bad = List.of(
                grottos -> grottos.setSpacing(16),
                grottos -> grottos.setRadius(new KList<>(1D, 7D)),
                grottos -> grottos.setRadius(new KList<>(4D, 40D)),
                grottos -> grottos.setHeadroom(new KList<>(1, 7)),
                grottos -> grottos.setHeadroom(new KList<>(4, 99)),
                grottos -> grottos.setMouthWidth(new KList<>(1D, 8D)),
                grottos -> grottos.setLength(new KList<>(32, 600)),
                grottos -> grottos.setRoughness(1.5D),
                grottos -> grottos.setArms(9),
                grottos -> grottos.setLinkChance(1.2D));
        for (Consumer<IrisGrottos> tweak : bad) {
            IrisHydrology config = new IrisHydrology();
            tweak.accept(config.getUnderground().getGrottos());
            IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> compile(config));
            assertTrue(failure.getMessage(), failure.getMessage().contains("underground.grottos"));
        }
    }

    @Test
    public void sinkingRiverKnobsAreBounded() {
        List<Consumer<IrisSinkingRivers>> bad = List.of(
                rivers -> rivers.setChance(1.5D),
                rivers -> rivers.setLength(new KList<>(16, 420)),
                rivers -> rivers.setLength(new KList<>(160, 4000)),
                rivers -> rivers.setDrop(new KList<>(2, 40)),
                rivers -> rivers.setDrop(new KList<>(140, 60)),
                rivers -> rivers.setRadius(new KList<>(1D, 7D)),
                rivers -> rivers.setHeadroom(new KList<>(1, 7)),
                rivers -> rivers.setFallHeight(new KList<>(0, 12)),
                rivers -> rivers.setHallRadius(new KList<>(12D, 90D)),
                rivers -> rivers.setLinkChance(-0.1D),
                rivers -> rivers.setRoughness(1.5D));
        for (Consumer<IrisSinkingRivers> tweak : bad) {
            IrisHydrology config = new IrisHydrology();
            tweak.accept(config.getUnderground().getSinkingRivers());
            IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> compile(config));
            assertTrue(failure.getMessage(), failure.getMessage().contains("underground.sinkingRivers"));
        }
    }

    @Test
    public void overLongSeaInletsFailAtCompile() {
        compile(inlets(config -> config.setLength(new KList<>(64, 447)).setMouthHalfWidth(new KList<>(11D, 16D)).setBankBand(24)));
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> compile(inlets(config -> config.setLength(new KList<>(64, 512)))));
        assertTrue(failure.getMessage(), failure.getMessage().contains("underground.seaInlets"));
        assertTrue(failure.getMessage(), failure.getMessage().contains(Integer.toString(WindowKey.SIZE)));
    }

    private static IrisHydrology inlets(Consumer<IrisSeaInlets> tweak) {
        IrisHydrology config = new IrisHydrology();
        tweak.accept(config.getUnderground().getSeaInlets());
        return config;
    }

    private static void assertMissingBlocks(IrisHydrology config, String field) {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> compile(config));
        assertTrue(failure.getMessage(), failure.getMessage().contains(field));
        assertTrue(failure.getMessage(), failure.getMessage().contains("\"palette\" list is missing, misspelt or empty"));
    }

    private static IrisHydrology lavaAndCrust(String seam) {
        IrisHydrology config = new IrisHydrology();
        config.getFluids().add(new IrisFluidProfile().setName("lava").setSeam(seam)
                .setPalette(new IrisMaterialPalette().qclear().qadd("minecraft:lava")));
        config.getFluids().add(new IrisFluidProfile().setName("crust")
                .setPalette(new IrisMaterialPalette().qclear().qadd("minecraft:obsidian")));
        return config;
    }

    private static HydrologySettings compile(IrisHydrology config) {
        return HydrologySettings.compile(config, SEED, SEA_LEVEL, MIN_Y, MAX_Y);
    }

    private static List<String> blocks(IrisMaterialPalette palette) {
        List<String> blocks = new ArrayList<>();
        for (IrisBlockData block : palette.getPalette()) {
            blocks.add(block.getBlock());
        }
        return blocks;
    }

    private static List<String> names(List<HydrologyTier> tiers) {
        List<String> names = new ArrayList<>(tiers.size());
        for (HydrologyTier tier : tiers) {
            names.add(tier.name());
        }
        return names;
    }
}
