package art.arcane.iris.generation.datapack.carve;

import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.noise.GameMath;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.LegacyRandom;

/** Winding tunnels that part, some of them from a room. */
record CaveCarver(float probability, HeightSource height, IntSource count, FloatSource thickness, boolean sometimesWide, FloatSource roomFlatness,
                  FloatSource width, FloatSource tallness, FloatSource startTallness, FloatSource floor) implements Carver {
    private static final float UNLIMITED = Float.POSITIVE_INFINITY;
    /** The game has no limit, and the packs we know go up to 14. */
    private static final int MOST_CAVES = 1000;

    static CaveCarver read(Json json, float probability, Heights heights) {
        IntSource count = IntSource.read(json.need("count"));
        if (count.min() < 0 || count.max() > MOST_CAVES) {
            throw new IllegalArgumentException("count from " + count.min() + " to " + count.max() + " is outside [0, " + MOST_CAVES + "]");
        }
        return new CaveCarver(probability, HeightSource.read(json.need("y"), heights), count,
                FloatSource.read(json.need("thickness"), 0F, UNLIMITED),
                json.has("weird_thickness_bias") && json.get("weird_thickness_bias").asBoolean(),
                FloatSource.read(json.need("room_vertical_radius_multiplier")), FloatSource.read(json.need("horizontal_radius_multiplier")),
                FloatSource.read(json.need("vertical_radius_multiplier")), json.has("start_vertical_radius_multiplier")
                ? FloatSource.read(json.get("start_vertical_radius_multiplier")) : new FloatSource.Constant(1F),
                FloatSource.read(json.need("floor_level"), -1F, 1F));
    }

    /** What all tunnels of one cave have in common. */
    private record Cave(CarvingMask mask, double width, double tallness, CarvingMask.Leftover leftover) {
    }

    @Override
    public void carve(LegacyRandom random, int chunkX, int chunkZ, CarvingMask mask) {
        int caves = count.next(random);
        for (int i = 0; i < caves; i++) {
            double x = chunkX * 16 + random.nextInt(16);
            double y = height.next(random);
            double z = chunkZ * 16 + random.nextInt(16);
            double caveWidth = width.next(random);
            double caveTallness = tallness.next(random);
            double firstTallness = startTallness.next(random);
            double level = floor.next(random);
            Cave cave = new Cave(mask, caveWidth, caveTallness, (partX, partY, partZ, blockY) ->
                    partY <= level || partX * partX + partY * partY + partZ * partZ >= 1D);
            int tunnels = 1;
            if (random.nextInt(4) == 0) {
                double flatness = roomFlatness.next(random);
                double radius = 1.5D + GameMath.sin(PI / 2F) * (1F + random.nextFloat() * 6F);
                mask.carve(x + 1D, y, z, radius, radius * flatness, cave.leftover);
                tunnels += random.nextInt(4);
            }
            for (int j = 0; j < tunnels; j++) {
                float turn = random.nextFloat() * FULL_TURN;
                float slope = (random.nextFloat() - 0.5F) / 4F;
                float wide = thickness.next(random);
                if (sometimesWide && random.nextInt(10) == 0) {
                    wide *= random.nextFloat() * random.nextFloat() * 3F + 1F;
                }
                int length = REACH - random.nextInt(REACH / 4);
                tunnel(cave, random.nextLong(), x, y, z, wide, turn, slope, 0, length, firstTallness);
            }
        }
    }

    private static void tunnel(Cave cave, long seed, double startX, double startY, double startZ, float thickness, float startTurn, float startSlope,
                               int start, int length, double flatness) {
        LegacyRandom random = new LegacyRandom(seed);
        int fork = random.nextInt(length / 2) + length / 4;
        boolean steep = random.nextInt(6) == 0;
        double x = startX;
        double y = startY;
        double z = startZ;
        float turn = startTurn;
        float slope = startSlope;
        float turning = 0F;
        float sloping = 0F;
        for (int step = start; step < length; step++) {
            double radius = 1.5D + GameMath.sin(PI * step / length) * thickness;
            double radiusY = radius * flatness;
            float level = GameMath.cos(slope);
            x += GameMath.cos(turn) * level;
            y += GameMath.sin(slope);
            z += GameMath.sin(turn) * level;
            slope *= steep ? 0.92F : 0.7F;
            slope += sloping * 0.1F;
            turn += turning * 0.1F;
            sloping *= 0.9F;
            turning *= 0.75F;
            sloping += (random.nextFloat() - random.nextFloat()) * random.nextFloat() * 2F;
            turning += (random.nextFloat() - random.nextFloat()) * random.nextFloat() * 4F;
            if (step == fork && thickness > 1F) {
                tunnel(cave, random.nextLong(), x, y, z, random.nextFloat() * 0.5F + 0.5F, turn - PI / 2F, slope / 3F, step, length, 1D);
                tunnel(cave, random.nextLong(), x, y, z, random.nextFloat() * 0.5F + 0.5F, turn + PI / 2F, slope / 3F, step, length, 1D);
                return;
            }
            if (random.nextInt(4) != 0) {
                if (!cave.mask.isInReach(x, z, length - step, thickness)) {
                    return;
                }
                cave.mask.carve(x, y, z, radius * cave.width, radiusY * cave.tallness, cave.leftover);
            }
        }
    }
}
