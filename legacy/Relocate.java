import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

// Keep the agent independent of the loader's ASM, Gson and signature providers.
public final class Relocate extends Remapper {
    private final Set<String> seen = new HashSet<>();
    private final Queue<String> pending = new ArrayDeque<>();

    private Relocate() { super(Opcodes.ASM9); }

    @Override public String map(String name) {
        if (name.startsWith("org/bouncycastle/") && seen.add(name)) pending.add(name);
        return name.replace("org/objectweb/asm/", "fun/tnlauncher/legacy/asm/")
                   .replace("com/google/gson/", "fun/tnlauncher/legacy/gson/")
                   .replace("org/bouncycastle/", "fun/tnlauncher/legacy/bc/");
    }

    private void write(JarFile jar, JarEntry entry) throws Exception {
        ClassReader in = new ClassReader(jar.getInputStream(entry));
        ClassWriter out = new ClassWriter(0);
        in.accept(new ClassRemapper(out, this), 0);
        Path dest = Paths.get("shaded", map(in.getClassName()) + ".class");
        Files.createDirectories(dest.getParent());
        Files.write(dest, out.toByteArray());
    }

    public static void main(String[] args) throws Exception {
        Relocate names = new Relocate();
        for (String file : args) try (JarFile jar = new JarFile(file)) {
            // Include just the lightweight Ed25519 dependency tree, never the JCA provider.
            if (jar.getEntry("org/bouncycastle/math/ec/rfc8032/Ed25519.class") != null) {
                while (!names.pending.isEmpty()) names.write(jar, jar.getJarEntry(names.pending.remove() + ".class"));
                continue;
            }
            for (JarEntry entry : Collections.list(jar.entries())) {
                String name = entry.getName();
                if (name.endsWith(".class") && !name.startsWith("META-INF/") && !name.equals("module-info.class")) {
                    names.write(jar, entry);
                }
            }
        }
        if (!names.pending.isEmpty()) throw new IllegalArgumentException("Unresolved signature dependencies");
    }
}
