import fun.tnlauncher.legacy.Agent;
import java.util.*;
import java.util.jar.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

public final class ClientCheck {
    public static void main(String[] args) throws Exception {
        if (Agent.class.getClassLoader() != null) throw new AssertionError("Agent is not visible to game loaders");
        Agent agent = new Agent();
        for (String client : args) try (JarFile jar = new JarFile(client)) {
            List<String> hits = new ArrayList<>();
            for (JarEntry file : Collections.list(jar.entries())) {
                String name = file.getName();
                if (!name.endsWith(".class")) continue;
                byte[] bytes = jar.getInputStream(file).readAllBytes();
                byte[] changed = agent.transform(null, name.substring(0, name.length()-6), null, null, bytes);
                if (changed == null) continue;
                ClassNode owner = new ClassNode();
                new ClassReader(changed).accept(owner, 0);
                for (MethodNode method : owner.methods) for (AbstractInsnNode node : method.instructions) {
                    if (node instanceof MethodInsnNode call && call.owner.equals("fun/tnlauncher/legacy/Skins")) {
                        hits.add(owner.name+"."+method.name+" -> "+call.name);
                        new Analyzer<>(new BasicVerifier()).analyze(owner.name, method);
                    }
                }
            }
            System.out.println(client+" "+hits);
            if (hits.size() != 1) throw new AssertionError("Expected exactly one skin hook in "+client);
        }
    }
}
