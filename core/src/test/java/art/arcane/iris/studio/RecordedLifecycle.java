package art.arcane.iris.studio;

import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator.ActiveOperation;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator.Domain;
import art.arcane.iris.world.lifecycle.LifecycleOperationCoordinator.OperationKind;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * Stands in for the server-wide lifecycle coordinator on the calling thread and records the leases Studio takes, so
 * a test can tell a released lease from one a failed close keeps.
 */
final class RecordedLifecycle implements AutoCloseable {
    private final LifecycleOperationCoordinator coordinator = mock(LifecycleOperationCoordinator.class);
    private final MockedStatic<LifecycleOperationCoordinator> lifecycle = mockStatic(LifecycleOperationCoordinator.class);
    private final List<RecordedLease> leases = new CopyOnWriteArrayList<>();
    private final AtomicLong nextOperationId = new AtomicLong(1L);

    RecordedLifecycle() {
        when(coordinator.acquire(any(), any(), anyString())).thenAnswer(invocation -> {
            RecordedLease lease = new RecordedLease(new ActiveOperation(nextOperationId.getAndIncrement(),
                    invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2)));
            leases.add(lease);
            return lease;
        });
        when(coordinator.active(any())).thenReturn(Optional.empty());
        lifecycle.when(LifecycleOperationCoordinator::get).thenReturn(coordinator);
    }

    void restartUnderWay() {
        doReturn(Optional.of(new ActiveOperation(nextOperationId.getAndIncrement(), Domain.SERVER_LIFECYCLE,
                OperationKind.SERVER_RESTART, "server"))).when(coordinator).active(Domain.SERVER_LIFECYCLE);
    }

    void refuseLeases(RuntimeException refusal) {
        doThrow(refusal).when(coordinator).acquire(any(), any(), anyString());
    }

    List<String> leasedTargets() {
        return leases.stream().map(lease -> lease.operation().target()).toList();
    }

    List<String> heldTargets() {
        return leases.stream().filter(lease -> !lease.isClosed()).map(lease -> lease.operation().target()).toList();
    }

    @Override
    public void close() {
        lifecycle.close();
    }

    private static final class RecordedLease implements LifecycleOperationCoordinator.Lease {
        private final ActiveOperation operation;
        private final AtomicBoolean closed = new AtomicBoolean();

        private RecordedLease(ActiveOperation operation) {
            this.operation = operation;
        }

        @Override
        public ActiveOperation operation() {
            return operation;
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
