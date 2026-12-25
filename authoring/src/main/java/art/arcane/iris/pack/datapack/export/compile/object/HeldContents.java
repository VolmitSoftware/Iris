package art.arcane.iris.pack.datapack.export.compile.object;

import art.arcane.iris.pack.datapack.export.TemplateCell;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;

import java.util.List;
import java.util.Objects;

/**
 * What a block of an object holds.
 *
 * @param support     the block it hangs from or stands on; null for one that needs none
 * @param inhabitants the entities that stand on it
 */
public record HeldContents(ObjectFixture fixture, TemplateCell support, List<CompoundTag> inhabitants) {
    public HeldContents {
        Objects.requireNonNull(fixture, "Block fixture");
        inhabitants = List.copyOf(inhabitants);
    }

    /** What stays when another block takes the place of this one. */
    HeldContents inhabitantsOnly() {
        return new HeldContents(new ObjectFixture(List.of(), null, fixture.marker(), List.of()), support, inhabitants);
    }
}
