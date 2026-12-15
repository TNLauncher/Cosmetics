import java.io.*;
import java.util.*;
import java.util.jar.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Check reflective lookups against the pinned client without initializing Minecraft or LWJGL. */
final class BindingCheck {
    private final Map<String, String> names = new HashMap<>();
    private final Map<String, ClassNode> classes = new HashMap<>();
    private final JarFile jar;

    BindingCheck(JarFile jar, String version) throws Exception {
        this.jar = jar;
        try (var in = new BufferedReader(new InputStreamReader(
                     BindingCheck.class.getResourceAsStream("/fun/tnlauncher/legacy/bindings.txt")))) {
            for (String line; (line = in.readLine()) != null;) {
                String[] row = line.split(" ");
                if (!Arrays.asList(row[0].split(",")).contains(version + "/vanilla"))
                    continue;
                for (String pair : row)
                    if (pair.contains("=")) {
                        String[] kv = pair.split("=");
                        names.put(kv[0], kv[1]);
                    }
            }
        }
        check();
    }

    private ClassNode load(String key) throws Exception {
        if (classes.containsKey(key))
            return classes.get(key);
        ClassNode node = new ClassNode();
        var entry = jar.getJarEntry(names.get(key) + ".class");
        if (entry == null)
            throw new AssertionError(jar.getName() + " missing " + key);
        try (InputStream input = jar.getInputStream(entry)) {
            new ClassReader(input).accept(node, ClassReader.SKIP_CODE);
        }
        classes.put(key, node);
        return node;
    }

    private void fields(String key, String... members) throws Exception {
        for (String m : members)
            if (load(key).fields.stream().noneMatch(f -> f.name.equals(names.get(m))))
                throw new AssertionError(jar.getName() + " missing " + key + "." + m);
    }

    private void method(String key, String m, String... args) throws Exception {
        String desc = "(";
        for (String arg : args) desc += names.containsKey(arg) ? "L" + names.get(arg) + ";" : arg;
        desc += ")";
        for (MethodNode f : load(key).methods)
            if (f.name.equals(names.get(m)) && f.desc.startsWith(desc) && (f.access & Opcodes.ACC_PUBLIC) != 0)
                return;
        throw new AssertionError(jar.getName() + " missing " + key + "." + m + desc);
    }

    private void check() throws Exception {
        fields("humanoid", "body", "head", "legL", "legR", "armL", "armR");
        fields("part", "visible", "x", "y", "z", "rx", "ry", "rz");
        fields("minecraft", "self", "world");
        fields("items", "elytra");
        fields("slot", "HEAD", "CHEST", "FEET", "LEGS");
        load("player");
        method("minecraft", "instance");
        method("entity", "invisible");
        method("entity", "distance", "entity");
        method("human", "profile");
        method("human", "spectator");
        method("living", "flying");
        method("living", "equipment", "slot");
        method("stack", "item");
        method("stack", "empty");
        if (!names.containsKey("pose"))
            return;
        method("minecraft", "manager");
        method("textures", "register", "resource", "abstractTexture");
        method("textures", "release", "resource");
        method("image", "read", "Ljava/io/InputStream;");
        if (names.containsKey("identifier"))
            method("resource", "identifier", "Ljava/lang/String;Ljava/lang/String;");
        method("types", "cutout", "resource");
        method("pose", "push");
        method("pose", "pop");
        method("pose", "translate", "DDD");
        method("part", "transform", "pose");
        if (names.containsKey("cubes"))
            fields("part", "cubes");
        if (names.containsKey("root"))
            method("baseModel", "root");
        if (names.containsKey("submit")) {
            fields("renderState", "light");
            method("baseModel", "animate", "Ljava/lang/Object;");
            if (load("collector")
                            .methods.stream()
                            .noneMatch(m
                                    -> m.name.equals(names.get("submit"))
                                            && Type.getArgumentTypes(m.desc).length == 11))
                throw new AssertionError("Missing submit method");
        } else {
            method("buffer", "getBuffer", "types");
            try {
                method("part", "draw", "pose", "consumer", "III");
            } catch (AssertionError older) {
                method("part", "draw", "pose", "consumer", "IIFFFF");
            }
        }
    }
}
