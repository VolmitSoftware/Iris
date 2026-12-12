package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.runtime.Engine;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertTrue;

public class CaveCarveScratchRetentionTest {
    @Test(timeout = 300000)
    public void retainedCarveScratchFollowsConcurrencyInsteadOfThreadsTimesCarvers() throws Exception {
        Engine engine = IrisCaveCarver3DScratchEquivalenceTest.createEngine(-54_777_863_784_492_918L, 4);
        List<IrisCaveCarver3D> carvers = new ArrayList<>();
        for (IrisCaveProfile profile : IrisCaveCarver3DScratchEquivalenceTest.profiles()) {
            carvers.add(new IrisCaveCarver3D(engine, profile));
        }
        for (int concurrency : new int[]{1, 4, 12}) {
            drain();
            Set<Thread> threads = ConcurrentHashMap.newKeySet();
            try (ForkJoinPool pool = new ForkJoinPool(concurrency)) {
                List<Future<?>> chunks = new ArrayList<>();
                for (int chunk = 0; chunk < concurrency * 3; chunk++) {
                    int chunkX = chunk;
                    chunks.add(pool.submit(() -> {
                        threads.add(Thread.currentThread());
                        for (IrisCaveCarver3D carver : carvers) {
                            IrisCaveCarver3DScratchEquivalenceTest.carve(carver, chunkX, -chunkX);
                        }
                    }));
                }
                for (Future<?> chunk : chunks) {
                    chunk.get(120, TimeUnit.SECONDS);
                }
            }
            List<CaveCarveScratch> pooled = drain();
            long instanceBytes = 0L;
            for (CaveCarveScratch scratch : pooled) {
                instanceBytes = Math.max(instanceBytes, arrayBytes(scratch));
            }
            long perThreadInstances = (long) threads.size() * carvers.size();
            System.out.println("IRIS_SCRATCH_RETENTION concurrency=" + concurrency + " threads=" + threads.size()
                    + " carvers=" + carvers.size() + " perThreadInstances=" + perThreadInstances
                    + " perThreadBytes=" + perThreadInstances * instanceBytes + " pooledInstances=" + pooled.size()
                    + " pooledBytes=" + pooled.size() * instanceBytes + " instanceBytes=" + instanceBytes);
            assertTrue(pooled.size() <= 2 * concurrency);
            assertTrue(pooled.size() < perThreadInstances || perThreadInstances <= 2L * concurrency);
            for (CaveCarveScratch scratch : pooled) {
                scratch.release();
            }
        }
    }

    private static List<CaveCarveScratch> drain() throws ReflectiveOperationException {
        Field poolField = CaveCarveScratch.class.getDeclaredField("POOL");
        poolField.setAccessible(true);
        Object pool = poolField.get(null);
        Field idleField = pool.getClass().getDeclaredField("idle");
        idleField.setAccessible(true);
        List<CaveCarveScratch> pooled = new ArrayList<>();
        Object node = ((AtomicReference<?>) idleField.get(pool)).getAndSet(null);
        while (node != null) {
            Field valueField = node.getClass().getDeclaredField("value");
            Field nextField = node.getClass().getDeclaredField("next");
            valueField.setAccessible(true);
            nextField.setAccessible(true);
            Object scratch = ((WeakReference<?>) valueField.get(node)).get();
            if (scratch != null) {
                pooled.add((CaveCarveScratch) scratch);
            }
            node = nextField.get(node);
        }
        return pooled;
    }

    private static long arrayBytes(Object root) throws IllegalAccessException {
        long bytes = 0L;
        for (Field field : root.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            field.setAccessible(true);
            Object value = field.get(root);
            if (value == null) {
                continue;
            }
            if (value.getClass().isArray()) {
                bytes += arrayBytes(value.getClass().getComponentType(), Array.getLength(value));
            } else if (value instanceof CaveDensityLattice lattice) {
                bytes += arrayBytes(lattice);
            }
        }
        return bytes;
    }

    private static long arrayBytes(Class<?> component, int length) {
        long element = component == long.class || component == double.class ? 8L
                : component == int.class || component == float.class ? 4L
                : component == short.class || component == char.class ? 2L
                : component == byte.class || component == boolean.class ? 1L : 4L;
        return 16L + element * length;
    }
}
