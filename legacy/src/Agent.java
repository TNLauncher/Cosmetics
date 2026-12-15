package fun.tnlauncher.legacy;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Decorate skin lookup and player rendering. Never change authentication or player identity. */
public final class Agent implements ClassFileTransformer {
    private final Bindings bindings;

    public Agent() { this(System.getProperty("tncosmetics.game", "")); }
    public Agent(String game) { bindings = new Bindings(game); }

    private static final String SESSION = "com/mojang/authlib/minecraft/MinecraftSessionService";
    private static final String PROFILE = "com/mojang/authlib/GameProfile";
    private static final String HOOK = "fun/tnlauncher/legacy/Skins";
    private static final String FUTURE = "Ljava/util/concurrent/CompletableFuture;";
    private static final String OBJ = "Ljava/lang/Object;";

    public static void premain(String args, Instrumentation instrumentation) {
        if (!Boolean.getBoolean("tncosmetics.disabled")) instrumentation.addTransformer(new Agent());
    }

    @Override public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] bytes) {
        if (name == null || (name.contains("/") && !name.startsWith("net/minecraft/"))) return null;
        // Mojang names, intermediary names and obfuscated names differ. Authlib calls stay stable.
        ClassReader reader = new ClassReader(bytes);
        if (bindings.targets(name)) return bindings.transform(reader);
        char[] chars = new char[reader.getMaxStringLength()];
        for (int i = 1; i < reader.getItemCount(); i++) {
            int offset = reader.getItem(i);
            if (offset > 0 && reader.readByte(offset - 1) == 7 && SESSION.equals(reader.readUTF8(offset, chars))) {
                return transformSkin(reader);
            }
        }
        return null;
    }

    private static byte[] transformSkin(ClassReader reader) {
        ClassNode owner = new ClassNode();
        reader.accept(owner, 0);
        for (MethodNode m : owner.methods) {
            for (AbstractInsnNode node : m.instructions) {
                if (!(node instanceof MethodInsnNode)) continue;
                MethodInsnNode call = (MethodInsnNode) node;
                if (!call.owner.equals(SESSION)) continue;
                if (call.name.equals("getTextures") && call.desc.equals("(L"+PROFILE+";Z)Ljava/util/Map;")
                        && (m.desc.endsWith(")V") || m.desc.startsWith("(L"+SESSION+";L"+PROFILE+";)"))) {
                    // 1.12.2–1.20.2. Only the background task, never the synchronous skull cache.
                    int flag = m.maxLocals++;
                    InsnList code = new InsnList();
                    code.add(new VarInsnNode(ISTORE, flag));
                    code.add(new InsnNode(SWAP));
                    code.add(new InsnNode(DUP_X1));
                    code.add(new MethodInsnNode(INVOKESTATIC, HOOK, "prefer", "("+OBJ+OBJ+")"+OBJ, false));
                    code.add(new TypeInsnNode(CHECKCAST, PROFILE));
                    code.add(new VarInsnNode(ILOAD, flag));
                    m.instructions.insertBefore(call, code);
                } else if (call.name.equals("getPackedTextures") && m.desc.equals("(L"+PROFILE+";)"+FUTURE)
                        && (m.access & ACC_STATIC) == 0) {
                    // 1.20.3+. Keep the original future as fallback, including on texture download errors.
                    AbstractInsnNode end = call.getNext();
                    while (end != null && end.getOpcode() != ARETURN && !(end instanceof FrameNode)) end = end.getNext();
                    if (end == null || end.getOpcode() != ARETURN) return null;
                    int session = m.maxLocals++;
                    InsnList save = new InsnList();
                    save.add(new InsnNode(DUP2));
                    save.add(new InsnNode(POP));
                    save.add(new VarInsnNode(ASTORE, session));
                    m.instructions.insertBefore(call, save);
                    InsnList code = new InsnList();
                    code.add(new VarInsnNode(ALOAD, 0));
                    code.add(new VarInsnNode(ALOAD, 1));
                    code.add(new VarInsnNode(ALOAD, session));
                    code.add(new LdcInsnNode(new Handle(H_INVOKEVIRTUAL, owner.name, m.name, m.desc, false)));
                    code.add(new MethodInsnNode(INVOKESTATIC, HOOK, "lookup",
                        "("+FUTURE+OBJ+OBJ+OBJ+"Ljava/lang/invoke/MethodHandle;)"+FUTURE, false));
                    m.instructions.insertBefore(end, code);
                } else continue;
                ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
                owner.accept(writer);
                return writer.toByteArray();
            }
        }
        return null;
    }
}
