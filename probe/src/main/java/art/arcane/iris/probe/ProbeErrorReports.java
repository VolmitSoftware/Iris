package art.arcane.iris.probe;


import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Errors the engine reports asynchronously while the probe runs, collected so they can be attributed and printed. */
final class ProbeErrorReports {
    private static final List<Throwable> REPORTED = Collections.synchronizedList(new ArrayList<>());

    private ProbeErrorReports() {
    }

    static void clear() {
        REPORTED.clear();
    }

    static void record(Throwable error) {
        REPORTED.add(error);
    }

    static List<Throwable> settleAndDrain() throws InterruptedException {
        List<Throwable> drained = new ArrayList<>();
        long quietSince = System.currentTimeMillis();
        long start = quietSince;
        while (System.currentTimeMillis() - start < 15000L) {
            List<Throwable> batch = drainReported();
            if (batch.isEmpty()) {
                if (System.currentTimeMillis() - quietSince >= 1500L) {
                    break;
                }
            } else {
                drained.addAll(batch);
                quietSince = System.currentTimeMillis();
            }
            Thread.sleep(50L);
        }
        return drained;
    }

    static List<Throwable> drainReported() {
        synchronized (REPORTED) {
            List<Throwable> drained = new ArrayList<>(REPORTED);
            REPORTED.clear();
            return drained;
        }
    }

    static void printDistinctCauses(String label, List<Throwable> errors) {
        if (errors.isEmpty()) {
            return;
        }
        Map<String, Integer> distinct = new LinkedHashMap<>();
        for (Throwable error : errors) {
            distinct.merge(causeKey(error), 1, Integer::sum);
        }
        System.out.println("[genprobe] " + label + " (" + distinct.size() + " distinct):");
        for (Map.Entry<String, Integer> entry : distinct.entrySet()) {
            System.out.println("  x" + entry.getValue() + " " + entry.getKey());
        }
        for (Throwable error : errors) {
            error.printStackTrace(System.out);
        }
    }

    static String causeKey(Throwable failure) {
        List<Throwable> chain = new ArrayList<>();
        Throwable cause = failure;
        while (cause != null && !chain.contains(cause)) {
            chain.add(cause);
            cause = cause.getCause();
        }
        Throwable root = chain.get(chain.size() - 1);
        return root.getClass().getName() + ": " + root.getMessage() + " @ " + siteOf(chain);
    }

    private static String siteOf(List<Throwable> chain) {
        for (int i = chain.size() - 1; i >= 0; i--) {
            for (StackTraceElement frame : chain.get(i).getStackTrace()) {
                String className = frame.getClassName();
                if (className.startsWith("art.arcane.") && !className.startsWith("art.arcane.iris.probe.")) {
                    return frame.toString();
                }
            }
        }
        StackTraceElement[] trace = chain.get(chain.size() - 1).getStackTrace();
        return trace.length > 0 ? trace[0].toString() : "<no frames>";
    }
}
