package art.arcane.iris.modded.regeneration;

import net.minecraft.world.level.chunk.LevelChunk;

final class RegenerationSections {
    private RegenerationSections() {}

    static Runnable capture(LevelChunk chunk) {
        var sections = chunk.getSections().clone();
        for (int i = 0; i < sections.length; i++) {
            sections[i] = sections[i].copy();
        }
        return () -> {
            System.arraycopy(sections, 0, chunk.getSections(), 0, sections.length);
            chunk.markUnsaved();
        };
    }
}
