package art.arcane.iris.probe.cave.view;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

/** Draws first-person views, a vertical section and a floor plan of a scene. */
final class CavePainter {
    static final int WIDTH = 1280;
    static final int HEIGHT = 720;
    private static final double FIELD_OF_VIEW = 72D;
    private static final int SAMPLES = 3;
    private static final double REACH = 400D;
    private static final int SCALE = 8;
    private static final int MARGIN = 48;
    private static final int HEADER = 26;
    private static final int TALLEST_SECTION = 112;
    private static final int SECTION_AIR = 8;
    private static final int SECTION_REACH = 24;
    private static final CaveTracer.Lighting DRAWING = new CaveTracer.Lighting(new float[]{0.75F, 0.75F, 0.75F}, 1.6F, List.of(), 0D);
    private static final float[] LAMPLIGHT = {1F, 0.89F, 0.74F};
    private static final float[] GLOOM = {0.042F, 0.047F, 0.057F};
    private static final double DRAWING_EXPOSURE = 1.5D;
    private static final double DRAWING_DEPTH = 30D;
    private static final Color PAPER = new Color(16, 17, 20);
    private static final Color INK = new Color(214, 216, 220);
    private static final Color MARK = new Color(255, 196, 64);

    private final CaveScene scene;
    private final IntPredicate target;
    private final String title;

    CavePainter(CaveScene scene, IntPredicate target, String title) {
        this.scene = scene;
        this.target = target;
        this.title = title;
    }

    BufferedImage view(CaveVantage.View view, int number) {
        Picture picture = new Picture(WIDTH, HEIGHT);
        double[] forward = view.forward();
        double turn = Math.toRadians(view.yaw());
        double[] right = {-Math.cos(turn), 0D, -Math.sin(turn)};
        double[] up = {right[1] * forward[2] - right[2] * forward[1], right[2] * forward[0] - right[0] * forward[2],
                right[0] * forward[1] - right[1] * forward[0]};
        CaveTracer.Lighting lighting = new CaveTracer.Lighting(GLOOM, 1.5F, List.of(
                new CaveTracer.Lamp(view.x() + right[0] * 0.32D, view.y() + 0.3D, view.z() + right[2] * 0.32D, 0.75F,
                        Math.clamp(view.reach() * 0.4D, 5D, 16D), 0.1D, LAMPLIGHT),
                hung(view, forward)), 110D);
        double half = Math.tan(Math.toRadians(FIELD_OF_VIEW / 2D));
        IntStream.range(0, HEIGHT).parallel().forEach((int row) -> {
            CaveTracer tracer = new CaveTracer(scene, lighting);
            for (int column = 0; column < WIDTH; column++) {
                for (int sample = 0; sample < SAMPLES * SAMPLES; sample++) {
                    double across = (2D * (column + (sample % SAMPLES + 0.5D) / SAMPLES) / WIDTH - 1D) * half * WIDTH / HEIGHT;
                    double along = (1D - 2D * (row + (sample / SAMPLES + 0.5D) / SAMPLES) / HEIGHT) * half;
                    double dx = forward[0] + right[0] * across + up[0] * along;
                    double dy = forward[1] + right[1] * across + up[1] * along;
                    double dz = forward[2] + right[2] * across + up[2] * along;
                    double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    double angle = sample * 2.399963D;
                    double radius = Math.sqrt((sample + 0.5D) / (SAMPLES * SAMPLES));
                    tracer.swayX = Math.cos(angle) * radius;
                    tracer.swayY = (sample * 5 % (SAMPLES * SAMPLES)) / (double) (SAMPLES * SAMPLES) - 0.5D;
                    tracer.swayZ = Math.sin(angle) * radius;
                    tracer.trace(view.x(), view.y(), view.z(), dx / length, dy / length, dz / length, REACH);
                    picture.add(column, row, tracer.colour, 1F / (SAMPLES * SAMPLES));
                }
            }
        });
        BufferedImage image = picture.develop(picture.exposure(0.4D, 14D));
        Graphics2D graphics = graphics(image);
        String caption = "%s   view %d   %s   facing %s   sight %.0f blocks".formatted(title, number, place(view.x(), view.y() - CaveVantage.EYE, view.z()),
                compass(view.yaw()), view.reach());
        graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        int wide = graphics.getFontMetrics().stringWidth(caption);
        graphics.setColor(new Color(0, 0, 0, 150));
        graphics.fillRect(0, HEIGHT - 24, wide + 20, 24);
        graphics.setColor(INK);
        graphics.drawString(caption, 10, HEIGHT - 8);
        graphics.dispose();
        return image;
    }

    /** A second lamp in the most open spot ahead, halfway up, so that the far walls have shape. */
    private CaveTracer.Lamp hung(CaveVantage.View view, double[] forward) {
        double[] best = {view.x(), view.y(), view.z()};
        int widest = -1;
        for (double ahead = 4D; ahead < Math.max(5D, view.reach() * 0.7D); ahead += 1D) {
            int x = (int) Math.floor(view.x() + forward[0] * ahead);
            int y = (int) Math.floor(view.y() + forward[1] * ahead);
            int z = (int) Math.floor(view.z() + forward[2] * ahead);
            if (scene.wall(x, y, z)) {
                break;
            }
            int floor = y;
            int ceiling = y;
            while (!scene.wall(x, floor - 1, z)) {
                floor--;
            }
            while (!scene.wall(x, ceiling + 1, z)) {
                ceiling++;
            }
            int middle = floor + (ceiling - floor) * 3 / 5;
            int room = 0;
            for (int[] step : CaveScene.STEPS) {
                int free = 0;
                while (free < 16 && !scene.wall(x + step[0] * (free + 1), middle + step[1] * (free + 1), z + step[2] * (free + 1))) {
                    free++;
                }
                room += Math.min(free, 10);
            }
            if (room > widest) {
                widest = room;
                best = new double[]{x + 0.5D, middle + 0.5D, z + 0.5D};
            }
        }
        return new CaveTracer.Lamp(best[0], best[1], best[2], 0.8F, Math.clamp(view.reach() * 0.55D, 6D, 22D), 0.5D, LAMPLIGHT);
    }

    private String place(double x, double y, double z) {
        return "x %d y %d z %d".formatted((int) Math.floor(x) + scene.volume.originX(), (int) Math.floor(y + 0.01D) + scene.volume.minY(),
                (int) Math.floor(z) + scene.volume.originZ());
    }

    private static String compass(double yaw) {
        String[] names = {"south", "south-west", "west", "north-west", "north", "north-east", "east", "south-east"};
        return names[(int) Math.floorMod(Math.round(yaw / 45D), 8L)];
    }

    /** A cut along the way a view looks, facing the side with more of the cave. */
    BufferedImage section(CaveVantage.View view) {
        double[] forward = view.forward();
        boolean alongZ = Math.abs(forward[0]) >= Math.abs(forward[2]);
        boolean positive = ahead(view, alongZ, 1) >= ahead(view, alongZ, -1);
        int plane = (int) Math.floor(alongZ ? view.z() : view.x());
        int[] rows = extent(alongZ, plane, (int) view.y());
        int tall = rows[1] - rows[0];
        int wide = scene.width;
        // The right hand of someone looking into the picture.
        int across = alongZ == positive ? -1 : 1;
        double depth = positive ? 1D : -1D;
        Picture picture = new Picture(wide * SCALE, tall * SCALE);
        IntStream.range(0, tall * SCALE).parallel().forEach((int row) -> {
            CaveTracer tracer = new CaveTracer(scene, DRAWING);
            double y = rows[1] - (row + 0.5D) / SCALE;
            for (int column = 0; column < wide * SCALE; column++) {
                double along = (column + 0.5D) / SCALE;
                double side = across > 0 ? along : wide - along;
                double into = plane + (positive ? 1.0E-4D : 1D - 1.0E-4D);
                double x = alongZ ? side : into;
                double z = alongZ ? into : side;
                paint(picture, tracer, column, row, x, y, z, alongZ ? 0D : depth, 0D, alongZ ? depth : 0D);
            }
        });
        BufferedImage image = picture.develop(DRAWING_EXPOSURE);
        BufferedImage sheet = sheet(image, "%s   section at %s %d, looking %s".formatted(title, alongZ ? "z" : "x",
                plane + (alongZ ? scene.volume.originZ() : scene.volume.originX()), alongZ ? positive ? "south" : "north" : positive ? "east" : "west"));
        Graphics2D graphics = graphics(sheet);
        graphics.setColor(INK);
        for (int y = rows[0]; y < rows[1]; y++) {
            if (Math.floorMod(y + scene.volume.minY(), 16) == 0) {
                int at = HEADER + (rows[1] - y) * SCALE;
                tick(graphics, "" + (y + scene.volume.minY()), at, 0, true);
            }
        }
        int origin = alongZ ? scene.volume.originX() : scene.volume.originZ();
        for (int block = 0; block < wide; block += 16) {
            int at = MARGIN + (across > 0 ? block : wide - block) * SCALE;
            tick(graphics, "" + (block + origin), at, HEADER + tall * SCALE, false);
        }
        double stand = alongZ ? view.x() : view.z();
        mark(graphics, MARGIN + (across > 0 ? stand : wide - stand) * SCALE, HEADER + (rows[1] - view.y()) * SCALE, "1");
        graphics.dispose();
        return sheet;
    }

    /** Cells of the target within a room's width on one side of the plane. */
    private int ahead(CaveVantage.View view, boolean alongZ, int side) {
        int cells = 0;
        for (int into = 1; into <= SECTION_REACH; into++) {
            for (int along = -SECTION_REACH; along <= SECTION_REACH; along++) {
                for (int rise = -SECTION_REACH; rise <= SECTION_REACH; rise++) {
                    int x = (int) view.x() + (alongZ ? along : into * side);
                    int y = (int) view.y() + rise;
                    int z = (int) view.z() + (alongZ ? into * side : along);
                    cells += scene.volume.inside(x, y, z) && target.test(scene.volume.index(x, y, z)) ? 1 : 0;
                }
            }
        }
        return cells;
    }

    /** The slice at the eye of the first view, seen from above with north up. */
    BufferedImage plan(List<CaveVantage.View> views) {
        int wide = scene.width;
        double eye = views.getFirst().y();
        Picture picture = new Picture(wide * SCALE, wide * SCALE);
        IntStream.range(0, wide * SCALE).parallel().forEach((int row) -> {
            CaveTracer tracer = new CaveTracer(scene, DRAWING);
            for (int column = 0; column < wide * SCALE; column++) {
                paint(picture, tracer, column, row, (column + 0.5D) / SCALE, eye, (row + 0.5D) / SCALE, 0D, -1D, 0D);
            }
        });
        BufferedImage sheet = sheet(picture.develop(DRAWING_EXPOSURE),
                "%s   floor plan at y %d, north up".formatted(title, (int) Math.floor(eye) + scene.volume.minY()));
        Graphics2D graphics = graphics(sheet);
        graphics.setColor(INK);
        for (int block = 0; block < wide; block += 16) {
            tick(graphics, "" + (block + scene.volume.originZ()), HEADER + block * SCALE, 0, true);
            tick(graphics, "" + (block + scene.volume.originX()), MARGIN + block * SCALE, HEADER + wide * SCALE, false);
        }
        for (int number = views.size(); number >= 1; number--) {
            CaveVantage.View view = views.get(number - 1);
            double x = MARGIN + view.x() * SCALE;
            double y = HEADER + view.z() * SCALE;
            double[] forward = view.forward();
            graphics.setColor(MARK);
            graphics.setStroke(new BasicStroke(2F));
            graphics.drawLine((int) x, (int) y, (int) (x + forward[0] * 5D * SCALE), (int) (y + forward[2] * 5D * SCALE));
            int above = (int) Math.round(view.y() - eye);
            mark(graphics, x, y, above == 0 ? "" + number : "%d (%+d)".formatted(number, above));
        }
        graphics.dispose();
        return sheet;
    }

    private void paint(Picture picture, CaveTracer tracer, int column, int row, double x, double y, double z, double dx, double dy, double dz) {
        int blockX = Math.clamp((int) Math.floor(x), 0, scene.width - 1);
        int blockY = Math.clamp((int) Math.floor(y), 0, scene.height - 1);
        int blockZ = Math.clamp((int) Math.floor(z), 0, scene.width - 1);
        if (scene.opaque(scene.volume.index(blockX, blockY, blockZ))) {
            int face = dy != 0D ? 1 : dz != 0D ? dz > 0D ? 2 : 3 : dx > 0D ? 4 : 5;
            tracer.cut(blockX, blockY, blockZ, face, new double[]{x, y, z});
            picture.add(column, row, tracer.colour, 0.16F);
            return;
        }
        double distance = tracer.trace(x, y, z, dx, dy, dz, REACH);
        picture.add(column, row, tracer.colour, (float) (0.12D + 0.88D * Math.exp(-distance / DRAWING_DEPTH)));
    }

    /** Rows around the target cave cut by the plane, or a slab around the view when that is too tall. */
    private int[] extent(boolean alongZ, int plane, int eye) {
        int lowest = eye;
        int highest = eye;
        for (int y = 0; y < scene.height; y++) {
            for (int side = 0; side < scene.width; side++) {
                if (target.test(alongZ ? scene.volume.index(side, y, plane) : scene.volume.index(plane, y, side))) {
                    lowest = Math.min(lowest, y);
                    highest = Math.max(highest, y);
                }
            }
        }
        lowest = Math.max(lowest - SECTION_AIR, eye - TALLEST_SECTION / 2);
        highest = Math.min(highest + SECTION_AIR, eye + TALLEST_SECTION / 2);
        return new int[]{Math.max(0, lowest), Math.min(scene.height, highest)};
    }

    private static BufferedImage sheet(BufferedImage image, String heading) {
        BufferedImage sheet = new BufferedImage(image.getWidth() + MARGIN + 8, image.getHeight() + HEADER * 2, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = graphics(sheet);
        graphics.setColor(PAPER);
        graphics.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        graphics.drawImage(image, MARGIN, HEADER, null);
        graphics.setColor(INK);
        graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        graphics.drawString(heading, MARGIN, 18);
        graphics.dispose();
        return sheet;
    }

    private static Graphics2D graphics(BufferedImage image) {
        Graphics2D graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        return graphics;
    }

    private static void tick(Graphics2D graphics, String text, int at, int bottom, boolean vertical) {
        FontMetrics metrics = graphics.getFontMetrics();
        if (vertical) {
            graphics.drawLine(MARGIN - 6, at, MARGIN - 1, at);
            graphics.drawString(text, MARGIN - 9 - metrics.stringWidth(text), at + 4);
        } else {
            graphics.drawLine(at, bottom, at, bottom + 5);
            graphics.drawString(text, at - metrics.stringWidth(text) / 2, bottom + 18);
        }
    }

    private static void mark(Graphics2D graphics, double x, double y, String text) {
        graphics.setColor(MARK);
        graphics.fillOval((int) x - 5, (int) y - 5, 10, 10);
        graphics.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 15));
        graphics.setColor(Color.BLACK);
        graphics.drawString(text, (int) x + 9, (int) y - 5);
        graphics.setColor(MARK);
        graphics.drawString(text, (int) x + 8, (int) y - 6);
    }
}
