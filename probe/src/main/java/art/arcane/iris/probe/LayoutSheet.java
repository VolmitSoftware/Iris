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

package art.arcane.iris.probe;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.structure.layout.GroundColumn;
import art.arcane.iris.structure.layout.GroundRun;
import art.arcane.iris.structure.layout.GroundWorks;
import art.arcane.iris.structure.layout.LayoutAttempt;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutPlacer;
import art.arcane.iris.structure.layout.LayoutPlan;
import art.arcane.iris.structure.layout.LayoutSite;
import art.arcane.iris.structure.layout.PackPieceCatalog;
import art.arcane.iris.structure.layout.PlannedPiece;
import art.arcane.iris.structure.layout.SiteDrawing;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.studio.map.SheetRenderer;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Plans and builds structures with a layout on made-up land and draws them to a PNG, one row per structure with its plans
 * under it: the ground by height, shaped columns, objects with their fronts, fences and bounds. Reads {@code -D} settings:
 * {@code sheet.pack}, {@code sheet.out}, {@code sheet.structures} (comma separated), {@code sheet.terrains}
 * ({@code flat,hills,steep,river}), {@code sheet.seed} (each column takes the next one), {@code sheet.size},
 * {@code sheet.margin} (land shown around a site), {@code sheet.yaw}, {@code sheet.pitch}, {@code sheet.registries} and
 * {@code sheet.textures}. A site that draws rooms of its own is cut open instead: its levels {@code sheet.waist} blocks over
 * the floor, seen at {@code sheet.cutPitch}, with the land over them as a small picture, and two side views.
 * {@code sheet.levels=true} draws only its levels, each from straight above. {@code sheet.rooms} and {@code sheet.corridors}
 * draw only single places, cut open and as one sees them walking in: {@code all}, or words out of their names, such as
 * {@code hall,end}. {@code sheet.columns} puts several of them in one row, and {@code sheet.digest=true} prints a number that
 * changes with any block.
 */
public final class LayoutSheet {
    private static final int VIEW_ABOVE = 2;
    private static final int WAY_IN = 12;
    private static final int TRIM_MARGIN = 16;
    private static final int GRID_CONTRAST = 90;

    private LayoutSheet() {
    }

    public static void main(String[] args) {
        try {
            run();
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
        System.exit(0);
    }

    private static void run() throws IOException {
        StubPlatform.bindGenerationStateHandlers();
        StubPlatform.errorSink(Throwable::printStackTrace);
        StubPlatform.blocks(BlockTable.read(Path.of(required("sheet.registries"))));
        File out = new File(required("sheet.out")).getAbsoluteFile();
        IrisPlatforms.bind(new StubPlatform(new File(out.getParentFile(), "platform")));
        IrisServices.register(PreservationRegistry.class, new InertPreservation());
        IrisData pack = IrisData.get(new File(required("sheet.pack")));
        SheetRenderer renderer = new SheetRenderer(System.getProperty("sheet.version", "26.3"), Path.of(required("sheet.textures")));
        String[] terrains = System.getProperty("sheet.terrains", "flat,hills,steep,river").split(",");
        long seed = Long.getLong("sheet.seed", 1L);
        int size = Integer.getInteger("sheet.size", 520);
        List<BufferedImage> rows = new ArrayList<>();
        for (String key : required("sheet.structures").split(",")) {
            IrisStructure structure = pack.load(IrisStructure.class, key.trim(), true);
            if (structure == null || structure.getLayout() == null) {
                throw new IllegalArgumentException("No structure with a layout: " + key);
            }
            List<SheetRenderer.Cell> cells = new ArrayList<>();
            List<BufferedImage> plans = new ArrayList<>();
            List<BufferedImage> cutaways = new ArrayList<>();
            for (int index = 0; index < terrains.length; index++) {
                draw(pack, structure, SheetLand.Shape.valueOf(terrains[index].trim().toUpperCase(Locale.ROOT)), seed + index, size, cells, plans, renderer, cutaways);
            }
            if (!cells.isEmpty()) {
                rows.add(renderer.draw(cells, terrains.length, size, number("sheet.yaw", 38), number("sheet.pitch", 34)));
                rows.add(beside(plans));
            }
            rows.addAll(cutaways);
        }
        ImageIO.write(stacked(rows), "png", out);
        System.out.println(out);
    }

    private static void draw(IrisData pack, IrisStructure structure, SheetLand.Shape shape, long seed, int size,
                             List<SheetRenderer.Cell> cells, List<BufferedImage> plans, SheetRenderer renderer, List<BufferedImage> cutaways) {
        SheetLand land = new SheetLand(shape, seed);
        String label = structure.getLoadKey() + " " + shape.name().toLowerCase(Locale.ROOT) + " seed " + seed;
        long started = System.nanoTime();
        LayoutAttempt attempt = LayoutSite.plan(pack, structure, new PackPieceCatalog(pack), land, 0, land.ground(0, 0), 0, false, seed, false);
        LayoutSite site = attempt.site();
        double millis = (System.nanoTime() - started) / 1e6;
        if (site == null) {
            System.out.println(label + ": " + attempt.refusal());
            LayoutBounds around = new LayoutBounds(-16, -16, 16, 16);
            cells.add(new SheetRenderer.Cell(label + ": " + attempt.refusal(), land.visible(around, 100)));
            plans.add(new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB));
            return;
        }
        long built = System.nanoTime();
        LayoutPlacer.write(pack, structure, site, land, land, seed);
        System.out.printf(Locale.ROOT, "%s: built in %.0f ms%n", label, (System.nanoTime() - built) / 1e6);
        LayoutPlan plan = site.plan();
        LayoutBounds around = plan.bounds().grown(Integer.getInteger("sheet.margin", 5));
        if (Boolean.getBoolean("sheet.digest")) {
            System.out.println(label + ": digest " + land.digest());
        }
        land.check();
        if (plan.drawing() != null && !plan.drawing().floors().isEmpty()) {
            String rooms = System.getProperty("sheet.rooms");
            String corridors = System.getProperty("sheet.corridors");
            if (rooms != null || corridors != null) {
                places(label, plan, new PlaceViews(renderer, land, size), rooms, corridors, cutaways);
            } else if (Boolean.getBoolean("sheet.levels")) {
                cutaways.add(beside(levels(label, plan, land, around, renderer, size, number("sheet.cutPitch", 90), 0)));
            } else {
                cutaways.add(cutAway(label, plan, land, around, renderer, size));
            }
            return;
        }
        land.grow(plan.ground(), around);
        System.out.printf(Locale.ROOT, "%s: %d objects, %d columns, %dx%d, y %d..%d, planned in %.0f ms%n", label, plan.pieces().size(),
                plan.ground().size(), plan.bounds().width(), plan.bounds().depth(), plan.minY(), plan.maxY(), millis);
        cells.add(new SheetRenderer.Cell(label + " " + plan.pieces().size() + " objects", land.visible(around, plan.maxY() + VIEW_ABOVE)));
        plans.add(plan(plan, land, around, size));
    }

    /**
     * Two rows of pictures: each level with the roof off, the way in from above and a small one of the land over the plan;
     * then true side views of what lies behind a cut through the way in, along x and along z.
     */
    private static BufferedImage cutAway(String label, LayoutPlan plan, SheetLand land, LayoutBounds around, SheetRenderer renderer, int size) {
        double yaw = number("sheet.yaw", 38);
        double above = number("sheet.cutPitch", 62);
        int waist = Integer.getInteger("sheet.waist", 3);
        List<BufferedImage> levels = levels(label, plan, land, around, renderer, size, above, yaw);
        int x = plan.known().getX();
        int z = plan.known().getZ();
        levels.add(picture(renderer, label + " way in at " + plan.known().getY(),
                land.inside(new LayoutBounds(x, z, x, z).grown(WAY_IN), plan.known().getY(), plan.known().getY() + waist, null), size, yaw, above));
        levels.add(stacked(List.of(picture(renderer, "", land.visible(around, plan.maxY() + VIEW_ABOVE), size / 2, yaw, number("sheet.pitch", 34)),
                plan(plan, land, around, size / 2))));
        BufferedImage top = beside(levels);
        LayoutBounds behindZ = new LayoutBounds(around.minX(), around.minZ(), around.maxX(), z);
        LayoutBounds behindX = new LayoutBounds(around.minX(), around.minZ(), x, around.maxZ());
        int half = top.getWidth() / 2;
        return stacked(List.of(top, beside(List.of(
                trimmed(picture(renderer, label + " side view, cut at z " + z, land.inside(behindZ, plan.minY(), plan.maxY(), behindZ), half, 0, 0)),
                trimmed(picture(renderer, label + " side view, cut at x " + x, land.inside(behindX, plan.minY(), plan.maxY(), behindX), half, 90, 0))))));
    }

    private static List<BufferedImage> levels(String label, LayoutPlan plan, SheetLand land, LayoutBounds around, SheetRenderer renderer, int size, double pitch, double yaw) {
        int waist = Integer.getInteger("sheet.waist", 3);
        List<BufferedImage> levels = new ArrayList<>();
        List<Integer> floors = plan.drawing().floors();
        for (int index = 0; index < floors.size(); index++) {
            int floor = floors.get(index);
            int lowest = plan.drawing().places().stream().filter(place -> place.floor() == floor).mapToInt(SiteDrawing.Place::minY).min().orElse(floor);
            lowest = index + 1 < floors.size() ? Math.max(lowest, floors.get(index + 1) + waist + 1) : lowest;
            BufferedImage level = picture(renderer, label + " level at " + floor, land.inside(around, Math.min(floor, lowest), floor + waist, null), size, yaw, pitch);
            levels.add(pitch == 90 ? narrowed(trimmed(level)) : level);
        }
        return levels;
    }

    private static void places(String label, LayoutPlan plan, PlaceViews views, String rooms, String corridors, List<BufferedImage> rows) {
        int columns = Integer.getInteger("sheet.columns", 1);
        List<BufferedImage> row = new ArrayList<>();
        int drawn = 0;
        for (SiteDrawing.Place place : plan.drawing().places()) {
            System.out.println(label + ": " + place.name() + " at " + place.x() + " " + (place.floor() + 1) + " " + place.z());
            if (PlaceViews.isAsked(place, rooms, corridors)) {
                row.addAll(views.draw(label, place));
                if (++drawn % columns == 0) {
                    rows.add(beside(row));
                    row = new ArrayList<>();
                }
            }
        }
        if (!row.isEmpty()) {
            rows.add(beside(row));
        }
    }

    private static BufferedImage picture(SheetRenderer renderer, String label, Map<IrisBlockVector, NativeBlockState> blocks, int size, double yaw, double pitch) {
        return renderer.draw(List.of(new SheetRenderer.Cell(label, blocks)), 1, size, yaw, pitch);
    }

    /** Cuts the empty rows off above and below what a picture shows, leaving its label. */
    private static BufferedImage trimmed(BufferedImage picture) {
        int first = SheetRenderer.LABEL_HEIGHT;
        int last = picture.getHeight() - 1;
        Color empty = new Color(picture.getRGB(0, first));
        while (first < last && isEmpty(picture, first, empty)) {
            first++;
        }
        while (last > first && isEmpty(picture, last, empty)) {
            last--;
        }
        first = Math.max(SheetRenderer.LABEL_HEIGHT, first - TRIM_MARGIN);
        int height = Math.min(picture.getHeight(), last + TRIM_MARGIN) - first;
        BufferedImage trimmed = new BufferedImage(picture.getWidth(), SheetRenderer.LABEL_HEIGHT + height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = trimmed.createGraphics();
        graphics.drawImage(picture.getSubimage(0, 0, picture.getWidth(), SheetRenderer.LABEL_HEIGHT), 0, 0, null);
        graphics.drawImage(picture.getSubimage(0, first, picture.getWidth(), height), 0, SheetRenderer.LABEL_HEIGHT, null);
        graphics.dispose();
        return trimmed;
    }

    /** Cuts the empty columns off beside what a picture shows. */
    private static BufferedImage narrowed(BufferedImage picture) {
        BufferedImage below = picture.getSubimage(0, SheetRenderer.LABEL_HEIGHT, picture.getWidth(), picture.getHeight() - SheetRenderer.LABEL_HEIGHT);
        BufferedImage turned = new BufferedImage(below.getHeight(), below.getWidth(), BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < below.getWidth(); x++) {
            for (int y = 0; y < below.getHeight(); y++) {
                turned.setRGB(y, x, below.getRGB(x, y));
            }
        }
        Color empty = new Color(turned.getRGB(0, 0));
        int first = 0;
        int last = turned.getHeight() - 1;
        while (first < last && isEmpty(turned, first, empty)) {
            first++;
        }
        while (last > first && isEmpty(turned, last, empty)) {
            last--;
        }
        first = Math.max(0, first - TRIM_MARGIN);
        return picture.getSubimage(first, 0, Math.min(picture.getWidth(), last + TRIM_MARGIN) - first, picture.getHeight());
    }

    /** The lines of the grid behind the blocks count as empty. */
    private static boolean isEmpty(BufferedImage picture, int y, Color empty) {
        for (int x = 0; x < picture.getWidth(); x++) {
            Color color = new Color(picture.getRGB(x, y));
            if (Math.abs(color.getRed() - empty.getRed()) + Math.abs(color.getGreen() - empty.getGreen()) + Math.abs(color.getBlue() - empty.getBlue()) > GRID_CONTRAST) {
                return false;
            }
        }
        return true;
    }

    private static BufferedImage plan(LayoutPlan plan, SheetLand land, LayoutBounds around, int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        double scale = (size - 8D) / Math.max(around.width(), around.depth());
        graphics.translate(4, 4);
        graphics.scale(scale, scale);
        graphics.translate(-around.minX(), -around.minZ());
        for (int x = around.minX(); x <= around.maxX(); x++) {
            for (int z = around.minZ(); z <= around.maxZ(); z++) {
                graphics.setColor(plan.ground().raised(x, z).isEmpty() ? color(plan.ground().at(x, z), land, x, z) : raised(plan, land, x, z));
                graphics.fill(new Rectangle2D.Double(x, z, 1.05, 1.05));
            }
        }
        graphics.setStroke(new BasicStroke(0.3F));
        for (PlannedPiece piece : plan.pieces()) {
            LayoutBounds plot = piece.plot();
            graphics.setColor(new Color(190, 60, 40));
            graphics.draw(new Rectangle2D.Double(plot.minX(), plot.minZ(), plot.width(), plot.depth()));
            double reach = (piece.front().stepX() == 0 ? plot.depth() : plot.width()) / 2D;
            double middleX = plot.minX() + plot.width() / 2D;
            double middleZ = plot.minZ() + plot.depth() / 2D;
            graphics.draw(new Line2D.Double(middleX, middleZ, middleX + piece.front().stepX() * reach, middleZ + piece.front().stepZ() * reach));
        }
        graphics.setColor(Color.WHITE);
        LayoutBounds bounds = plan.bounds();
        graphics.draw(new Rectangle2D.Double(bounds.minX(), bounds.minZ(), bounds.width(), bounds.depth()));
        graphics.dispose();
        return image;
    }

    /** Masonry is purple, and lighter the higher it stands over the ground. */
    private static Color raised(LayoutPlan plan, SheetLand land, int x, int z) {
        GroundColumn column = plan.ground().at(x, z);
        int top = plan.ground().raised(x, z).stream().mapToInt(GroundRun::to).max().orElse(0);
        return Color.getHSBColor(0.78F, 0.3F, Math.clamp(0.25F + (top - (column == null ? land.ground(x, z) : column.y())) * 0.04F, 0.25F, 1F));
    }

    /** Darker is lower. Water is blue, untouched land green, moved land yellow, bare ground grey, fences brown. */
    private static Color color(GroundColumn column, SheetLand land, int x, int z) {
        if (column == null && land.isWater(x, z)) {
            return new Color(60, 100, 190);
        }
        int y = column == null ? land.ground(x, z) : column.y();
        float shade = Math.clamp(0.55F + (y - 70) * 0.03F, 0.2F, 1F);
        if (column == null) {
            return Color.getHSBColor(0.3F, 0.45F, shade * 0.75F);
        }
        if (column.fence() != null) {
            return new Color(105, 65, 30);
        }
        if (!column.surface().planted()) {
            return Color.getHSBColor(0.1F, 0.12F, shade);
        }
        return y == land.ground(x, z) ? Color.getHSBColor(0.3F, 0.3F, shade * 0.9F) : Color.getHSBColor(0.15F, 0.55F, shade);
    }

    private static BufferedImage beside(List<BufferedImage> pictures) {
        BufferedImage row = new BufferedImage(pictures.stream().mapToInt(BufferedImage::getWidth).sum(),
                pictures.stream().mapToInt(BufferedImage::getHeight).max().orElse(1), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = row.createGraphics();
        int x = 0;
        for (BufferedImage picture : pictures) {
            graphics.drawImage(picture, x, 0, null);
            x += picture.getWidth();
        }
        graphics.dispose();
        return row;
    }

    private static BufferedImage stacked(List<BufferedImage> rows) {
        int width = rows.stream().mapToInt(BufferedImage::getWidth).max().orElse(1);
        int height = rows.stream().mapToInt(BufferedImage::getHeight).sum();
        BufferedImage sheet = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = sheet.createGraphics();
        int y = 0;
        for (BufferedImage row : rows) {
            graphics.drawImage(row, 0, y, null);
            y += row.getHeight();
        }
        graphics.dispose();
        return sheet;
    }

    private static double number(String name, double fallback) {
        String value = System.getProperty(name);
        return value == null ? fallback : Double.parseDouble(value);
    }

    private static String required(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Set -D" + name);
        }
        return value;
    }
}
