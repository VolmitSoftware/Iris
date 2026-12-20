package art.arcane.iris.modded.command;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.ModdedPlatformWorld;

final class RegenerationSections {
    private RegenerationSections() {}

    static Runnable capture(ModdedPlatformWorld world, int x, int z) {
        var chunk = world.level().getChunk(x, z);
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
