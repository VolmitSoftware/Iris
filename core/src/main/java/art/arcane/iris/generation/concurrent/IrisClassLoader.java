package art.arcane.iris.generation.concurrent;

import java.util.function.Supplier;

/** Forge 47 looks up class parents through the context loader, even on common pool workers. */
public final class IrisClassLoader {
    private IrisClassLoader() {}

    public static <T> T call(Supplier<T> task) {
        Thread worker = Thread.currentThread();
        ClassLoader previous = worker.getContextClassLoader();
        ClassLoader iris = IrisClassLoader.class.getClassLoader();
        if (previous == iris || previous != ClassLoader.getSystemClassLoader()) {
            return task.get();
        }
        worker.setContextClassLoader(iris);
        try {
            return task.get();
        } finally {
            worker.setContextClassLoader(previous);
        }
    }

    public static void run(Runnable task) {
        call(() -> {
            task.run();
            return null;
        });
    }
}
