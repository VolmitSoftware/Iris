package art.arcane.iris.generation.datapack.random;

import org.junit.Test;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;

public class DigestsTest {
    @Test
    public void bothDigestsMatchTheOnesOfTheJdk() throws NoSuchAlgorithmException {
        Random random = new Random(7L);
        for (int length = 0; length < 200; length++) {
            byte[] message = new byte[length];
            random.nextBytes(message);

            assertArrayEquals(MessageDigest.getInstance("MD5").digest(message), Digests.md5(message));
            assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(message), Digests.sha256(message));
        }
    }
}
