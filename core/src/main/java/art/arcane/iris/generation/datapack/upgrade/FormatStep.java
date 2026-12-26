package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.pack.PackFormat;

import java.util.function.Consumer;

/** Rewrites files to a newer format. */
interface FormatStep {
    /** Files older than this need the step. */
    PackFormat until();

    /**
     * Returns the file as {@link #until()} writes it. A type that the step does not know is an
     * {@link IllegalArgumentException}, never left as it was.
     *
     * @param from  the format of the file, older than {@link #until()}
     * @param id    the id of the entry, with its {@link Usage} behind it when an older file asked for it
     * @param notes gets what the newer format cannot say
     */
    Json upgrade(PackFormat from, String registry, String id, Json file, Consumer<String> notes);
}
