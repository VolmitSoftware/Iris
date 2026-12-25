package art.arcane.iris.world.pregen;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.platform.protocol.IrisProtocolServer;
import art.arcane.iris.platform.protocol.IrisSession;
import art.arcane.iris.platform.protocol.IrisSessionRegistry;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.spi.protocol.IrisProtocol;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class PregenBossBarContentTest {
    private static final UUID PLAYER = UUID.fromString("7f000000-0000-4000-8000-000000000001");

    private final IrisSettings previous = IrisSettings.settings;

    @Before
    public void useDefaultSettings() {
        IrisSettings.settings = new IrisSettings();
    }

    @After
    public void restore() {
        IrisSettings.settings = previous;
        IrisServices.remove(IrisProtocolServer.class);
    }

    @Test
    public void theProgressBarSettingTurnsItOff() {
        IrisSettings.settings.getGeneral().setProgressBossBar(false);
        assertFalse(PregenBossBarContent.isNeededBy(PLAYER));
    }

    @Test
    public void runningTextCarriesCountsSpeedTimeLeftAndFailures() {
        PregenBossBarContent content = PregenBossBarContent.of(progress(25D, 120_000L, 3L, false));
        assertEquals("Iris Pregen 25/100 25.0% 12/s  ETA 2 minutes  failed 3", content.text());
        assertEquals(0.25D, content.fraction(), 0D);
        assertFalse(content.paused());
    }

    @Test
    public void unknownTimeLeftAndMissingFailuresAreLeftOut() {
        assertEquals("Iris Pregen 25/100 25.0% 12/s", PregenBossBarContent.of(progress(25D, 0L, 0L, false)).text());
    }

    @Test
    public void pausedTextDropsSpeedAndTimeLeft() {
        PregenBossBarContent content = PregenBossBarContent.of(progress(25D, 60_000L, 3L, true));
        assertEquals("Iris Pregen 25/100 25.0% PAUSED", content.text());
        assertTrue(content.paused());
    }

    @Test
    public void fractionStaysInsideTheBar() {
        assertEquals(1D, PregenBossBarContent.of(progress(104D, 0L, 0L, false)).fraction(), 0D);
        assertEquals(0D, PregenBossBarContent.of(progress(-1D, 0L, 0L, false)).fraction(), 0D);
    }

    @Test
    public void onlyAReadyClientThatDrawsTheProgressGoesWithoutTheBar() {
        assertTrue(PregenBossBarContent.isNeededBy(PLAYER));
        IrisSessionRegistry sessions = mock(IrisSessionRegistry.class);
        IrisProtocolServer protocol = mock(IrisProtocolServer.class);
        IrisSession session = mock(IrisSession.class);
        when(protocol.registry()).thenReturn(sessions);
        IrisServices.register(IrisProtocolServer.class, protocol);
        assertTrue(PregenBossBarContent.isNeededBy(PLAYER));

        when(sessions.get(PLAYER.toString())).thenReturn(session);
        when(session.hasCapability(IrisProtocol.CAPABILITY_PREGEN)).thenReturn(true);
        assertTrue(PregenBossBarContent.isNeededBy(PLAYER));
        when(session.isReady()).thenReturn(true);
        assertFalse(PregenBossBarContent.isNeededBy(PLAYER));
        when(session.hasCapability(IrisProtocol.CAPABILITY_PREGEN)).thenReturn(false);
        assertTrue(PregenBossBarContent.isNeededBy(PLAYER));
    }

    private static PregeneratorJob.PregenProgress progress(double percent, long eta, long failed, boolean paused) {
        return new PregeneratorJob.PregenProgress(percent, 25L, 100L, 12.7D, 0D, 0D, 0D, 75L, 0L, eta, 0L,
                "Async", paused, failed, "world", "minecraft:overworld");
    }
}
