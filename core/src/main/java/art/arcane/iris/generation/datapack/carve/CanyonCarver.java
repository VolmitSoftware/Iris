package art.arcane.iris.generation.datapack.carve;

import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.noise.GameMath;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.LegacyRandom;

/** One deep crack with walls that step in and out. */
record CanyonCarver(float probability, HeightSource height, FloatSource slope, FloatSource length, FloatSource thickness, int smoothness,
                    FloatSource width, float tallness, float middleTallness, FloatSource flatness, int minY, int worldHeight) implements Carver {
    /** The game has no limit, and the packs we know go up to 7. */
    private static final float LONGEST = 100F;

    static CanyonCarver read(Json json, float probability, Heights heights) {
        Json shape = json.need("shape");
        int smoothness = shape.need("width_smoothness").asInt();
        if (smoothness < 1) {
            throw new IllegalArgumentException("width_smoothness " + smoothness + " is below 1");
        }
        return new CanyonCarver(probability, HeightSource.read(json.need("y"), heights), FloatSource.read(json.need("vertical_rotation")),
                length(shape.need("distance_factor")), FloatSource.read(shape.need("thickness")), smoothness,
                FloatSource.read(shape.need("horizontal_radius_factor")), shape.need("vertical_radius_default_factor").asFloat(),
                shape.need("vertical_radius_center_factor").asFloat(), FloatSource.read(shape.need("y_scale")), heights.minY(), heights.height());
    }

    private static FloatSource length(Json json) {
        try {
            return FloatSource.read(json, Float.NEGATIVE_INFINITY, LONGEST);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("distance_factor: " + error.getMessage(), error);
        }
    }

    @Override
    public void carve(LegacyRandom random, int chunkX, int chunkZ, CarvingMask mask) {
        double x = chunkX * 16 + random.nextInt(16);
        double y = height.next(random);
        double z = chunkZ * 16 + random.nextInt(16);
        float turn = random.nextFloat() * FULL_TURN;
        float sloped = slope.next(random);
        double flat = flatness.next(random);
        float thick = thickness.next(random);
        int steps = (int) (REACH * length.next(random));
        dig(mask, new LegacyRandom(random.nextLong()), x, y, z, thick, turn, sloped, steps, flat);
    }

    private void dig(CarvingMask mask, LegacyRandom random, double startX, double startY, double startZ, float thick, float startTurn,
                     float startSlope, int steps, double flat) {
        float[] narrowing = narrowing(random);
        CarvingMask.Leftover leftover = (partX, partY, partZ, blockY) ->
                (partX * partX + partZ * partZ) * narrowing[blockY - minY - 1] + partY * partY / 6D >= 1D;
        double x = startX;
        double y = startY;
        double z = startZ;
        float turn = startTurn;
        float sloped = startSlope;
        float turning = 0F;
        float sloping = 0F;
        for (int step = 0; step < steps; step++) {
            double radius = 1.5D + GameMath.sin(step * PI / steps) * thick;
            double radiusY = radius * flat;
            radius *= width.next(random);
            float middle = 1F - Math.abs(0.5F - (float) step / steps) * 2F;
            radiusY = (tallness + middleTallness * middle) * radiusY * (random.nextFloat() * (1F - 0.75F) + 0.75F);
            float level = GameMath.cos(sloped);
            float rise = GameMath.sin(sloped);
            x += GameMath.cos(turn) * level;
            y += rise;
            z += GameMath.sin(turn) * level;
            sloped *= 0.7F;
            sloped += sloping * 0.05F;
            turn += turning * 0.05F;
            sloping *= 0.8F;
            turning *= 0.5F;
            sloping += (random.nextFloat() - random.nextFloat()) * random.nextFloat() * 2F;
            turning += (random.nextFloat() - random.nextFloat()) * random.nextFloat() * 4F;
            if (random.nextInt(4) != 0) {
                if (!mask.isInReach(x, z, steps - step, thick)) {
                    return;
                }
                mask.carve(x, y, z, radius, radiusY, leftover);
            }
        }
    }

    private float[] narrowing(LegacyRandom random) {
        float[] factors = new float[worldHeight];
        float factor = 1F;
        for (int i = 0; i < worldHeight; i++) {
            if (i == 0 || random.nextInt(smoothness) == 0) {
                factor = 1F + random.nextFloat() * random.nextFloat();
            }
            factors[i] = factor * factor;
        }
        return factors;
    }
}
