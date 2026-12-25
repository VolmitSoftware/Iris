import org.gradle.api.GradleException;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Fails when a jar has an Iris class that no source file declares, such as output left over from an earlier build. */
public final class OwnClassSources {
    private static final String OWN_CLASSES = "art/arcane/iris/";
    private static final List<String> RELOCATED_LIBRARIES = List.of("art/arcane/iris/shadow/", "art/arcane/iris/util/");
    private static final Pattern PACKAGE = Pattern.compile("^package\\s+([\\w.]+)\\s*;", Pattern.MULTILINE);
    // Top-level types start in the first column, so nested ones do not match.
    private static final Pattern TOP_LEVEL_TYPE = Pattern.compile(
            "^(?:@\\w+\\s+|[a-z][a-z-]*\\s+)*(?:class|@?interface|enum|record)\\s+([\\w$]+)", Pattern.MULTILINE);

    private OwnClassSources() {
    }

    public static void verify(File artifact, Iterable<File> sourceRoots) {
        try {
            Set<String> declared = new HashSet<>();
            for (File root : sourceRoots) {
                if (root.isDirectory()) {
                    readDeclaredTypes(root.toPath(), declared);
                }
            }
            Map<String, Nest> classes = readOwnClasses(artifact);
            Set<String> orphans = new TreeSet<>();
            classes.forEach((String name, Nest nest) -> {
                Nest host = classes.get(nest.host());
                if (!declared.contains(nest.host())
                        || !name.equals(nest.host()) && host != null && !host.members().contains(name)) {
                    orphans.add(name);
                }
            });
            if (!orphans.isEmpty()) {
                throw new GradleException(artifact.getName() + " ships classes that no source file declares: "
                        + String.join(", ", orphans.stream().limit(12).toList()) + " (" + orphans.size() + " classes)");
            }
        } catch (IOException e) {
            throw new GradleException("Unable to compare " + artifact.getAbsolutePath() + " with its sources", e);
        }
    }

    private static void readDeclaredTypes(Path root, Set<String> declared) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            files.filter((Path file) -> file.toString().endsWith(".java")).forEach((Path file) -> {
                String source;
                try {
                    source = Files.readString(file);
                } catch (IOException e) {
                    throw new UncheckedIOException(file.toString(), e);
                }
                Matcher declaration = PACKAGE.matcher(source);
                String folder = declaration.find() ? declaration.group(1).replace('.', '/') + "/" : "";
                Matcher type = TOP_LEVEL_TYPE.matcher(source);
                while (type.find()) {
                    declared.add(folder + type.group(1));
                }
            });
        }
    }

    private static Map<String, Nest> readOwnClasses(File artifact) throws IOException {
        Map<String, Nest> classes = new TreeMap<>();
        try (JarFile jar = new JarFile(artifact)) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (name.startsWith(OWN_CLASSES) && name.endsWith(".class")
                        && RELOCATED_LIBRARIES.stream().noneMatch(name::startsWith)) {
                    try (InputStream input = jar.getInputStream(entry)) {
                        classes.put(name.substring(0, name.length() - ".class".length()), Nest.read(input));
                    }
                }
            }
        }
        return classes;
    }

    /** The top-level class a class belongs to, and for a top-level class all classes inside it. */
    private record Nest(String host, Set<String> members) {
        private static Nest read(InputStream input) throws IOException {
            ClassReader reader = new ClassReader(input);
            String[] host = {reader.getClassName()};
            Set<String> members = new HashSet<>();
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public void visitNestHost(String nestHost) {
                    host[0] = nestHost;
                }

                @Override
                public void visitNestMember(String nestMember) {
                    members.add(nestMember);
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return new Nest(host[0], members);
        }
    }
}
