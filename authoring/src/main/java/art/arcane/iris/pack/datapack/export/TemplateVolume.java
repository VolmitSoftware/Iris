package art.arcane.iris.pack.datapack.export;

import java.util.List;

/**
 * @param cleared  cells that end up as air, whatever is there; every other cell without a block is left alone
 * @param entities what stands in it
 */
public record TemplateVolume(int sizeX, int sizeY, int sizeZ, List<TemplateBlock> blocks, List<TemplateCell> cleared,
                             List<TemplateEntity> entities) {
    public TemplateVolume(int sizeX, int sizeY, int sizeZ, List<TemplateBlock> blocks) {
        this(sizeX, sizeY, sizeZ, blocks, List.of(), List.of());
    }

    public TemplateVolume {
        if (sizeX < 0 || sizeY < 0 || sizeZ < 0) {
            throw new IllegalArgumentException("Template size must not be negative, got " + sizeX + "x" + sizeY + "x" + sizeZ);
        }
        blocks = List.copyOf(blocks);
        cleared = List.copyOf(cleared);
        entities = List.copyOf(entities);
        for (TemplateBlock block : blocks) {
            requireInside(block.x(), block.y(), block.z(), sizeX, sizeY, sizeZ);
        }
        for (TemplateCell cell : cleared) {
            requireInside(cell.x(), cell.y(), cell.z(), sizeX, sizeY, sizeZ);
        }
    }

    private static void requireInside(int x, int y, int z, int sizeX, int sizeY, int sizeZ) {
        if (x < 0 || y < 0 || z < 0 || x >= sizeX || y >= sizeY || z >= sizeZ) {
            throw new IllegalArgumentException("Template block at " + x + "," + y + "," + z
                    + " lies outside the " + sizeX + "x" + sizeY + "x" + sizeZ + " template");
        }
    }

    /** This volume with {@code layers} free layers below it. */
    public TemplateVolume lifted(int layers) {
        return new TemplateVolume(sizeX, sizeY + layers, sizeZ,
                blocks.stream().map(block -> new TemplateBlock(block.x(), block.y() + layers, block.z(), block.state(), block.nbt())).toList(),
                cleared.stream().map(cell -> new TemplateCell(cell.x(), cell.y() + layers, cell.z())).toList(),
                entities.stream().map(entity -> new TemplateEntity(entity.x(), entity.y() + layers, entity.z(), entity.nbt())).toList());
    }

    public int footprint() {
        return Math.max(sizeX, sizeZ);
    }
}
