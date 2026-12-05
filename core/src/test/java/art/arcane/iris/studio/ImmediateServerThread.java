package art.arcane.iris.studio;

import art.arcane.iris.world.task.TaskScheduler;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/**
 * Runs server-thread work at once on the caller and counts the hops, so a test sees what had to reach the server
 * thread without running one.
 */
final class ImmediateServerThread implements TaskScheduler {
    boolean primaryThread;
    int serverThreadHops;

    @Override
    public void runOnServerThread(Runnable task) {
        serverThreadHops++;
        task.run();
    }

    @Override
    public void runOnServerThreadLater(Runnable task, int delayTicks) {
        runOnServerThread(task);
    }

    @Override
    public CompletableFuture<Void> completeOnServerThread(Runnable task) {
        runOnServerThread(task);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public <T> CompletableFuture<T> supplyOnServerThread(Supplier<T> task) {
        serverThreadHops++;
        return CompletableFuture.completedFuture(task.get());
    }

    @Override
    public void runAsync(Runnable task) {
        task.run();
    }

    @Override
    public void runAsyncLater(Runnable task, int delayTicks) {
        task.run();
    }

    @Override
    public <T> Future<T> submitAsync(Callable<T> task) {
        try {
            return CompletableFuture.completedFuture(task.call());
        } catch (Exception e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    @Override
    public CompletableFuture<Void> completeAsync(Runnable task) {
        task.run();
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public int repeatOnServerThread(Runnable task, int intervalTicks) {
        return NOT_SCHEDULED;
    }

    @Override
    public int repeatAsync(Runnable task, int intervalTicks) {
        return NOT_SCHEDULED;
    }

    @Override
    public void cancelRepeating(int taskId) {
    }

    @Override
    public boolean isPrimaryThread() {
        return primaryThread;
    }

    @Override
    public boolean pauseWorker(long millis) {
        return false;
    }
}
