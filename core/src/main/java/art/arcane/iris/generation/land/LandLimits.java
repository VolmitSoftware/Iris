package art.arcane.iris.generation.land;

/** How far the ground of a land can move without moving its water, drying below the sea or leaving the world. */
record LandLimits(LandPlan plan, LandGrounds grounds) {
    static final int FAR = 1 << 20;

    /** How far the ground of a dry column can sink. It stays above the sea. */
    int sink(int land, int blockX, int blockZ) {
        return Math.max(grounds.heights(land, blockX, blockZ).floor(blockX, blockZ) + grounds.offset(land) - grounds.sea() - 2, 0);
    }

    /** How far a dry column can rise. Its highest block stays below the top of the world. */
    int rise(int land, int blockX, int blockZ) {
        return Math.max(grounds.top() - grounds.heights(land, blockX, blockZ).surface(blockX, blockZ) - grounds.offset(land), 0);
    }

    /** What the columns of a square can do when no neighbour moves more than one block further. */
    Room room(int land, int minX, int minZ, int size) {
        int[] sinks = new int[size * size];
        int[] rises = new int[size * size];
        for (int place = 0; place < sinks.length; place++) {
            int blockX = minX + place / size;
            int blockZ = minZ + place % size;
            boolean isFree = plan.owner(blockX, blockZ) != land
                    || grounds.heights(land, blockX, blockZ).floor(blockX, blockZ) == grounds.bottom(land);
            boolean isWet = !isFree && grounds.heights(land, blockX, blockZ).isWet(blockX, blockZ);
            sinks[place] = isFree ? FAR : isWet ? 0 : sink(land, blockX, blockZ);
            rises[place] = isFree ? FAR : isWet ? 0 : rise(land, blockX, blockZ);
        }
        hold(sinks, size);
        hold(rises, size);
        return new Room(minX, minZ, size, sinks, rises);
    }

    /** Lets no column of a square move more than one block further than its neighbour, by holding back the one that moves more. */
    static void hold(int[] moves, int size) {
        for (int place = 0; place < moves.length; place++) {
            int before = place % size == 0 ? FAR : moves[place - 1];
            int above = place < size ? FAR : moves[place - size];
            moves[place] = Math.min(moves[place], Math.min(before, above) + 1);
        }
        for (int place = moves.length - 1; place >= 0; place--) {
            int after = place % size == size - 1 ? FAR : moves[place + 1];
            int below = place >= moves.length - size ? FAR : moves[place + size];
            moves[place] = Math.min(moves[place], Math.min(after, below) + 1);
        }
    }

    record Room(int minX, int minZ, int size, int[] sinks, int[] rises) {
        int sink(int blockX, int blockZ) {
            return sinks[(blockX - minX) * size + blockZ - minZ];
        }

        int rise(int blockX, int blockZ) {
            return rises[(blockX - minX) * size + blockZ - minZ];
        }
    }
}
