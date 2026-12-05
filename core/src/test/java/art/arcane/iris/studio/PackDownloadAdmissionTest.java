package art.arcane.iris.studio;

import art.arcane.iris.pack.PackDownloadExecution;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator.ActiveOperation;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator.Domain;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator.OperationKind;
import org.junit.Test;

import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class PackDownloadAdmissionTest {
    private static final long WORKER_WAIT_SECONDS = 10L;

    private final PackDownloadAdmission admission = new PackDownloadAdmission();
    private final AtomicInteger refusals = new AtomicInteger();

    @Test
    public void aClosedAdmissionRefusesWithoutCreatingADownload() {
        AtomicBoolean created = new AtomicBoolean();

        Optional<PackDownloadExecution> admitted = admission.admit(refusals::incrementAndGet, () -> {
            created.set(true);
            return Optional.empty();
        });

        assertTrue(admitted.isEmpty());
        assertEquals(1, refusals.get());
        assertFalse(created.get());
    }

    @Test
    public void anOpenAdmissionHandsBackTheDownloadItCreated() {
        admission.open();
        PackDownloadExecution download = new PackDownloadExecution(new ReleasableLease(), cancellation -> {
        });

        Optional<PackDownloadExecution> admitted = admission.admit(refusals::incrementAndGet, () -> Optional.of(download));

        assertSame(download, admitted.orElseThrow());
        assertEquals(0, refusals.get());
    }

    @Test
    public void aDeclinedDownloadIsNotTracked() {
        admission.open();

        assertTrue(admission.admit(refusals::incrementAndGet, Optional::empty).isEmpty());
        admission.quiesceForShutdown();

        assertTrue(admission.admit(refusals::incrementAndGet, Optional::empty).isEmpty());
        assertEquals("shutdown closed admission", 1, refusals.get());
    }

    @Test
    public void shutdownCancelsADownloadThatNeverStartedAndReleasesItsLease() {
        admission.open();
        ReleasableLease lease = new ReleasableLease();
        AtomicBoolean ran = new AtomicBoolean();
        PackDownloadExecution download = admission.admit(refusals::incrementAndGet,
                () -> Optional.of(new PackDownloadExecution(lease, cancellation -> ran.set(true)))).orElseThrow();

        admission.quiesceForShutdown();
        download.run();

        assertTrue(download.isComplete());
        assertTrue(lease.closed.get());
        assertFalse(ran.get());
    }

    @Test
    public void shutdownWaitsForARunningDownloadToLetGoOfThePack() throws InterruptedException {
        admission.open();
        ReleasableLease lease = new ReleasableLease();
        CountDownLatch started = new CountDownLatch(1);
        AtomicBoolean stoppedByCancellation = new AtomicBoolean();
        PackDownloadExecution download = admission.admit(refusals::incrementAndGet,
                () -> Optional.of(new PackDownloadExecution(lease, cancellation -> {
                    started.countDown();
                    try {
                        new CountDownLatch(1).await();
                    } catch (InterruptedException interrupted) {
                        stoppedByCancellation.set(true);
                    }
                }))).orElseThrow();
        Thread worker = new Thread(download, "pack download test");
        worker.start();
        assertTrue(started.await(WORKER_WAIT_SECONDS, TimeUnit.SECONDS));

        admission.quiesceForShutdown();

        assertTrue(download.isComplete());
        assertTrue(stoppedByCancellation.get());
        assertTrue(lease.closed.get());
        worker.join(TimeUnit.SECONDS.toMillis(WORKER_WAIT_SECONDS));
        assertFalse(Thread.currentThread().isInterrupted());
    }

    @Test
    public void aFinishedDownloadNeedsNoCancellingAtShutdown() {
        admission.open();
        AtomicInteger runs = new AtomicInteger();
        PackDownloadExecution download = admission.admit(refusals::incrementAndGet,
                () -> Optional.of(new PackDownloadExecution(new ReleasableLease(), cancellation -> runs.incrementAndGet())))
                .orElseThrow();
        download.run();

        admission.quiesceForShutdown();

        assertEquals(1, runs.get());
        assertTrue(download.isComplete());
    }

    private static final class ReleasableLease implements LifecycleOperationCoordinator.Lease {
        private final AtomicBoolean closed = new AtomicBoolean();

        @Override
        public ActiveOperation operation() {
            return new ActiveOperation(1L, Domain.PACK_MUTATION, OperationKind.PACK_DOWNLOAD, "pack");
        }

        @Override
        public boolean isClosed() {
            return closed.get();
        }

        @Override
        public void close() {
            closed.set(true);
        }
    }
}
