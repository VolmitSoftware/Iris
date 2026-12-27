package art.arcane.iris.pack.loading;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ImageResourceLoaderTest {
    @Test
    public void preflightsDimensionsBeforeImageDecode() {
        assertTrue(ImageResourceLoader.supportedDimensions(1, 1));
        assertTrue(ImageResourceLoader.supportedDimensions(8_192, 8_192));
        assertTrue(ImageResourceLoader.supportedDimensions(16_384, 4_096));
        assertFalse(ImageResourceLoader.supportedDimensions(16_384, 4_097));
        assertFalse(ImageResourceLoader.supportedDimensions(16_385, 1));
        assertFalse(ImageResourceLoader.supportedDimensions(0, 1));
    }
}
