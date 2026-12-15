package fun.tnlauncher.legacy;

import java.io.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Pick the actual namespace of the transformed game, not a loader guessed from the class path. */
final class Bindings {
    private static final String HOOK = "fun/tnlauncher/legacy/Wardrobe";
    private final Map<String, List<Map<String, String>>> targets = new HashMap<>();

    Bindings(String game) {
        if (game.isEmpty())
            return;
        try (BufferedReader in = new BufferedReader(
                     new InputStreamReader(Bindings.class.getResourceAsStream("bindings.txt"), "UTF-8"))) {
            for (String line; (line = in.readLine()) != null;) {
                if (!("," + line.substring(0, line.indexOf(' '))).contains("," + game + "/"))
                    continue;
                Map<String, String> names = new HashMap<>();
                for (String pair : line.substring(line.indexOf(' ') + 1).split(" ")) {
                    int i = pair.indexOf('=');
                    names.put(pair.substring(0, i), pair.substring(i + 1));
                }
                targets.computeIfAbsent(names.get("renderer"), k -> new ArrayList<>()).add(names);
                targets.computeIfAbsent(names.get("capeLayer"), k -> new ArrayList<>()).add(names);
            }
        } catch (IOException e) {
            System.err.println("TN Cosmetics failed to load bindings: " + e);
        }
    }

    boolean targets(String name) {
        return targets.containsKey(name);
    }

    byte[] transform(ClassReader reader) {
        ClassNode owner = new ClassNode();
        reader.accept(owner, 0);
        for (Map<String, String> names : targets.get(owner.name)) {
            boolean state = names.containsKey("state"), submit = names.containsKey("submit");
            boolean classic = !names.containsKey("pose");
            if (owner.name.equals(names.get("capeLayer"))) {
                String subject = "L" + names.get(state ? "playerState" : "player") + ";";
                int count = classic ? 8 : (state ? 6 : 10);
                for (MethodNode m : owner.methods) {
                    if ((m.access & (ACC_STATIC | ACC_BRIDGE)) != 0 || !m.desc.endsWith("FF)V")) continue;
                    Type[] args = Type.getArgumentTypes(m.desc);
                    if (args.length != count || !args[classic ? 0 : 3].getDescriptor().equals(subject)) continue;
                    InsnList guard = new InsnList();
                    LabelNode original = new LabelNode();
                    guard.add(new VarInsnNode(ALOAD, classic ? 1 : 4));
                    guard.add(new MethodInsnNode(INVOKESTATIC, HOOK, "coversCape", "(Ljava/lang/Object;)Z", false));
                    guard.add(new JumpInsnNode(IFEQ, original));
                    guard.add(new InsnNode(RETURN));
                    guard.add(original);
                    guard.add(new FrameNode(F_SAME, 0, null, 0, null));
                    m.instructions.insert(guard);
                    ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
                    owner.accept(writer);
                    return writer.toByteArray();
                }
                continue;
            }
            String entity = "L" + names.get("living") + ";";
            String first = state ? "L" + names.get("state") + ";" : entity;
            String prefix = "(" + first + (classic ? "DDDFF" : (state ? "" : "FF") + "L" + names.get("pose") + ";L");
            MethodNode render = null, extract = null;
            FieldNode model = null;
            for (FieldNode f : owner.fields)
                if (f.name.equals(names.get("model")))
                    model = f;
            for (MethodNode m : owner.methods) {
                if (m.name.equals(names.get("render")) && m.desc.startsWith(prefix)
                        && m.desc.endsWith(")V") && Type.getArgumentTypes(m.desc).length == (state ? 4 : 6))
                    render = m;
                if (state && m.name.equals(names.get("extract")) && m.desc.equals("(" + entity + first + "F)V"))
                    extract = m;
            }
            if (model == null || render == null || (state && extract == null))
                continue;
            MethodInsnNode pop = null;
            for (AbstractInsnNode n : render.instructions)
                if (n instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) n;
                    if (call.name.equals(names.get("pop")) && call.desc.equals("()V")
                            && (classic ? call.getOpcode() == INVOKESTATIC : call.owner.equals(names.get("pose"))))
                        pop = call;
                }
            if (pop == null)
                continue;
            if (state) {
                InsnList code = new InsnList();
                code.add(new VarInsnNode(ALOAD, 1));
                code.add(new VarInsnNode(ALOAD, 2));
                code.add(new MethodInsnNode(
                        INVOKESTATIC, HOOK, "capture", "(Ljava/lang/Object;Ljava/lang/Object;)V", false));
                extract.instructions.insert(code);
            }
            InsnList code = new InsnList();
            code.add(new VarInsnNode(ALOAD, 0));
            code.add(new FieldInsnNode(GETFIELD, owner.name, model.name, model.desc));
            code.add(new VarInsnNode(ALOAD, 1));
            if (classic) {
                code.add(new InsnNode(ACONST_NULL));
                code.add(new InsnNode(ACONST_NULL));
            } else {
                code.add(new VarInsnNode(ALOAD, state ? 2 : 4));
                code.add(new VarInsnNode(ALOAD, state ? 3 : 5));
            }
            code.add(classic || submit ? new InsnNode(ICONST_0) : new VarInsnNode(ILOAD, state ? 4 : 6));
            code.add(new MethodInsnNode(INVOKESTATIC, HOOK, "draw",
                    "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;I)V", false));
            render.instructions.insertBefore(pop, code);
            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            owner.accept(writer);
            Wardrobe.names = names;
            return writer.toByteArray();
        }
        return null;
    }
}
