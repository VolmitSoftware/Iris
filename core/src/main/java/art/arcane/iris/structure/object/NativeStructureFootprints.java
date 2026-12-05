package art.arcane.iris.structure.object;

import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;
import art.arcane.volmlib.util.collection.KList;

/** The native structure pieces a placement must keep clear of. */
public interface NativeStructureFootprints {
    /**
     * World-space native structure piece bounds overlapping the given XZ rect. The answer is a pure function of the
     * seed, the registries and this pack's structure policy, so it never depends on generation order.
     */
    KList<NativeStructureVolume> getNativeStructureVolumes(int minX, int minZ, int maxX, int maxZ);
}
