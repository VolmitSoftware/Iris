import org.gradle.api.GradleException;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class OwnClassSourcesTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private Path main;
    private Path version;
    private Path classes;

    @Before
    public void createRoots() throws IOException {
        main = temporaryFolder.newFolder("main").toPath();
        version = temporaryFolder.newFolder("version").toPath();
        classes = temporaryFolder.newFolder("classes").toPath();
    }

    @Test
    public void acceptsNestedAndAnonymousClassesAndSecondTypesInOneFile() throws Exception {
        source(main, "art/arcane/iris/Engine.java", """
                package art.arcane.iris;

                public final class Engine {
                    enum Mode { FAST { }, SLOW }
                    record Step(int index) { }
                    static class $Odd { static class Inner { } }
                    Runnable task = new Runnable() {
                        public void run() { class Local { } new Local(); }
                    };
                }

                abstract sealed class EngineState permits RunningState { }

                @Deprecated final class RunningState extends EngineState { }

                @interface EngineNote { }
                """);
        source(version, "art/arcane/iris/Version.java", "package art.arcane.iris;\ninterface Version { }\n");

        verify(compile());
    }

    @Test
    public void acceptsATemplateOutsideItsPackageFolder() throws Exception {
        source(classes.resolveSibling("generated"), "Constants.java", "package art.arcane.iris;\ninterface Constants { }\n");
        source(main, "Constants.java", "package art.arcane.iris;\ninterface Constants { String VERSION = \"${version}\"; }\n");
        compile(List.of(classes.resolveSibling("generated")));

        verify(jar());
    }

    @Test
    public void rejectsAClassWhoseSourceWasDeleted() throws Exception {
        source(main, "art/arcane/iris/Engine.java", "package art.arcane.iris;\nclass Engine { }\n");
        Path deleted = source(main, "art/arcane/iris/OldCommands.java",
                "package art.arcane.iris;\nclass OldCommands { static class Reply { } }\n");
        File artifact = compile();
        Files.delete(deleted);

        String message = assertRejected(artifact);

        assertTrue(message, message.contains("art/arcane/iris/OldCommands, art/arcane/iris/OldCommands$Reply (2 "));
        assertFalse(message, message.contains("Engine"));
    }

    @Test
    public void rejectsANestedClassThatItsOuterClassNoLongerHas() throws Exception {
        Path engine = source(main, "art/arcane/iris/Engine.java", """
                package art.arcane.iris;
                class Engine { static class Kept { } static class Dropped { } Object lock = new Object() { }; }
                """);
        compile();
        Files.writeString(engine, "package art.arcane.iris;\nclass Engine { static class Kept { } }\n");

        String message = assertRejected(compile());

        assertTrue(message, message.contains("art/arcane/iris/Engine$1, art/arcane/iris/Engine$Dropped (2 "));
    }

    @Test
    public void aTypeInAnotherPackageOrACommentIsNoSource() throws Exception {
        Path engine = source(main, "art/arcane/iris/old/Engine.java", "package art.arcane.iris.old;\nclass Engine { }\n");
        Path other = source(main, "art/arcane/iris/Other.java", "package art.arcane.iris;\nclass Other { }\n");
        File artifact = compile();
        Files.delete(engine);
        Files.delete(other);
        source(main, "art/arcane/iris/Engine.java", "package art.arcane.iris;\n// class Other\nclass Engine { }\n");

        String message = assertRejected(artifact);

        assertTrue(message, message.contains("art/arcane/iris/Other, art/arcane/iris/old/Engine (2 "));
    }

    @Test
    public void ignoresLibrariesAlsoWhenRelocated() throws Exception {
        for (String type : List.of("com/example/Library", "art/arcane/volmlib/Library",
                "art/arcane/iris/util/gson/Library", "art/arcane/iris/shadow/asm/Library")) {
            source(classes.resolveSibling("libraries"), type + ".java",
                    "package " + type.substring(0, type.lastIndexOf('/')).replace('/', '.') + ";\nclass Library { }\n");
        }
        source(main, "art/arcane/iris/Engine.java", "package art.arcane.iris;\nclass Engine { }\n");
        compile(List.of(main, classes.resolveSibling("libraries")));

        verify(jar());
    }

    @Test
    public void rejectsRootsWithoutSources() throws Exception {
        source(main, "art/arcane/iris/Engine.java", "package art.arcane.iris;\nclass Engine { }\n");
        File artifact = compile();

        assertThrows(GradleException.class, () -> OwnClassSources.verify(artifact, List.of()));
    }

    private String assertRejected(File artifact) {
        return assertThrows(GradleException.class, () -> verify(artifact)).getMessage();
    }

    private void verify(File artifact) {
        OwnClassSources.verify(artifact, List.of(main.toFile(), version.toFile(), new File(main.toFile(), "missing")));
    }

    private static Path source(Path root, String path, String content) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, content);
    }

    private File compile() throws IOException {
        compile(List.of(main, version));
        return jar();
    }

    private void compile(List<Path> roots) throws IOException {
        List<String> arguments = new ArrayList<>(List.of("-d", classes.toString(), "-proc:none"));
        for (Path root : roots) {
            arguments.addAll(files(root));
        }
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments.toArray(String[]::new)));
    }

    private File jar() throws IOException {
        File artifact = temporaryFolder.newFile();
        try (OutputStream output = Files.newOutputStream(artifact.toPath()); JarOutputStream jar = new JarOutputStream(output)) {
            for (String file : files(classes)) {
                Path path = Path.of(file);
                jar.putNextEntry(new JarEntry(classes.relativize(path).toString().replace(File.separatorChar, '/')));
                jar.write(Files.readAllBytes(path));
                jar.closeEntry();
            }
        }
        return artifact;
    }

    private static List<String> files(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(Files::isRegularFile).map(Path::toString).sorted().toList();
        }
    }
}
