import org.gradle.api.GradleException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class UnshippedContentTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void acceptsTheClassesAndResourcesThatStay() throws Exception {
        verify(Map.of(
                "art/arcane/iris/studio/render/IrisRenderer.class",
                classExtending("art/arcane/iris/studio/render/IrisRenderer", "java/lang/Object"),
                "com/example/Library.class", classExtending("com/example/Library", "javax/swing/JPanel"),
                "slimjar.dat", text("com.google.code.gson")));
    }

    @Test
    public void rejectsWindowIconsTexturesAndVanillaData() throws Exception {
        for (String path : List.of(
                "iris/icons/views/biome.svg",
                "iris/studio/minecraft-blocks.zip",
                "studio-assets/registry.json",
                "assets/minecraft/textures/block/stone.png",
                "assets/minecraft/atlases/blocks.json",
                "assets/minecraft/models/block/oak_log.json",
                "art/arcane/iris/studio/map/BlockTextures.class",
                "art/arcane/iris/generation/mantle/CaveDesign.class",
                "art/arcane/iris/generation/datapack/pack/PackVersions.class",
                "iris/vanilla/26.3.zip")) {
            assertRejected(path, Map.of(path, new byte[]{1}));
        }
    }

    @Test
    public void rejectsDesktopLibrariesAlsoWhenRelocatedOrNested() throws Exception {
        for (String path : List.of(
                "com/formdev/flatlaf/FlatLaf.class",
                "art/arcane/iris/shadow/dom4j/Document.class",
                "art/arcane/iris/util/jaxen/XPath.class",
                "org/lwjgl/opengl/GL.class",
                "META-INF/jars/jsvg-2.2.0.jar")) {
            assertRejected(path, Map.of(path, new byte[]{1}));
        }
    }

    @Test
    public void rejectsDesktopLibrariesThatTheServerWouldDownload() throws Exception {
        assertRejected("plugin.yml", Map.of("plugin.yml", text("libraries: [ 'org.lwjgl:lwjgl:3.4.3' ]")));
        assertRejected("slimjar.dat", Map.of("slimjar.dat", text("{\"groupId\":\"com.formdev\",\"artifactId\":\"flatlaf\"}")));
    }

    @Test
    public void rejectsOwnClassesThatUseSwing() throws Exception {
        String name = "art/arcane/iris/world/pregen/PregenWindow";
        assertRejected(name, Map.of(name + ".class", classExtending(name, "javax/swing/JFrame")));
    }

    @Test
    public void checksNestedArchivesAndDecodedBukkitEntries() throws Exception {
        String asset = "assets/minecraft/textures/block/stone.png";
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (JarOutputStream nested = new JarOutputStream(bytes)) {
            nested.putNextEntry(new JarEntry(asset));
            nested.write(1);
            nested.closeEntry();
        }
        String path = "META-INF/jars/extra.jar";
        assertRejected(path + "!/" + asset, Map.of(path, bytes.toByteArray()));
        GradleException failure = assertThrows(GradleException.class, () ->
                UnshippedContent.verify(new File("Iris.jar"), Map.of(path, bytes.toByteArray())));
        assertTrue(failure.getMessage(), failure.getMessage().contains(path + "!/" + asset));
    }

    @Test
    public void rejectsTheOldZipLibraryInAllDistributionForms() {
        for (String path : List.of("art/arcane/iris/shadow/ztzip/ZipUtil.class", "org/zeroturnaround/zip/ZipUtil.class")) {
            assertRejected(path, Map.of(path, new byte[]{1}));
        }
        for (String manifest : List.of("slimjar.dat", "slimjar-resolutions.dat")) {
            assertRejected(manifest, Map.of(manifest, text("org.zeroturnaround:zt-zip")));
        }
    }

    private void assertRejected(String expected, Map<String, byte[]> entries) {
        GradleException failure = assertThrows(GradleException.class, () -> verify(entries));
        assertTrue(failure.getMessage(), failure.getMessage().contains(expected));
    }

    private void verify(Map<String, byte[]> entries) throws IOException {
        File artifact = temporaryFolder.newFile();
        try (JarOutputStream jar = new JarOutputStream(new FileOutputStream(artifact))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                jar.putNextEntry(new JarEntry(entry.getKey()));
                jar.write(entry.getValue());
                jar.closeEntry();
            }
        }
        try (JarFile jar = new JarFile(artifact)) {
            UnshippedContent.verify(artifact, jar);
        }
    }

    private static byte[] text(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] classExtending(String name, String parent) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, parent, null);
        writer.visitEnd();
        return writer.toByteArray();
    }
}
