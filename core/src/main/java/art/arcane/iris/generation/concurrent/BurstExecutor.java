package art.arcane.iris.generation.concurrent;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.parallel.BurstExecutorSupport;
import java.util.concurrent.ExecutorService;

public class BurstExecutor extends BurstExecutorSupport {
    public BurstExecutor(ExecutorService executor, int burstSizeEstimate) {
        super(executor, burstSizeEstimate, IrisLogging::reportError);
    }
}
