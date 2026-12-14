import java.nio.file.*;
import java.util.jar.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

// LaunchWrapper, ModLauncher and Fabric ship different ASM versions. Keep ours private.
public final class Relocate {
    public static void main(String[] args) throws Exception {
        Remapper names = new Remapper(Opcodes.ASM9) {
            public String map(String name) {
                return name.replace("org/objectweb/asm/", "fun/tnlauncher/legacy/asm/");
            }
        };
        for (String file : args) try (JarFile jar = new JarFile(file)) {
            for (JarEntry entry : java.util.Collections.list(jar.entries())) {
                if (!entry.getName().endsWith(".class") || entry.getName().equals("module-info.class")) continue;
                ClassReader in = new ClassReader(jar.getInputStream(entry));
                ClassWriter out = new ClassWriter(0);
                in.accept(new ClassRemapper(out, names), 0);
                Path dest = Paths.get("shaded", names.map(in.getClassName()) + ".class");
                Files.createDirectories(dest.getParent());
                Files.write(dest, out.toByteArray());
            }
        }
    }
}
