package art.arcane.iris.purity;

import art.arcane.iris.pack.loading.LenientJson;
import art.arcane.iris.purity.ClassFileFacts.MemberKind;
import art.arcane.iris.purity.ClassFileFacts.MemberReference;
import org.junit.Test;

import java.lang.invoke.MethodType;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * On the mod loaders Iris runs on the Gson that Minecraft ships, not the one it compiles against, and the oldest mod
 * target ships an older Gson. Every Gson class, field and method core links to must exist in that oldest Gson, or
 * the mod fails with NoClassDefFoundError or NoSuchMethodError the first time the code runs. The build hands this
 * test that Gson jar; see {@code minecraft-gson-floor} in the version catalog.
 */
public class MinecraftGsonFloorTest {
    private static final String FLOOR_JAR_PROPERTY = "iris.minecraftGsonFloorJar";
    private static final String GSON_PACKAGE = "com/google/gson/";
    private static final String CONSTRUCTOR_NAME = "<init>";
    private static final Pattern DESCRIPTOR_TYPE = Pattern.compile("L([^;]+);");

    @Test
    public void coreLinksOnlyToGsonApiTheOldestModTargetShips() throws Exception {
        Set<String> missing = new TreeSet<>();
        int gsonLinks = 0;
        try (GsonFloor floor = GsonFloor.open()) {
            for (ClassFileFacts facts : coreClasses()) {
                for (String type : gsonTypesNamedBy(facts)) {
                    gsonLinks++;
                    if (!floor.hasClass(type)) {
                        missing.add(facts.binaryName() + " -> " + type);
                    }
                }
                for (MemberReference reference : gsonMembersUsedBy(facts)) {
                    gsonLinks++;
                    if (!floor.hasMember(reference)) {
                        missing.add(facts.binaryName() + " -> " + describe(reference));
                    }
                }
            }
        }

        assertTrue("found no Gson links in core - is the class scan reading the right output?", gsonLinks > 0);
        assertTrue("core links to Gson API that the oldest mod target's Gson does not have:\n  "
                + String.join("\n  ", missing), missing.isEmpty());
    }

    @Test
    public void floorRejectsGsonApiAddedAfterTheOldestModTarget() throws Exception {
        try (GsonFloor floor = GsonFloor.open()) {
            assertFalse(floor.hasClass("com/google/gson/Strictness"));
            assertFalse(floor.hasMember(new MemberReference("com/google/gson/GsonBuilder", "setStrictness",
                    "(Lcom/google/gson/Strictness;)Lcom/google/gson/GsonBuilder;", MemberKind.METHOD)));
            assertTrue(floor.hasMember(new MemberReference("com/google/gson/GsonBuilder", "setLenient",
                    "()Lcom/google/gson/GsonBuilder;", MemberKind.METHOD)));
            assertTrue(floor.hasMember(new MemberReference("com/google/gson/stream/JsonReader", "setLenient",
                    "(Z)V", MemberKind.METHOD)));
        }
    }

    private static Set<String> gsonTypesNamedBy(ClassFileFacts facts) {
        Set<String> types = new LinkedHashSet<>();
        for (String className : facts.referencedClassNames()) {
            types.add(elementType(className));
        }
        for (MemberReference reference : facts.memberReferences()) {
            types.add(reference.owner());
            Matcher descriptorTypes = DESCRIPTOR_TYPE.matcher(reference.descriptor());
            while (descriptorTypes.find()) {
                types.add(descriptorTypes.group(1));
            }
        }
        types.removeIf(type -> !type.startsWith(GSON_PACKAGE));
        return types;
    }

    private static String elementType(String className) {
        Matcher arrayElement = DESCRIPTOR_TYPE.matcher(className);
        return className.startsWith("[") && arrayElement.find() ? arrayElement.group(1) : className;
    }

    private static String describe(MemberReference reference) {
        String separator = reference.kind() == MemberKind.FIELD ? ":" : "";
        return reference.owner() + "." + reference.name() + separator + reference.descriptor();
    }

    private static List<MemberReference> gsonMembersUsedBy(ClassFileFacts facts) {
        return facts.memberReferences().stream()
                .filter(reference -> reference.owner().startsWith(GSON_PACKAGE))
                .toList();
    }

    private static List<ClassFileFacts> coreClasses() throws Exception {
        Path location = Path.of(LenientJson.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (Files.isDirectory(location)) {
            return classesUnder(location);
        }
        try (FileSystem jar = FileSystems.newFileSystem(location)) {
            return classesUnder(jar.getPath("/"));
        }
    }

    private static List<ClassFileFacts> classesUnder(Path root) throws Exception {
        List<ClassFileFacts> classes = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path classFile : walk.filter(path -> path.toString().endsWith(".class")).toList()) {
                classes.add(ClassFileFacts.read(Files.readAllBytes(classFile)));
            }
        }
        return classes;
    }

    /**
     * The oldest mod target's Gson, loaded on its own so nothing on the test classpath can stand in for it.
     */
    private static final class GsonFloor implements AutoCloseable {
        private final URLClassLoader loader;

        private GsonFloor(URLClassLoader loader) {
            this.loader = loader;
        }

        static GsonFloor open() throws Exception {
            String jar = System.getProperty(FLOOR_JAR_PROPERTY);
            assertTrue("the build must pass the oldest mod target's Gson jar as -D" + FLOOR_JAR_PROPERTY,
                    jar != null && Files.isRegularFile(Path.of(jar)));
            URL[] classpath = {Path.of(jar).toUri().toURL()};
            return new GsonFloor(new URLClassLoader(classpath, ClassLoader.getPlatformClassLoader()));
        }

        boolean hasClass(String internalName) {
            return load(internalName) != null;
        }

        boolean hasMember(MemberReference reference) {
            Class<?> owner = load(reference.owner());
            if (owner == null) {
                return false;
            }
            return switch (reference.kind()) {
                case FIELD -> hasField(owner, reference);
                case METHOD -> CONSTRUCTOR_NAME.equals(reference.name())
                        ? Arrays.stream(owner.getDeclaredConstructors()).anyMatch(constructor -> declares(constructor, reference))
                        : hasMethod(owner, reference);
            };
        }

        private static boolean hasField(Class<?> owner, MemberReference reference) {
            for (Class<?> type : typeAndSupertypes(owner)) {
                for (Field field : type.getDeclaredFields()) {
                    if (field.getName().equals(reference.name()) && field.getType().descriptorString().equals(reference.descriptor())) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static boolean hasMethod(Class<?> owner, MemberReference reference) {
            for (Class<?> type : typeAndSupertypes(owner)) {
                for (Method method : type.getDeclaredMethods()) {
                    if (method.getName().equals(reference.name()) && declares(method, reference)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static boolean declares(Executable executable, MemberReference reference) {
            Class<?> returnType = executable instanceof Method method ? method.getReturnType() : void.class;
            return MethodType.methodType(returnType, executable.getParameterTypes()).descriptorString().equals(reference.descriptor());
        }

        private static Set<Class<?>> typeAndSupertypes(Class<?> owner) {
            Set<Class<?>> visited = new LinkedHashSet<>();
            Deque<Class<?>> pending = new ArrayDeque<>(List.of(owner));
            while (!pending.isEmpty()) {
                Class<?> type = pending.removeFirst();
                if (!visited.add(type)) {
                    continue;
                }
                if (type.getSuperclass() != null) {
                    pending.add(type.getSuperclass());
                }
                pending.addAll(List.of(type.getInterfaces()));
            }
            return visited;
        }

        private Class<?> load(String internalName) {
            try {
                return Class.forName(internalName.replace('/', '.'), false, loader);
            } catch (ClassNotFoundException absent) {
                return null;
            }
        }

        @Override
        public void close() throws Exception {
            loader.close();
        }
    }
}
