package art.arcane.iris.generation.procedural.part;

/** The voxel transform and face tests shared with Studio's sketch. */
public final class ModifierMath {
    private int x;
    private int y;
    private int z;

    public ModifierMath(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public int x() { return x; }
    public int y() { return y; }
    public int z() { return z; }

    /** Fit the edge voxels to the outer pixels. A one-block axis goes through the middle. */
    public static int pixel(int at, int low, int high, int pixels) {
        double t = high == low ? 0.5 : (at - low) * 1.0 / (high - low);
        return (int) (t * (pixels - 1) + 0.5);
    }

    public static boolean region(WarpRegion selection, boolean sideX, boolean top, boolean bottom,
                                 boolean sideZ, int dx, int dy, int dz, double reach) {
        int axes = (sideX ? 1 : 0) + (top || bottom ? 1 : 0) + (sideZ ? 1 : 0);
        return switch (selection) {
            case SURFACE -> axes > 0;
            case EDGES -> axes >= 2;
            case CORNERS -> axes == 3;
            case TOP -> top;
            case BOTTOM -> bottom;
            case INTERIOR -> axes == 0;
            case SPHERE -> 1.0 * dx * dx + 1.0 * dy * dy + 1.0 * dz * dz <= reach * reach;
            default -> true;
        };
    }

    public static boolean cuts(WarpMode mode) {
        return mode == WarpMode.HOLLOW || mode == WarpMode.INSET || mode == WarpMode.ERODE || mode == WarpMode.BEVEL;
    }

    public static boolean compresses(WarpMode mode) {
        return mode == WarpMode.TAPER || mode == WarpMode.INFLATE || mode == WarpMode.ATTRACT ||
                mode == WarpMode.REPEL || mode == WarpMode.LATTICE;
    }

    public static boolean copies(WarpMode mode) {
        return mode == WarpMode.MIRROR || mode == WarpMode.EXTRUDE || mode == WarpMode.REPEAT;
    }

    public static int count(WarpMode mode, double amount) {
        return mode == WarpMode.MIRROR ? 1 : Math.min(32, (int) Math.rint(Math.abs(amount)));
    }

    public static WarpRegion cutRegion(WarpMode mode) {
        return mode == WarpMode.BEVEL ? WarpRegion.EDGES : WarpRegion.SURFACE;
    }

    public static int fallen(int y, int base, int support, double amount) {
        int fall = (int) Math.rint(Math.abs(amount));
        return Math.min(y, Math.max(Math.max(base, support + 1), y - fall));
    }

    public static int band(int coordinate, double span) {
        double v = coordinate / span;
        int whole = (int) v;
        return v < whole ? whole - 1 : whole;
    }

    public void move(WarpMode mode, double amount, double span, int px, int py, int pz,
                     double east, double up, double south, int copy) {
        int dx = x - px;
        int dy = y - py;
        int dz = z - pz;
        double t = Math.max(0.0, Math.min(1.0, dy / span));
        double u = 0.0;
        double v = 0.0;
        double w = 0.0;
        if (mode == WarpMode.BEND || mode == WarpMode.SHEAR) {
            u = amount * t * (mode == WarpMode.BEND ? t : 1.0);
        } else if (mode == WarpMode.TWIST) {
            // Integer shears give a rotation with a one-to-one inverse on each layer.
            double angle = amount * t * Math.PI / 360.0;
            double shear = -Math.sin(angle) / (1.0 + Math.cos(angle));
            for (int i = 0; i < 2; i++) {
                dx += (int) Math.rint(shear * dz);
                dz += (int) Math.rint(Math.sin(angle) * dx);
                dx += (int) Math.rint(shear * dz);
            }
            x = px + dx;
            z = pz + dz;
        } else if (mode == WarpMode.TAPER || mode == WarpMode.INFLATE) {
            double scale = amount * 0.01 * (mode == WarpMode.TAPER ? -t : 4.0 * t * (1.0 - t));
            scale = Math.max(-1.0, scale);
            u = dx * scale;
            w = dz * scale;
        } else if (mode == WarpMode.EXPLODE) {
            v = band(dy, span) * amount;
        } else if (mode == WarpMode.FRACTURE || mode == WarpMode.SUBDIVIDE) {
            u = (band(dx, span) + 0.5) * amount;
            w = (band(dz, span) + 0.5) * amount;
            if (mode == WarpMode.FRACTURE) {
                v = band(dy, span) * amount;
            }
        } else if (mode == WarpMode.ATTRACT || mode == WarpMode.REPEL || mode == WarpMode.LATTICE) {
            double distance = Math.sqrt(1.0 * dx * dx + 1.0 * dy * dy + 1.0 * dz * dz);
            double weight = Math.max(0.0, 1.0 - distance / span);
            weight = weight * weight * (3.0 - 2.0 * weight);
            if (mode == WarpMode.LATTICE) {
                u = weight * east;
                v = weight * up;
                w = weight * south;
            } else if (distance > 0.0) {
                double force = mode == WarpMode.ATTRACT ? -Math.min(distance, amount * weight) : amount * weight;
                u = force * dx / distance;
                v = force * dy / distance;
                w = force * dz / distance;
            }
        } else if (mode == WarpMode.MIRROR) {
            x = px - dx;
        } else if (mode == WarpMode.EXTRUDE) {
            v = amount < 0.0 ? -copy : copy;
        } else if (mode == WarpMode.REPEAT) {
            u = copy * span * (amount < 0.0 ? -1.0 : 1.0);
        }
        x += offset(u);
        y += offset(v);
        z += offset(w);
    }

    private static int offset(double delta) {
        return (int) Math.rint(Math.max(-256.0, Math.min(256.0, delta)));
    }
}
