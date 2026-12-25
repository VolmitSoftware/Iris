package art.arcane.iris.studio.editor;

import com.google.gson.JsonObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class LinkArchiveTest {
    @Test public void theSameFilesGiveTheSameBytes() throws IOException {
        assertArrayEquals(one(), one());
        assertEquals(Set.of("data/craft/worldgen/biome/marsh.json"), ZipFiles.read(one()).keySet());
    }

    @Test public void theAnswerNamesTheDigestOfTheArchive() throws IOException {
        JsonObject answer = LinkArchive.answer("craft", one());

        assertEquals(List.of("id", "sha256", "archive"), List.copyOf(answer.keySet()));
        assertEquals("craft", answer.get("id").getAsString());
        assertEquals(EditorSnapshot.digest(one()), answer.get("sha256").getAsString());
        assertArrayEquals(one(), Base64.getDecoder().decode(answer.get("archive").getAsString()));
    }

    @Test public void pathsThatLeaveTheArchiveAreRefused() throws IOException {
        for (String path : List.of("", "/a", "a/", "a//b", "../a", "a/../b", "./a", "a\\b", "c:/a", "a\nb")) {
            try (LinkArchive archive = new LinkArchive()) {
                assertThrows(path, IOException.class, () -> archive.put(path, new byte[1]));
            }
        }
        try (LinkArchive archive = new LinkArchive()) {
            archive.put("a", new byte[1]);
            assertThrows(IOException.class, () -> archive.put("a", new byte[1]));
        }
    }

    @Test public void theLimitsOfTheLinkHold() throws IOException {
        try (LinkArchive archive = new LinkArchive()) {
            assertThrows(LinkArchive.TooLarge.class, () -> archive.put("a", InputStream.nullInputStream(), LinkArchive.MAX_SOURCE + 1));
        }
        byte[] noise = new byte[LinkArchive.MAX_ARCHIVE + 1024];
        new java.util.Random(4).nextBytes(noise);
        try (LinkArchive archive = new LinkArchive()) {
            assertThrows(LinkArchive.TooLarge.class, () -> archive.put("a", noise));
        }
    }

    @Test public void aFileThatChangesWhileItIsReadIsRefused() throws IOException {
        for (int size : new int[]{3, 5}) {
            try (LinkArchive archive = new LinkArchive()) {
                assertThrows(IOException.class, () -> archive.put("a", new ByteArrayInputStream(new byte[4]), size));
            }
        }
    }

    private static byte[] one() throws IOException {
        try (LinkArchive archive = new LinkArchive()) {
            archive.put("data/craft/worldgen/biome/marsh.json", new byte[]{'{', '}'});
            return archive.finish();
        }
    }
}
