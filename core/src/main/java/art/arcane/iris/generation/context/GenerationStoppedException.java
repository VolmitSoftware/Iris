package art.arcane.iris.generation.context;

import java.util.concurrent.CancellationException;

/** Nobody waits for the chunk any more. What it has written so far stays valid for the chunks around it. */
public final class GenerationStoppedException extends CancellationException {
    private static final long serialVersionUID = 1L;

    public GenerationStoppedException() {
        super("The chunk is not wanted any more.");
    }
}
