import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import fun.tnlauncher.cosmetics.Vanilla;

public final class VanillaCheck {
    public static void main(String[] args) throws Exception {
        Set<String> hooks = new HashSet<>();
        for (String name : List.of("Minecraft", "multiplayer/PlayerInfo", "renderer/entity/player/AvatarRenderer",
                     "renderer/entity/state/AvatarRenderState")) {
            String type = "net/minecraft/client/" + name;
            byte[] game = ClassLoader.getSystemResourceAsStream(type + ".class").readAllBytes();
            byte[] result = new Vanilla().transform(null, type, null, null, game);
            ClassNode c = new ClassNode();
            new ClassReader(result).accept(c, 0);
            for (MethodNode m : c.methods) {
                boolean check = m.name.startsWith("tncosmetics$");
                if (check)
                    hooks.add(m.name);
                for (AbstractInsnNode node : m.instructions)
                    if (node instanceof MethodInsnNode call && call.owner.startsWith("fun/tnlauncher/cosmetics/")) {
                        hooks.add(call.name);
                        check = true;
                    }
                if (check)
                    new Analyzer<>(new BasicVerifier()).analyze(c.name, m);
            }
            Class.forName(type.replace('/', '.'), false, VanillaCheck.class.getClassLoader()).getDeclaredMethods();
        }
        if (!hooks.containsAll(
                    List.of("tick", "reset", "<init>", "extract", "skins", "tncosmetics$get", "tncosmetics$set")))
            throw new AssertionError(hooks);
        System.out.println("Vanilla hooks verified " + hooks);
    }
}
