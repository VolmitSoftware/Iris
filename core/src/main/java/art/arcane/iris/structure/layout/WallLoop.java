/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.structure.layout;

import java.util.ArrayList;
import java.util.List;

/** Loops for walls whose sides run along an axis or evenly across both. Blocks show any other angle as a row of uneven steps. */
final class WallLoop {
    /** Sides no longer than this are left out where the ones beside them can meet instead. */
    private static final int SCRAP = 3;

    private WallLoop() {
    }

    /** Which columns a side should keep off. */
    interface Ground {
        boolean bars(int x, int z);
    }

    /** The loop with every side at another angle bent once, outward where the ground allows it. */
    static List<WallCorner> straightened(List<WallCorner> loop, Ground ground) {
        boolean clockwise = area(loop) > 0;
        List<WallCorner> bent = new ArrayList<>();
        for (int index = 0; index < loop.size(); index++) {
            WallCorner from = loop.get(index);
            WallCorner to = loop.get((index + 1) % loop.size());
            bent.add(from);
            WallCorner bend = bend(from, to, clockwise, ground);
            if (bend != null) {
                bent.add(bend);
            }
        }
        List<WallCorner> merged = merged(bent);
        for (int index = 0; index < merged.size() && merged.size() > 4; index++) {
            if (joinOver(merged, index, ground)) {
                merged = merged(merged);
                index = -1;
            }
        }
        return merged.size() < 3 || area(merged) == 0 ? List.copyOf(loop) : merged;
    }

    /** Twice the area inside, negative when the loop runs counterclockwise seen from above. */
    static long area(List<WallCorner> loop) {
        long area = 0;
        for (int index = 0; index < loop.size(); index++) {
            WallCorner corner = loop.get(index);
            WallCorner next = loop.get((index + 1) % loop.size());
            area += (long) corner.x() * next.z() - (long) next.x() * corner.z();
        }
        return area;
    }

    private static boolean isStraight(int alongX, int alongZ) {
        return alongX == 0 || alongZ == 0 || Math.abs(alongX) == Math.abs(alongZ);
    }

    /** Where a side turns from an axis to the diagonal or back; null when it needs no turn or both ways around are worse. */
    private static WallCorner bend(WallCorner from, WallCorner to, boolean clockwise, Ground ground) {
        int alongX = to.x() - from.x();
        int alongZ = to.z() - from.z();
        if (isStraight(alongX, alongZ)) {
            return null;
        }
        int across = Math.min(Math.abs(alongX), Math.abs(alongZ));
        WallCorner late = new WallCorner(to.x() - Integer.signum(alongX) * across, to.z() - Integer.signum(alongZ) * across);
        WallCorner early = new WallCorner(from.x() + Integer.signum(alongX) * across, from.z() + Integer.signum(alongZ) * across);
        boolean lateIsOut = ((long) (late.x() - from.x()) * alongZ - (long) (late.z() - from.z()) * alongX > 0) == clockwise;
        WallCorner outer = lateIsOut ? late : early;
        WallCorner inner = lateIsOut ? early : late;
        int barredOut = barred(from, outer, ground) + barred(outer, to, ground);
        int barredIn = barredOut == 0 ? 0 : barred(from, inner, ground) + barred(inner, to, ground);
        if (Math.min(barredOut, barredIn) > barred(from, to, ground)) {
            return null;
        }
        return barredIn < barredOut ? inner : outer;
    }

    /** How many columns of the loop lie where they should not. */
    static int barred(List<WallCorner> loop, Ground ground) {
        int barred = 0;
        for (int index = 0; index < loop.size(); index++) {
            barred += barred(loop.get(index), loop.get((index + 1) % loop.size()), ground);
        }
        return barred;
    }

    private static int barred(WallCorner from, WallCorner to, Ground ground) {
        int steps = Math.max(Math.abs(to.x() - from.x()), Math.abs(to.z() - from.z()));
        int barred = 0;
        for (int step = 1; step <= steps; step++) {
            int x = (int) Math.round(from.x() + (double) (to.x() - from.x()) * step / steps);
            int z = (int) Math.round(from.z() + (double) (to.z() - from.z()) * step / steps);
            barred += ground.bars(x, z) ? 1 : 0;
        }
        return barred;
    }

    /** Leaves out corners that are no turn. */
    static List<WallCorner> merged(List<WallCorner> loop) {
        List<WallCorner> merged = new ArrayList<>(loop);
        for (int index = 0; index < merged.size() && merged.size() > 3; index++) {
            WallCorner before = merged.get(Math.floorMod(index - 1, merged.size()));
            WallCorner here = merged.get(index);
            WallCorner after = merged.get((index + 1) % merged.size());
            long turn = (long) (here.x() - before.x()) * (after.z() - here.z()) - (long) (after.x() - here.x()) * (here.z() - before.z());
            if (turn == 0) {
                merged.remove(index);
                index = -1;
            }
        }
        return merged;
    }

    /** Takes out the side that starts at a corner if it is a scrap, and lets the two beside it meet. */
    private static boolean joinOver(List<WallCorner> loop, int index, Ground ground) {
        int size = loop.size();
        int next = (index + 1) % size;
        WallCorner from = loop.get(index);
        WallCorner to = loop.get(next);
        if (Math.max(Math.abs(to.x() - from.x()), Math.abs(to.z() - from.z())) > SCRAP) {
            return false;
        }
        WallCorner before = loop.get(Math.floorMod(index - 1, size));
        WallCorner after = loop.get((index + 2) % size);
        if (!isStraight(from.x() - before.x(), from.z() - before.z()) || !isStraight(after.x() - to.x(), after.z() - to.z())) {
            return false;
        }
        int inX = Integer.signum(from.x() - before.x());
        int inZ = Integer.signum(from.z() - before.z());
        int outX = Integer.signum(after.x() - to.x());
        int outZ = Integer.signum(after.z() - to.z());
        int turn = inX * outZ - inZ * outX;
        int further = (to.x() - from.x()) * outZ - (to.z() - from.z()) * outX;
        if (turn == 0 || further % turn != 0) {
            return false;
        }
        WallCorner meeting = new WallCorner(from.x() + inX * (further / turn), from.z() + inZ * (further / turn));
        boolean runsOn = (meeting.x() - before.x()) * inX + (meeting.z() - before.z()) * inZ > 0
                && (after.x() - meeting.x()) * outX + (after.z() - meeting.z()) * outZ > 0;
        if (!runsOn || Math.abs(further / turn) > 2 * SCRAP || barred(before, meeting, ground) + barred(meeting, after, ground) > 0) {
            return false;
        }
        loop.set(index, meeting);
        loop.remove(next);
        return true;
    }
}
