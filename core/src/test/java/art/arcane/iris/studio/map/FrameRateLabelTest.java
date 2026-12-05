package art.arcane.iris.studio.map;

import org.junit.Test;

import javax.swing.SwingUtilities;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FrameRateLabelTest {
    @Test
    public void reservesRoomForTheWidestRate() throws Exception {
        Dimension preferred = onSwingThread(() -> new FrameRateLabel().getPreferredSize());

        assertTrue(preferred.width > 0);
        assertTrue(preferred.height > 0);
    }

    @Test
    public void paintsNothingUntilItIsGivenARate() throws Exception {
        int[] blank = onSwingThread(() -> pixels(paint(new FrameRateLabel())));

        for (int pixel : blank) {
            assertTrue((pixel & 0xFFFFFF) == 0);
        }
    }

    @Test
    public void ratesThatRoundAlikeReadTheSame() throws Exception {
        int[][] painted = onSwingThread(() -> {
            FrameRateLabel label = new FrameRateLabel();
            label.showRate(59.8D);
            int[] roundedUp = pixels(paint(label));
            label.showRate(60.2D);
            int[] roundedDown = pixels(paint(label));
            label.showRate(12D);
            return new int[][]{roundedUp, roundedDown, pixels(paint(label))};
        });

        assertArrayEquals(painted[0], painted[1]);
        assertFalse(Arrays.equals(painted[0], painted[2]));
    }

    private static BufferedImage paint(FrameRateLabel label) {
        Dimension size = label.getPreferredSize();
        label.setSize(size);
        BufferedImage image = new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            label.paintComponent(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static <T> T onSwingThread(Supplier<T> work) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> result.set(work.get()));
        return result.get();
    }
}
