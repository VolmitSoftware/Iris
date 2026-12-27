package art.arcane.iris.generation.terrain;

import art.arcane.iris.pack.value.IrisRange;

/** World heights in a row that share one answer. */
public final class HeightBand {
    private int lowest = Integer.MIN_VALUE;
    private int highest = Integer.MAX_VALUE;

    public boolean contains(int worldY) {
        return worldY >= lowest && worldY <= highest;
    }

    /** The highest height up from this one that lies outside the band as well. */
    public int lastOutside(int y) {
        return y < lowest && lowest <= highest ? lowest - 1 : Integer.MAX_VALUE;
    }

    /** How far above this world height the band ends. */
    public int highestAbove(int worldY) {
        return (int) Math.min(Integer.MAX_VALUE, (long) highest - worldY);
    }

    public void narrow(int lowestY, int highestY) {
        lowest = Math.max(lowest, lowestY);
        highest = Math.min(highest, highestY);
    }

    void set(int lowestY, int highestY) {
        lowest = lowestY;
        highest = highestY;
    }

    void narrow(HeightBand other) {
        narrow(other.lowest, other.highest);
    }

    /** Keeps the heights on the same side of the range's ends as this one. */
    void narrowTo(IrisRange range, int worldY) {
        if (worldY < range.getMin()) {
            narrow(Integer.MIN_VALUE, (int) Math.ceil(range.getMin()) - 1);
        } else if (worldY > range.getMax()) {
            narrow((int) Math.floor(range.getMax()) + 1, Integer.MAX_VALUE);
        } else {
            narrow((int) Math.ceil(range.getMin()), (int) Math.floor(range.getMax()));
        }
    }
}
