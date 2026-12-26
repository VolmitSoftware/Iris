package art.arcane.iris.generation.datapack.density;

import art.arcane.iris.generation.datapack.noise.Interval;

/**
 * Part of a density function. {@link DensityNodes} keeps one instance of each, so two nodes with the same content are the
 * same object.
 */
public final class DensityNode {
    static final int NO_AXES = 0;
    static final int X = 1;
    static final int Y = 2;
    static final int Z = 4;
    static final int ALL_AXES = X | Y | Z;

    final DensityOp op;
    final DensityDetail detail;
    final DensityNode[] inputs;
    /** The axes along which the value can change. */
    final int axes;
    private final int hash;
    /** Null until {@link DensityNodes#range} was asked for it. */
    Interval range;

    DensityNode(DensityOp op, DensityDetail detail, DensityNode[] inputs, int axes) {
        this.op = op;
        this.detail = detail;
        this.inputs = inputs;
        this.axes = axes;
        int hash = 31 * op.name().hashCode() + detail.hashCode();
        for (DensityNode input : inputs) {
            hash = 31 * hash + input.hash;
        }
        this.hash = hash;
    }

    DensityNode input() {
        return inputs[0];
    }

    boolean isConstant() {
        return op == DensityOp.CONSTANT;
    }

    float value() {
        return ((DensityDetail.Value) detail).value();
    }

    /** Whether the node is {@code 0}, which the game treats as "left out". */
    boolean isZero() {
        return isConstant() && Float.compare(value(), 0F) == 0;
    }

    /** Whether the other node has the same content. Inputs are compared by identity. */
    boolean matches(DensityNode other) {
        if (hash != other.hash || op != other.op || inputs.length != other.inputs.length || !detail.equals(other.detail)) {
            return false;
        }
        for (int i = 0; i < inputs.length; i++) {
            if (inputs[i] != other.inputs[i]) {
                return false;
            }
        }
        return true;
    }

    int hash() {
        return hash;
    }
}
