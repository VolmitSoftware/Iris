package art.arcane.iris.world.entity;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class IrisEffectEmissionTest {
    @Test
    public void soundWithoutSpreadPlaysAtTheListenerWithItsVolumeAndPitch() {
        IrisEffect effect = new IrisEffect().setSoundDistance(0).setVolume(0.75D).setMinPitch(1.25D).setMaxPitch(1.25D);

        IrisEffect.SoundEmission emission = effect.soundAround(10.5D, 64D, -3.5D);

        assertEquals(10.5D, emission.x(), 0D);
        assertEquals(64D, emission.y(), 0D);
        assertEquals(-3.5D, emission.z(), 0D);
        assertEquals(0.75F, emission.volume(), 0F);
        assertEquals(1.25F, emission.pitch(), 0F);
    }

    @Test
    public void theParticleColumnLiesAheadAlongTheLookDirection() {
        IrisEffect effect = new IrisEffect().setParticleDistance(0).setParticleAway(5).setParticleDistanceWidth(0);

        IrisEffect.ParticleColumn column = effect.particleColumnAhead(100D, 200D, 0D, -1D);

        assertEquals(100D, column.x(), 1.0E-9D);
        assertEquals(195D, column.z(), 1.0E-9D);
        assertEquals(195, column.blockZ());
    }

    @Test
    public void surfaceParticlesStartAtTheSurfaceWithinTheColumnsBlock() {
        IrisEffect effect = new IrisEffect().setParticleCount(4).setParticleAltX(0.5D).setRandomAltX(false)
                .setRandomAltZ(false).setParticleAltZ(0.25D).setExtra(0.1D);

        IrisEffect.ParticleEmission emission = effect.particlesAtSurface(new IrisEffect.ParticleColumn(7D, -9D), 70);

        assertEquals(70D, emission.y(), 0D);
        assertTrue(emission.x() >= 7D && emission.x() < 8D);
        assertTrue(emission.z() >= -9D && emission.z() < -8D);
        assertEquals(4, emission.count());
        assertEquals(0.5D, emission.spreadX(), 0D);
        assertEquals(0D, emission.spreadY(), 0D);
        assertEquals(0.25D, emission.spreadZ(), 0D);
        assertEquals(0.1D, emission.extra(), 0D);
    }

    @Test
    public void particlesAroundAnEntityStayWithinTwoBlocksAboveItsFeet() {
        IrisEffect.ParticleEmission emission = new IrisEffect().particlesAround(0D, 64D, 0D);

        assertTrue(emission.y() > 63.25D && emission.y() < 65.25D);
        assertTrue(Math.abs(emission.x()) < 2D && Math.abs(emission.z()) < 2D);
    }
}
