package art.arcane.iris.world.pregen;

import io.papermc.lib.PaperLib;
import org.bukkit.Chunk;
import org.bukkit.World;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;

/**
 * Starts async chunk loads through the world's own {@code getChunkAtAsync} overloads when the server exposes them,
 * preferring the urgent overload, and falls back to PaperLib. A request that cannot start comes back as a failed
 * future carrying the first failure.
 */
final class PaperChunkRequests {
    private static final int URGENT_PARAMETER_COUNT = 4;
    private static final String PAPERLIB_MODE = "paperlib";

    private final World world;
    private final Method urgentMethod;
    private final Method standardMethod;
    private final String mode;
    private final boolean urgent;

    private PaperChunkRequests(World world, Method urgentMethod, Method standardMethod, String mode, boolean urgent) {
        this.world = world;
        this.urgentMethod = urgentMethod;
        this.standardMethod = standardMethod;
        this.mode = mode;
        this.urgent = urgent;
    }

    static PaperChunkRequests resolve(World world, boolean urgent) {
        if (world == null) {
            return new PaperChunkRequests(null, null, null, PAPERLIB_MODE, urgent);
        }

        Class<?> worldClass = world.getClass();
        Method urgentMethod = resolveChunkAsyncMethod(worldClass, int.class, int.class, boolean.class, boolean.class);
        Method standardMethod = resolveChunkAsyncMethod(worldClass, int.class, int.class, boolean.class);
        if (urgentMethod != null) {
            return new PaperChunkRequests(world, urgentMethod, standardMethod,
                    "world#getChunkAtAsync(int,int,boolean,boolean)", urgent);
        }
        if (standardMethod != null) {
            return new PaperChunkRequests(world, null, standardMethod, "world#getChunkAtAsync(int,int,boolean)", urgent);
        }
        return new PaperChunkRequests(world, null, null, PAPERLIB_MODE, urgent);
    }

    String mode() {
        return mode;
    }

    CompletableFuture<Chunk> request(int x, int z) {
        Throwable failure = null;
        for (Method method : new Method[]{urgentMethod, standardMethod}) {
            if (method == null) {
                continue;
            }
            Attempt attempt = invoke(method, x, z);
            if (attempt.future() != null) {
                return attempt.future();
            }
            failure = failure == null ? attempt.failure() : failure;
        }

        try {
            CompletableFuture<Chunk> future = PaperLib.getChunkAtAsync(world, x, z, true, urgent);
            if (future != null) {
                return future;
            }
        } catch (RuntimeException | LinkageError e) {
            if (failure == null) {
                failure = e;
            }
        }

        if (failure == null) {
            failure = new IllegalStateException("Chunk async access returned no future.");
        }
        return CompletableFuture.failedFuture(requestFailure(x, z, failure));
    }

    IllegalStateException requestFailure(int x, int z, Throwable cause) {
        return new IllegalStateException("Failed to request async chunk " + x + "," + z + " in world "
                + (world == null ? null : world.getName()), cause);
    }

    private Attempt invoke(Method method, int x, int z) {
        Object result;
        try {
            result = method.getParameterCount() == URGENT_PARAMETER_COUNT
                    ? method.invoke(world, x, z, true, urgent)
                    : method.invoke(world, x, z, true);
        } catch (InvocationTargetException e) {
            return new Attempt(null, e.getCause() == null ? e : e.getCause());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return new Attempt(null, e);
        }

        if (result instanceof CompletableFuture<?> future) {
            return new Attempt(asChunkFuture(future), null);
        }
        return new Attempt(null, new IllegalStateException("Chunk async method returned a non-future result."));
    }

    @SuppressWarnings("unchecked")
    private static CompletableFuture<Chunk> asChunkFuture(CompletableFuture<?> future) {
        return (CompletableFuture<Chunk>) future;
    }

    private static Method resolveChunkAsyncMethod(Class<?> worldClass, Class<?>... parameterTypes) {
        try {
            return worldClass.getMethod("getChunkAtAsync", parameterTypes);
        } catch (NoSuchMethodException ignored) {
        }

        try {
            return World.class.getMethod("getChunkAtAsync", parameterTypes);
        } catch (NoSuchMethodException ignored) {
        }

        return null;
    }

    private record Attempt(CompletableFuture<Chunk> future, Throwable failure) {
    }
}
