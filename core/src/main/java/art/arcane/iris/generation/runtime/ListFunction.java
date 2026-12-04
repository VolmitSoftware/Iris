package art.arcane.iris.generation.runtime;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.PlatformSource;

public interface ListFunction<R> {
    String key();
    String fancyName();

    /** @param platform where registry-backed values are read from, on use */
    R apply(IrisData data, PlatformSource platform);
}
