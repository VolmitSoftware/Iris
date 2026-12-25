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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.structure.layout.FittedPiece.Footing;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;

/** One attempt at an assembly: a start, and pieces that go on from the doors of those that stand already. */
final class AssemblyGrowth {
    /** How many doors are tried for every piece. */
    private static final int DOOR_TRIES = 24;
    private static final int STRAY = 16;
    /** Attempts that change nothing but the draw, before the ones that also start deeper. */
    private static final int SHALLOW = 3;

    private final AssemblySetting set;
    private final AssemblyLand land;
    private final JoinDraw draw;
    private final RNG rng;
    private final int attempt;
    private final JoinLog log;
    private final List<FittedPiece> pieces = new ArrayList<>();
    private final List<FittedPiece> caps = new ArrayList<>();
    private final StandingPieces standing = new StandingPieces();
    private final List<OpenDoor> open = new ArrayList<>();
    /** Doors nothing went on from yet. They are tried again once more pieces stand. */
    private final List<OpenDoor> waiting = new ArrayList<>();

    AssemblyGrowth(AssemblySetting set, AssemblyLand land, int attempt, long seed, JoinLog log) {
        this.set = set;
        this.land = land;
        this.draw = new JoinDraw(set.layout.getPieces(), set.context.pieces());
        this.rng = DungeonSetting.random(seed);
        this.attempt = attempt;
        this.log = log;
    }

    /** The pieces in the order they were joined, the start first. */
    List<FittedPiece> pieces() {
        return pieces;
    }

    /** What closes doors nothing goes on from. */
    List<FittedPiece> caps() {
        return caps;
    }

    /** Whether it has as many pieces as the layout asks for, and enough of each. */
    boolean isComplete() {
        return pieces.size() >= set.least && draw.missing() == 0;
    }

    /** Puts down the start; tells what keeps it from standing, or null. */
    JoinRefusal start(JoinDraw starts) {
        JoinDraw.Shape shape = starts.any(rng);
        BlockFace front = DungeonFloor.SIDES[rng.nextInt(DungeonFloor.SIDES.length)];
        int stray = attempt == 0 ? 0 : Math.min(STRAY, set.context.radius() / 4);
        int x = set.context.x() + rng.nextInt(2 * stray + 1) - stray;
        int z = set.context.z() + rng.nextInt(2 * stray + 1) - stray;
        LayoutBounds plot = shape.option().size().footprint(x, z, front);
        FittedPiece start = shape.option().entry().isFollowGround() ? FittedPiece.following(shape.option(), shape.doors(), x, z, front, land::followed)
                : new FittedPiece(shape.option(), shape.doors(), x, lowestLayer(shape, plot, x, z), z, front);
        JoinRefusal refusal = land.refuses(start, 0, null, null, standing);
        if (refusal != null) {
            log.refuse(shape.option().key(), null, start, refusal);
            return refusal;
        }
        if (start.footing() == Footing.GROUND || start.footing() == Footing.FREE && !set.context.fixedHeight()) {
            start.enter(shape.doors());
        }
        log.place(start, null);
        add(start);
        return null;
    }

    private int lowestLayer(JoinDraw.Shape shape, LayoutBounds plot, int x, int z) {
        int sink = shape.option().entry().getSink();
        if (!set.isOnSurface(shape.option().entry())) {
            return buried(shape, plot);
        }
        if (set.layout.isLevelLand()) {
            return new LayoutDraft(set.context).level(plot) + 1 - sink;
        }
        LayoutTerrain terrain = set.context.terrain();
        return (set.context.fixedHeight() ? set.context.y() : Math.max(terrain.ground(x, z), terrain.waterSurface(x, z))) + 1 - sink;
    }

    /** The lowest layer of a start under the ground. */
    private int buried(JoinDraw.Shape shape, LayoutBounds plot) {
        int door = shape.doors().stream().filter(listed -> !listed.isFlat()).mapToInt(PieceDoor::y).min().orElse(1);
        int floor = (set.context.fixedHeight() ? set.context.y() : set.context.terrain().ground(set.context.x(), set.context.z()) - set.depth) + 1 - door;
        int highest = land.lowestGround(plot) - set.cover - shape.option().size().height() + 1;
        return Math.max(land.lowest(), Math.min(floor, highest) - 2 * Math.max(0, attempt - SHALLOW));
    }

    /** Goes on from the open doors until enough pieces stand or none fits any more. */
    void grow() {
        int grown = 0;
        for (int tries = DOOR_TRIES * set.count; tries > 0 && pieces.size() < set.count; tries--) {
            if (open.isEmpty()) {
                if (grown == pieces.size() || waiting.isEmpty()) {
                    return;
                }
                grown = pieces.size();
                open.addAll(waiting);
                waiting.clear();
            }
            // The root makes doors that were added later more likely, so that ways lead on.
            OpenDoor at = open.get((int) (open.size() * Math.sqrt(rng.nextDouble())));
            JoinDraw.Joined joined = join(at);
            if (joined == null) {
                open.remove(at);
                waiting.add(at);
            } else {
                log.place(joined.piece(), at.piece.doors().get(at.door));
                settle(at.piece, at.door, joined);
                add(joined.piece());
            }
        }
    }

    private JoinDraw.Joined join(OpenDoor at) {
        JoinDraw.Exit exit = exit(at.piece, at.door);
        JoinDraw.Rule fits = (piece, through) -> land.refuses(piece, through, at.piece, exit.door(), standing);
        int left = set.count - pieces.size();
        double zone = pieces.size() / (set.count - 1D);
        boolean required = left <= draw.missing();
        if (open.size() == 1 && left > 1) {
            JoinDraw.Joined further = draw.join(rng, zone, required, exit, (piece, through) -> piece.leadsOn(through) ? fits.refuses(piece, through) : JoinRefusal.LAST_DOOR, log);
            if (further != null) {
                return further;
            }
        }
        return draw.join(rng, zone, required, exit, fits, log);
    }

    private JoinDraw.Exit exit(FittedPiece piece, int door) {
        return new JoinDraw.Exit(piece.doors().get(door), piece.box(), piece.front(), land::followed);
    }

    /** Marks the two doors a piece was joined by. */
    private static void settle(FittedPiece from, int exit, JoinDraw.Joined joined) {
        from.use(exit);
        joined.piece().use(joined.through());
        if (from.footing() == Footing.BURIED && joined.piece().footing() == Footing.GROUND && from.doors().get(exit).side() == BlockFace.UP) {
            from.cover(joined.piece());
        }
    }

    /** Puts a piece down and joins its doors to all that lie against them. */
    private void add(FittedPiece piece) {
        for (int door = 0; door < piece.doors().size(); door++) {
            connect(piece, door);
            if (!piece.isUsed(door) && piece.doors().get(door).leadsOn()) {
                open.add(new OpenDoor(piece, door));
            }
        }
        pieces.add(piece);
        standing.add(piece);
        open.removeIf(at -> at.piece.isUsed(at.door));
        waiting.removeIf(at -> at.piece.isUsed(at.door));
    }

    private void connect(FittedPiece piece, int door) {
        for (FittedPiece other : piece.isUsed(door) ? List.<FittedPiece>of() : standing.near(piece.columns().grown(1))) {
            for (int index = 0; index < other.doors().size() && !piece.isUsed(door); index++) {
                if (!other.isUsed(index) && piece.meets(door, other, index)) {
                    piece.use(door);
                    other.use(index);
                }
            }
        }
    }

    /** Puts a piece behind every door nothing goes on from, as far as one fits. */
    void cap(long seed) {
        JoinDraw draw = new JoinDraw(set.layout.getCaps(), set.context.pieces());
        RNG random = DungeonSetting.random(seed);
        for (int index = 0; index < pieces.size() && !draw.isEmpty(); index++) {
            FittedPiece piece = pieces.get(index);
            for (int door = 0; door < piece.doors().size(); door++) {
                if (piece.isUsed(door) || !piece.doors().get(door).leadsOn()) {
                    continue;
                }
                JoinDraw.Exit at = exit(piece, door);
                JoinDraw.Joined cap = draw.join(random, index / Math.max(1D, pieces.size() - 1D), false, at,
                        (end, through) -> land.refuses(end, through, piece, at.door(), standing), log);
                if (cap != null) {
                    log.place(cap.piece(), at.door());
                    settle(piece, door, cap);
                    standing.add(cap.piece());
                    caps.add(cap.piece());
                }
            }
        }
    }

    private record OpenDoor(FittedPiece piece, int door) {
    }
}
