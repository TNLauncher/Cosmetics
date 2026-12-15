package fun.tnlauncher.cosmetics;

import java.lang.instrument.*;
import java.security.ProtectionDomain;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Vanilla has no Mixin loader. Install the same four hooks using the game's named classes. */
public final class Vanilla implements ClassFileTransformer {
    private static final String PKG = "fun/tnlauncher/cosmetics/";
    private static final String CLIENT = "net/minecraft/client/Minecraft";
    private static final String PLAYER = "net/minecraft/client/multiplayer/PlayerInfo";
    private static final String RENDERER = "net/minecraft/client/renderer/entity/player/AvatarRenderer";
    private static final String STATE = "net/minecraft/client/renderer/entity/state/AvatarRenderState";
    private static final String FRAME = "L" + PKG + "AccessoryLayer$Frame;";
    private static final String EXTRACT = "(Lnet/minecraft/world/entity/Avatar;L" + STATE + ";F)V";
    private static final String SUPPLIER = "Ljava/util/function/Supplier;";

    public static void premain(String args, Instrumentation inst) {
        if (!Boolean.getBoolean("tncosmetics.disabled"))
            inst.addTransformer(new Vanilla());
    }

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] bytes) {
        if (!CLIENT.equals(name) && !PLAYER.equals(name) && !RENDERER.equals(name) && !STATE.equals(name))
            return null;
        ClassReader reader = new ClassReader(bytes);
        ClassNode c = new ClassNode();
        reader.accept(c, 0);
        if (STATE.equals(name)) {
            c.interfaces.add(PKG + "AccessoryLayer$State");
            c.fields.add(new FieldNode(ACC_PRIVATE, "tncosmetics$frame", FRAME, null, null));
            MethodNode get = new MethodNode(ACC_PUBLIC, "tncosmetics$get", "()" + FRAME, null, null);
            get.visitVarInsn(ALOAD, 0);
            get.visitFieldInsn(GETFIELD, STATE, "tncosmetics$frame", FRAME);
            get.visitInsn(ARETURN);
            c.methods.add(get);
            MethodNode set = new MethodNode(ACC_PUBLIC, "tncosmetics$set", "(" + FRAME + ")V", null, null);
            set.visitVarInsn(ALOAD, 0);
            set.visitVarInsn(ALOAD, 1);
            set.visitFieldInsn(PUTFIELD, STATE, "tncosmetics$frame", FRAME);
            set.visitInsn(RETURN);
            c.methods.add(set);
        } else
            for (MethodNode m : c.methods) {
                if (CLIENT.equals(name)
                        && (m.name.equals("clearClientLevel") || m.name.equals("setLevel")
                                || m.name.equals("disconnect") && m.desc.endsWith(";ZZ)V")))
                    m.instructions.insert(client("reset"));
                for (AbstractInsnNode n : m.instructions) {
                    if (PLAYER.equals(name) && m.name.equals("createSkinLookup") && n.getOpcode() == ARETURN) {
                        InsnList code = new InsnList();
                        code.add(new VarInsnNode(ALOAD, 0));
                        code.add(new MethodInsnNode(INVOKESTATIC, PKG + "Vanilla", "skins",
                                "(" + SUPPLIER + "Lcom/mojang/authlib/GameProfile;)" + SUPPLIER, false));
                        m.instructions.insertBefore(n, code);
                    }
                    if (n.getOpcode() != RETURN)
                        continue;
                    if (CLIENT.equals(name) && m.name.equals("tick"))
                        m.instructions.insertBefore(n, client("tick"));
                    if (!RENDERER.equals(name))
                        continue;
                    InsnList code = new InsnList();
                    if (m.name.equals("<init>") && m.desc.endsWith("$Context;Z)V")) {
                        code.add(new VarInsnNode(ALOAD, 0));
                        code.add(new TypeInsnNode(NEW, PKG + "AccessoryLayer"));
                        code.add(new InsnNode(DUP));
                        code.add(new VarInsnNode(ALOAD, 0));
                        code.add(new VarInsnNode(ILOAD, 2));
                        code.add(new MethodInsnNode(INVOKESPECIAL, PKG + "AccessoryLayer", "<init>",
                                "(Lnet/minecraft/client/renderer/entity/RenderLayerParent;Z)V", false));
                        code.add(new MethodInsnNode(INVOKEVIRTUAL, RENDERER, "addLayer",
                                "(Lnet/minecraft/client/renderer/entity/layers/RenderLayer;)Z", false));
                        code.add(new InsnNode(POP));
                    } else if (m.name.equals("extractRenderState") && m.desc.equals(EXTRACT)) {
                        code.add(new VarInsnNode(ALOAD, 1));
                        code.add(new VarInsnNode(ALOAD, 2));
                        code.add(new VarInsnNode(FLOAD, 3));
                        code.add(new MethodInsnNode(INVOKESTATIC, PKG + "AccessoryLayer", "extract", EXTRACT, false));
                    }
                    m.instructions.insertBefore(n, code);
                }
            }
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        c.accept(writer);
        return writer.toByteArray();
    }

    private static InsnList client(String action) {
        InsnList code = new InsnList();
        code.add(new VarInsnNode(ALOAD, 0));
        code.add(new MethodInsnNode(INVOKESTATIC, PKG + "Accessories", action, "(L" + CLIENT + ";)V", false));
        return code;
    }

    public static java.util.function.Supplier<net.minecraft.world.entity.player.PlayerSkin> skins(
            java.util.function.Supplier<net.minecraft.world.entity.player.PlayerSkin> original,
            com.mojang.authlib.GameProfile profile) {
        var client = net.minecraft.client.Minecraft.getInstance();
        return client.hasSingleplayerServer() ? original : TNSkins.lookup(client, profile, original);
    }
}
