package art.arcane.iris.generation.procedural.part;

/** Branch steering and the spherical exclusion test, shared with the sketch. */
public final class CrownInfluence {
    private final double east, up, south, x, y, z, radius;
    public CrownInfluence(double east, double up, double south, double x, double y, double z, double radius) {
        this.east = east;
        this.up = up;
        this.south = south;
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = radius;
    }

    public boolean excludes(double px, double py, double pz) {
        return radius > 0.0 && distance(px, py, pz) < radius;
    }

    private double distance(double px, double py, double pz) {
        return Math.sqrt((px-x)*(px-x) + (py-y)*(py-y) + (pz-z)*(pz-z));
    }

    public double force(int axis, double px, double py, double pz) {
        double wind = axis == 0 ? east : axis == 1 ? up : south;
        if (radius <= 0.0) return wind;
        double d = distance(px, py, pz);
        double offset = axis == 0 ? px-x : axis == 1 ? py-y : pz-z;
        double weight = Math.max(0.0, 1.0 - (d - radius) / Math.max(1.0, radius));
        return wind + offset * weight / Math.max(d, 0.001);
    }
}
