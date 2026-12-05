package art.arcane.iris.pack.loading;

import art.arcane.iris.spi.PlatformSource;

/** Which world a loader's prefetch cache belongs to, and the platform whose data folder keeps it. */
public record PrefetchIdentity(long seed, int dimensionVersion, String dimensionKey, PlatformSource platform) {
}
