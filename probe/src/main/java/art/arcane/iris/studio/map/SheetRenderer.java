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

package art.arcane.iris.studio.map;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/** Draws block maps side by side with real block textures, off screen. */
public final class SheetRenderer {
    /** The strip above every picture its label is written in. */
    public static final int LABEL_HEIGHT = 20;
    private static final double ZOOM = 1.9D;

    private final BlockTextures textures;
    private final Map<String, BlockModel> models = new ConcurrentHashMap<>();

    /** @param cache where the game's textures are kept between runs */
    public SheetRenderer(String minecraftVersion, Path cache) throws IOException {
        textures = new BlockTextures(new StudioAssets(Map.of(), () -> StudioAssets.vanilla(minecraftVersion, cache)));
    }

    /** One picture of a sheet. */
    public record Cell(String label, Map<IrisBlockVector, NativeBlockState> blocks) {
    }

    /**
     * @param yaw   degrees the view is turned around the object
     * @param pitch degrees the view looks down
     */
    public BufferedImage draw(List<Cell> cells, int columns, int size, double yaw, double pitch) {
        int rows = Math.ceilDiv(cells.size(), columns);
        BufferedImage sheet = new BufferedImage(columns * size, rows * (size + LABEL_HEIGHT), BufferedImage.TYPE_INT_RGB);
        List<BufferedImage> pictures = IntStream.range(0, cells.size()).parallel()
                .mapToObj(index -> picture(cells.get(index), size, yaw, pitch)).toList();
        Graphics2D graphics = sheet.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        for (int index = 0; index < pictures.size(); index++) {
            int x = index % columns * size;
            int y = index / columns * (size + LABEL_HEIGHT);
            graphics.drawImage(pictures.get(index), x, y + LABEL_HEIGHT, null);
            graphics.setColor(Color.WHITE);
            graphics.drawString(cells.get(index).label(), x + 4, y + 14);
        }
        graphics.dispose();
        return sheet;
    }

    /**
     * What someone sees whose eyes are at a position in the blocks of the cell.
     *
     * @param yaw   degrees the view is turned from south toward east
     * @param pitch degrees the view looks down
     */
    public BufferedImage look(Cell cell, double eyeX, double eyeY, double eyeZ, double yaw, double pitch, int width, int height) {
        BufferedImage seen = InsideView.draw(ObjectMesh.build(cell.blocks(), this::modelOf), cell.blocks(), new Vec3(eyeX, eyeY, eyeZ),
                Math.toRadians(yaw), Math.toRadians(pitch), width, height);
        BufferedImage picture = new BufferedImage(width, height + LABEL_HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = picture.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        graphics.drawImage(seen, 0, LABEL_HEIGHT, null);
        graphics.setColor(Color.WHITE);
        graphics.drawString(cell.label(), 4, 14);
        graphics.dispose();
        return picture;
    }

    private BufferedImage picture(Cell cell, int size, double yaw, double pitch) {
        ObjectMesh mesh = ObjectMesh.build(cell.blocks(), this::modelOf);
        OrbitCamera camera = new OrbitCamera(Math.toRadians(yaw), Math.toRadians(pitch), ZOOM, Vec3.ZERO);
        return ObjectRenderer.render(mesh, camera, size, size, 0).patches().getFirst().image();
    }

    private BlockModel modelOf(NativeBlockState block) {
        return models.computeIfAbsent(block.key(), key -> textures.model(block).map(this::withBiomeTint).orElse(BlockModel.EMPTY));
    }

    private BlockModel withBiomeTint(BlockModel model) {
        BiomeTintColors plains = textures.biomeColors().vanilla("plains");
        return model.withTextures(texture -> texture.biomeTint() == null ? texture
                : texture.tinted(plains.colorAt(texture.biomeTint(), 0, 0)));
    }
}
