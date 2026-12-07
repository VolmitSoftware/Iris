package art.arcane.iris.world.runtime;

/** The server runtime that Iris injects its generation hooks into. */
public interface RuntimeInjectionTarget {
    /** Whether the server's native binding is bound and able to inject; a fallback binding is not. */
    boolean usable();

    /** Injects the hooks; false when the server refused them. */
    boolean inject();
}
