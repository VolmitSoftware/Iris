package art.arcane.iris.probe.cave.view;

import java.util.ArrayList;
import java.util.List;

/** The faces drawn for one block state. A full cube keeps the quads of each cell face apart so a ray tests only the one it enters. */
final class BlockShape {
    static final BlockShape EMPTY = new BlockShape(List.of());

    final BlockQuad[] quads;
    final BlockQuad[][] faces;
    final boolean cube;
    final boolean opaque;
    final boolean translucent;

    BlockShape(List<BlockQuad> all) {
        List<List<BlockQuad>> covered = new ArrayList<>();
        for (int face = 0; face < 6; face++) {
            covered.add(new ArrayList<>());
        }
        boolean full = !all.isEmpty();
        boolean seeThrough = false;
        for (BlockQuad quad : all) {
            int face = quad.coveredFace();
            full &= face >= 0;
            if (face >= 0) {
                covered.get(face).add(quad);
            }
            seeThrough |= quad.texture().translucent();
        }
        boolean solid = true;
        BlockQuad[][] sides = new BlockQuad[6][];
        for (int face = 0; face < 6; face++) {
            full &= !covered.get(face).isEmpty();
            solid &= covered.get(face).stream().anyMatch((BlockQuad quad) -> quad.texture().opaque());
            sides[face] = covered.get(face).toArray(BlockQuad[]::new);
        }
        quads = all.toArray(BlockQuad[]::new);
        faces = sides;
        cube = full;
        opaque = full && solid;
        translucent = seeThrough;
    }
}
