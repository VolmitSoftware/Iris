/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.spi;

import java.util.concurrent.CompletableFuture;

/**
 * Settles a {@link CompletableFuture} from work that may throw. Whatever the work throws, an {@link Error} such as
 * {@link OutOfMemoryError} or {@link StackOverflowError} included, completes the future exceptionally and goes no
 * further: the future is the failure's one channel, so nothing is logged or rethrown here and whoever reads the
 * future reports it. This is the contract of {@link CompletableFuture#supplyAsync}, kept for work that has to be
 * scheduled or composed by hand. An {@link InterruptedException} also restores the thread's interrupt flag.
 */
public final class FutureCompletion {
    private FutureCompletion() {
    }

    /**
     * Completes {@code future} with what {@code computation} returns, or exceptionally with what it throws.
     */
    public static <T> void complete(CompletableFuture<T> future, Computation<? extends T> computation) {
        handOff(future, () -> future.complete(computation.compute()));
    }

    /**
     * Runs {@code action} and completes {@code future} with {@code null}, or exceptionally with what it throws.
     */
    public static void run(CompletableFuture<Void> future, Action action) {
        complete(future, () -> {
            action.run();
            return null;
        });
    }

    /**
     * Runs {@code handOff}, which arranges for {@code future} to complete later, for instance by scheduling the
     * work or attaching callbacks. When the hand-off itself throws, {@code future} completes exceptionally with that
     * failure. Returns whether the hand-off ran to its end.
     */
    public static boolean handOff(CompletableFuture<?> future, Action handOff) {
        try {
            handOff.run();
            return true;
        } catch (Throwable failure) {
            fail(future, failure);
            return false;
        }
    }

    /**
     * The future {@code operation} returns, or a future failed with what it throws before returning one.
     */
    public static <T> CompletableFuture<T> start(Operation<T> operation) {
        try {
            return operation.start();
        } catch (Throwable failure) {
            CompletableFuture<T> failed = new CompletableFuture<>();
            fail(failed, failure);
            return failed;
        }
    }

    private static void fail(CompletableFuture<?> future, Throwable failure) {
        if (failure instanceof InterruptedException) {
            Thread.currentThread().interrupt();
        }
        future.completeExceptionally(failure);
    }

    @FunctionalInterface
    public interface Computation<T> {
        T compute() throws Exception;
    }

    @FunctionalInterface
    public interface Action {
        void run() throws Exception;
    }

    @FunctionalInterface
    public interface Operation<T> {
        CompletableFuture<T> start() throws Exception;
    }
}
