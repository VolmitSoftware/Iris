package art.arcane.iris.probe;

import art.arcane.iris.generation.land.LandPlan;
import art.arcane.iris.probe.LandWorld.Area;
import art.arcane.iris.probe.LandWorld.Column;
import art.arcane.iris.studio.map.SheetRenderer;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.ModdedBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Draws chunks of a {@link LandWorld}. Red dots are the columns of the land right at the border. */
final class LandWorldPictures {
    private static final int HEADER = 22;
    private static final int SCALE = 4;
    private static final int PROFILE_SCALE = 5;
    private static final int SKY = 0xCFE3F5;
    private static final int BORDER = 0xE0202A;
    private static final int IRIS = 0x2F6FDE;
    private static final int[] LANDS = {0xE8902A, 0xB03070, 0x8060C0};
    private static final int CONTOUR = 5;

    private final LandWorld world;
    private final Path folder;
    private SheetRenderer renderer;

    LandWorldPictures(LandWorld world, Path folder) {
        this.world = world;
        this.folder = folder;
    }

    /** From above: the blocks on the left, the bare ground with lines every {@value #CONTOUR} blocks on the right. */
    void above(String name, Area area) throws IOException {
        int width = area.width() * SCALE;
        BufferedImage picture = new BufferedImage(2 * width + SCALE, width + HEADER, BufferedImage.TYPE_INT_RGB);
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int column = 0; column < area.width() * area.width(); column++) {
            int ground = world.bare(area.minX() + column / area.width(), area.minZ() + column % area.width()).ground();
            low = Math.min(low, ground);
            high = Math.max(high, ground);
        }
        for (int x = 0; x < area.width(); x++) {
            for (int z = 0; z < area.width(); z++) {
                int blockX = area.minX() + x;
                int blockZ = area.minZ() + z;
                fill(picture, x * SCALE, HEADER + z * SCALE, SCALE, seen(blockX, blockZ));
                fill(picture, width + SCALE + x * SCALE, HEADER + z * SCALE, SCALE, ground(blockX, blockZ, low, high));
                if (isBorder(blockX, blockZ)) {
                    fill(picture, x * SCALE + 1, HEADER + z * SCALE + 1, SCALE - 2, BORDER);
                    fill(picture, width + SCALE + x * SCALE + 1, HEADER + z * SCALE + 1, SCALE - 2, BORDER);
                }
            }
        }
        write(name + "-above", picture, "%s from above, seed %d, blocks %d %d to %d %d, ground %d to %d".formatted(
                name, world.seed(), area.minX(), area.minZ(), area.minX() + area.width() - 1, area.minZ() + area.width() - 1, low, high));
    }

    /** Columns of the land beside Iris. */
    private boolean isBorder(int blockX, int blockZ) {
        return world.isLand(blockX, blockZ) && !(world.isLand(blockX + 1, blockZ) && world.isLand(blockX - 1, blockZ)
                && world.isLand(blockX, blockZ + 1) && world.isLand(blockX, blockZ - 1));
    }

    private int seen(int blockX, int blockZ) {
        int y = top(blockX, blockZ);
        BlockState state = world.block(blockX, y, blockZ);
        int color = state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
        if (!state.getFluidState().isEmpty()) {
            int depth = y - world.bare(blockX, blockZ).ground();
            return shade(color, Math.max(0.45D, 1D - depth * 0.03D));
        }
        int slope = y - top(blockX, blockZ - 1) + y - top(blockX - 1, blockZ);
        return shade(color, Math.clamp(0.86D + slope * 0.09D, 0.5D, 1.15D));
    }

    private int ground(int blockX, int blockZ, int low, int high) {
        Column column = world.bare(blockX, blockZ);
        double height = (column.ground() - low) / (double) Math.max(1, high - low);
        boolean isLine = Math.floorDiv(column.ground(), CONTOUR) != Math.floorDiv(world.bare(blockX + 1, blockZ).ground(), CONTOUR)
                || Math.floorDiv(column.ground(), CONTOUR) != Math.floorDiv(world.bare(blockX, blockZ + 1).ground(), CONTOUR);
        int grey = (int) (70 + 170 * height);
        int color = column.isWet() ? grey / 2 << 16 | grey * 3 / 4 << 8 | Math.min(255, grey + 60) : grey << 16 | grey << 8 | grey;
        return isLine ? shade(color, 0.62D) : color;
    }

    /** The highest block that has a color. */
    private int top(int blockX, int blockZ) {
        int y = world.bottom() + world.height() - 1;
        while (y > world.bottom() && world.block(blockX, y, blockZ).getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col == 0) {
            y--;
        }
        return y;
    }

    /**
     * A cut from west to east or from north to south through the middle of the area. The strip on top is blue for Iris and
     * orange for the land.
     */
    void profile(String name, Area area, boolean isAlongX, int across) throws IOException {
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int along = 0; along < area.width(); along++) {
            int blockX = isAlongX ? area.minX() + along : across;
            int blockZ = isAlongX ? across : area.minZ() + along;
            low = Math.min(low, world.bare(blockX, blockZ).ground());
            high = Math.max(high, top(blockX, blockZ));
        }
        low = Math.max(low - 30, world.bottom());
        high += 6;
        BufferedImage picture = new BufferedImage(area.width() * PROFILE_SCALE, (high - low + 1) * PROFILE_SCALE + HEADER, BufferedImage.TYPE_INT_RGB);
        for (int along = 0; along < area.width(); along++) {
            int blockX = isAlongX ? area.minX() + along : across;
            int blockZ = isAlongX ? across : area.minZ() + along;
            for (int y = low; y <= high; y++) {
                int color = world.block(blockX, y, blockZ).getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
                int shown = color != 0 ? shade(color, (along + y) % 2 == 0 ? 0.94D : 1D) : y > world.bare(blockX, blockZ).ground() ? SKY : 0x2B2B33;
                fill(picture, along * PROFILE_SCALE, HEADER + (high - y) * PROFILE_SCALE, PROFILE_SCALE,
                        y == high ? owner(blockX, blockZ) : shown);
            }
        }
        write(name + (isAlongX ? "-cut-x" : "-cut-z"), picture, "%s, a cut along %s from %d %d, seed %d, Y %d to %d".formatted(name, isAlongX ? "X" : "Z",
                isAlongX ? area.minX() : across, isAlongX ? across : area.minZ(), world.seed(), low, high));
    }

    /** From one side, with the textures of the game. */
    void beside(String name, Area area, double yaw) throws IOException {
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int column = 0; column < area.width() * area.width(); column++) {
            int blockX = area.minX() + column / area.width();
            int blockZ = area.minZ() + column % area.width();
            low = Math.min(low, world.bare(blockX, blockZ).ground());
            high = Math.max(high, top(blockX, blockZ));
        }
        low = Math.max(low - 4, world.bottom());
        Map<IrisBlockVector, NativeBlockState> blocks = new HashMap<>();
        for (int x = 0; x < area.width(); x++) {
            for (int z = 0; z < area.width(); z++) {
                for (int y = low; y <= high; y++) {
                    BlockState state = world.block(area.minX() + x, y, area.minZ() + z);
                    if (!state.isAir() && isOpen(area, x, y, z, low, high)) {
                        blocks.put(new IrisBlockVector(x, y - low, z), ModdedBlockState.of(state, null));
                    }
                }
            }
        }
        if (renderer == null) {
            renderer = new SheetRenderer("26.4.1", folder.resolve("assets"));
        }
        BufferedImage picture = renderer.draw(List.of(new SheetRenderer.Cell("%s, seed %d, blocks %d %d to %d %d, from Y %d".formatted(name, world.seed(),
                area.minX(), area.minZ(), area.minX() + area.width() - 1, area.minZ() + area.width() - 1, low), blocks)), 1, 1200, yaw, 32D);
        save(name + "-beside", picture);
    }

    private boolean isOpen(Area area, int x, int y, int z, int low, int high) {
        if (x == 0 || z == 0 || y == high || x == area.width() - 1 || z == area.width() - 1) {
            return true;
        }
        int blockX = area.minX() + x;
        int blockZ = area.minZ() + z;
        return !world.block(blockX - 1, y, blockZ).canOcclude() || !world.block(blockX + 1, y, blockZ).canOcclude()
                || !world.block(blockX, y, blockZ - 1).canOcclude() || !world.block(blockX, y, blockZ + 1).canOcclude()
                || !world.block(blockX, y + 1, blockZ).canOcclude() || y > low && !world.block(blockX, y - 1, blockZ).canOcclude();
    }

    /** Which columns are land around the middle of the world, one pixel for {@code step} blocks. */
    private int owner(int blockX, int blockZ) {
        int owner = world.owner(blockX, blockZ);
        return owner == LandPlan.IRIS ? IRIS : LANDS[owner % LANDS.length];
    }

    void plan(int size, int step, List<Area> marked) throws IOException {
        BufferedImage picture = new BufferedImage(size, size + HEADER, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                picture.setRGB(x, z + HEADER, owner((x - size / 2) * step, (z - size / 2) * step));
            }
        }
        Graphics2D graphics = picture.createGraphics();
        graphics.setColor(Color.WHITE);
        for (Area area : marked) {
            graphics.drawRect(area.minX() / step + size / 2, area.minZ() / step + size / 2 + HEADER, area.width() / step, area.width() / step);
        }
        graphics.dispose();
        write("plan", picture, "Iris blue, lands orange and red, seed %d, %d blocks a pixel, the middle is 0 0".formatted(world.seed(), step));
    }

    private static void fill(BufferedImage picture, int fromX, int fromY, int size, int color) {
        for (int x = fromX; x < fromX + size; x++) {
            for (int y = fromY; y < fromY + size; y++) {
                picture.setRGB(x, y, color);
            }
        }
    }

    private static int shade(int color, double factor) {
        int red = (int) Math.min(255D, (color >> 16 & 255) * factor);
        int green = (int) Math.min(255D, (color >> 8 & 255) * factor);
        int blue = (int) Math.min(255D, (color & 255) * factor);
        return red << 16 | green << 8 | blue;
    }

    private void write(String name, BufferedImage picture, String label) throws IOException {
        Graphics2D graphics = picture.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        graphics.setColor(Color.WHITE);
        graphics.drawString(label, 6, 15);
        graphics.dispose();
        save(name, picture);
    }

    private void save(String name, BufferedImage picture) throws IOException {
        Files.createDirectories(folder);
        Path file = folder.resolve(name + ".png");
        ImageIO.write(picture, "png", file.toFile());
        System.out.println("picture " + file);
    }
}
