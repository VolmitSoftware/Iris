package art.arcane.iris.studio;

import art.arcane.iris.pack.PackValidationResult;

/**
 * What Studio asks of the block plugins before it opens a pack whose validation reported missing blocks.
 */
public interface BlockPluginReadiness {
    /** Whether {@code validation} misses blocks of a provider that has not registered its blocks yet. */
    boolean awaitsBlocksFor(PackValidationResult validation);

    /** Whether a plugin now provides a block that {@code validation} reported missing, so the result predates that plugin. */
    boolean providesBlocksMissingFrom(PackValidationResult validation);
}
