package art.arcane.iris.world.runtime;

import art.arcane.iris.world.IrisStartupValidation;
import art.arcane.iris.testsupport.BukkitTestServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Attaching the agent and retransforming server classes costs about a second of every boot, and a server
 * that never loads an Iris world never needs either. Deferring it only stays safe while a deferred failure
 * locks the runtime exactly like a boot-time one did, so the world it was about to generate is refused
 * rather than handed to uninstrumented server code.
 */
public class RuntimeInjectionTest {
    private static final RuntimeInjectionTarget NO_USABLE_BINDING = new RuntimeInjectionTarget() {
        @Override
        public boolean usable() {
            return false;
        }

        @Override
        public boolean inject() {
            throw new AssertionError("an unusable binding must not be asked to inject");
        }
    };

    @Before
    public void resetInjection() {
        BukkitTestServer.install();
        RuntimeInjection.reset();
    }

    @After
    public void clearValidation() {
        RuntimeInjection.reset();
        IrisStartupValidation.disable();
    }

    @Test
    public void anInstallWithoutAUsableNmsBindingIsRefusedAndNamesTheReason() {
        RuntimeInjection.Outcome outcome = RuntimeInjection.install(NO_USABLE_BINDING);

        assertFalse(outcome.installed());
        assertEquals(RuntimeInjection.Failure.NO_BINDING, outcome.failure());
        assertTrue(outcome.lockReason(), outcome.lockReason().contains("NMS runtime"));
    }

    @Test
    public void theOutcomeIsResolvedOnceUntilReset() {
        RuntimeInjection.Outcome first = RuntimeInjection.install(NO_USABLE_BINDING);

        assertSame(first, RuntimeInjection.install(NO_USABLE_BINDING));

        RuntimeInjection.reset();
        assertFalse(RuntimeInjection.install(NO_USABLE_BINDING) == first);
    }

    @Test
    public void aDeferredInstallFailureLocksTheRuntimeWithItsReason() {
        IrisStartupValidation.begin();
        IrisStartupValidation.markDatapacksReady();
        IrisStartupValidation.markPacksReady();
        IrisStartupValidation.markRuntimeReady();
        assertTrue(IrisStartupValidation.isReady());

        RuntimeInjection.installIfDeferred(NO_USABLE_BINDING);

        assertFalse(IrisStartupValidation.isReady());
        assertEquals(RuntimeInjection.install(NO_USABLE_BINDING).lockReason(),
                IrisStartupValidation.denialReason().orElseThrow());
    }

    @Test
    public void anUninstalledRuntimeReportsItself() {
        RuntimeInjection.install(NO_USABLE_BINDING);

        assertFalse(RuntimeInjection.isInstalled());
    }
}
