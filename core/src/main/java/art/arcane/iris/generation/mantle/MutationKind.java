package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.matter.MatterCavern;

/** What an object mutation writes. Types without a kind of their own share {@link #OTHER} and differ by class. */
enum MutationKind {
    BLOCK(NativeBlockState.class, false),
    HYDROLOGY(HydrologyCaveCell.class, false),
    CAVERN(MatterCavern.class, false),
    STRING(String.class, false),
    IDENTIFIER(Identifier.class, true),
    TILE(TileWrapper.class, true),
    TREE_MATERIAL(TreeBlockMaterial.class, true),
    OTHER(null, false);

    static final int BITS = 3;
    private static final MutationKind[] KINDS = values();

    /** Null for {@link #OTHER}. */
    final Class<?> type;
    final int bit;
    /** The kinds whose writes decide what a position holds of this one: a block clears its identifier, tile and tree material. */
    final int decidedBy;

    MutationKind(Class<?> type, boolean clearedByBlocks) {
        this.type = type;
        this.bit = 1 << ordinal();
        this.decidedBy = bit | (clearedByBlocks ? 1 : 0);
    }

    static MutationKind at(int ordinal) {
        return KINDS[ordinal];
    }

    static MutationKind ofValue(Object value) {
        return value instanceof NativeBlockState ? BLOCK : ofType(value.getClass());
    }

    static MutationKind ofType(Class<?> type) {
        if (type == NativeBlockState.class) {
            return BLOCK;
        }
        if (type == HydrologyCaveCell.class) {
            return HYDROLOGY;
        }
        if (type == String.class) {
            return STRING;
        }
        if (type == MatterCavern.class) {
            return CAVERN;
        }
        if (type == TreeBlockMaterial.class) {
            return TREE_MATERIAL;
        }
        if (type == Identifier.class) {
            return IDENTIFIER;
        }
        return type == TileWrapper.class ? TILE : OTHER;
    }
}
