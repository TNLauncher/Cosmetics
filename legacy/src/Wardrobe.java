package fun.tnlauncher.legacy;

import java.lang.ref.WeakReference;
import java.lang.reflect.*;
import java.util.*;
import static fun.tnlauncher.legacy.LegacyData.*;

/** The game owns its class loader. Only JDK types cross the agent boundary. */
public final class Wardrobe {
    static volatile Map<String, String> names;
    private static final Map<Object, WeakReference<Object>> players = new WeakHashMap<>();
    private static Wardrobe current;
    private static boolean failed;
    private final Map<String, String> n;
    private final ClassLoader loader;
    private final Map<String, Field> fields = new HashMap<>();
    private final Map<String, Method> methods = new HashMap<>();
    private final Class<?> player, humanoid;
    private final Object minecraft;
    private final Classic classic;
    private final Meshes meshes;
    private WeakReference<Object> world = new WeakReference<>(null);

    public static void capture(Object player, Object state) {
        if (!failed && names != null && (current == null ? isPlayer(player) : current.player.isInstance(player)))
            players.put(state, new WeakReference<>(player));
        else
            players.remove(state);
    }

    private static boolean isPlayer(Object obj) {
        for (Class<?> c = obj.getClass(); c != null; c = c.getSuperclass())
            if (c.getName().replace('.', '/').equals(names.get("player")))
                return true;
        return false;
    }

    public static void draw(Object model, Object subject, Object pose, Object out, int light) {
        if (failed || names == null || model == null)
            return;
        try {
            if (names.containsKey("state")) {
                WeakReference<Object> ref = players.get(subject);
                if (ref == null || ref.get() == null)
                    return;
            } else if (current == null && !isPlayer(subject)) {
                return;
            }
            if (current == null)
                current = new Wardrobe(model.getClass().getClassLoader(), names);
            current.render(model, subject, pose, out, light);
        } catch (Exception | LinkageError incompatible) {
            failed = true;
            LegacyData.reset();
            System.err.println("TN Cosmetics disabled the accessory renderer after an error.");
            incompatible.printStackTrace();
        }
    }

    Class<?> type(String key) throws Exception {
        return Class.forName(n.get(key).replace('/', '.'), false, loader);
    }

    Field field(String owner, String key) throws Exception {
        Field f = type(owner).getDeclaredField(n.get(key));
        if (!Modifier.isPublic(f.getModifiers()))
            f.setAccessible(true);
        fields.put(key, f);
        return f;
    }

    Method method(String owner, String key, Class<?>... args) throws Exception {
        Method m = type(owner).getMethod(n.get(key), args);
        methods.put(key, m);
        return m;
    }

    Method find(String owner, String key, int count) throws Exception {
        for (Method m : type(owner).getMethods()) {
            if (m.getName().equals(n.get(key)) && m.getParameterCount() == count)
                return m;
        }
        throw new NoSuchMethodException(owner + "." + key);
    }

    private Wardrobe(ClassLoader loader, Map<String, String> n) throws Exception {
        this.loader = loader;
        this.n = n;
        player = type("player");
        humanoid = type("humanoid");
        minecraft = method("minecraft", "instance").invoke(null);
        field("minecraft", "world");
        field("minecraft", "self");
        method("entity", "invisible");
        method("human", "spectator");
        method("human", "profile");
        method("entity", "distance", type("entity"));
        method("living", "flying");
        method("living", "equipment", type("slot"));
        method("stack", "empty");
        method("stack", "item");
        field("items", "elytra");
        for (String part : new String[] {"body", "head", "legL", "legR", "armL", "armR"}) field("humanoid", part);
        for (String slot : new String[] {"HEAD", "CHEST", "FEET", "LEGS"}) field("slot", slot);
        for (String k : new String[] {"visible", "x", "y", "z", "rx", "ry", "rz"}) field("part", k);
        if (n.containsKey("light"))
            field("renderState", "light");
        classic = n.containsKey("pose") ? null : new Classic(loader);
        meshes = classic == null ? new Meshes(this, n, minecraft) : null;
    }

    private boolean visible(Object entity, String slot) throws Exception {
        String key;
        switch (slot) {
            case "feet":
                key = "FEET";
                break;
            case "head":
            case "face":
                key = "HEAD";
                break;
            case "legs":
                key = "LEGS";
                break;
            case "chest":
            case "neck":
            case "back":
            case "wings":
                key = "CHEST";
                break;
            default:
                return true;
        }
        Object stack = methods.get("equipment").invoke(entity, fields.get(key).get(null));
        if ((boolean) methods.get("empty").invoke(stack))
            return true;
        return (slot.equals("back") || slot.equals("wings"))
                && methods.get("item").invoke(stack) != fields.get("elytra").get(null);
    }

    private List<Worn> outfit(Object p, Object self) throws Exception {
        Object profile = methods.get("profile").invoke(p);
        if (!methods.containsKey("id")) {
            try {
                methods.put("id", profile.getClass().getMethod("getId"));
            } catch (NoSuchMethodException record) {
                methods.put("id", profile.getClass().getMethod("id"));
            }
        }
        return LegacyData.get(Skins.name(profile), (UUID) methods.get("id").invoke(profile), p == self);
    }

    public static boolean coversCape(Object state) {
        Wardrobe w = current;
        if (w == null || failed)
            return false;
        try {
            Object p = state;
            if (w.n.containsKey("state")) {
                WeakReference<Object> ref = players.get(state);
                if (ref == null)
                    return false;
                p = ref.get();
            }
            Object self = w.fields.get("self").get(w.minecraft);
            if (!w.player.isInstance(p) || self == null || w.world.get() != w.fields.get("world").get(w.minecraft)
                    || (double) w.methods.get("distance").invoke(p, self) > 4096)
                return false;
            for (Worn item : w.outfit(p, self))
                if (item.slot.equals("back") || item.slot.equals("wings"))
                    return w.visible(p, item.slot);
        } catch (Exception | LinkageError unavailable) {
            return false;
        }
        return false;
    }

    private void render(Object model, Object state, Object pose, Object out, int light) throws Exception {
        if (!humanoid.isInstance(model))
            return;
        Object p = n.containsKey("state") ? players.get(state).get() : state;
        if (!player.isInstance(p))
            return;
        Object level = fields.get("world").get(minecraft), self = fields.get("self").get(minecraft);
        if (world.get() != level) {
            LegacyData.reset();
            if (classic != null)
                classic.close();
            else
                meshes.clear();
            world = new WeakReference<>(level);
        }
        if (level == null || self == null || (boolean) methods.get("invisible").invoke(p)
                || (boolean) methods.get("spectator").invoke(p))
            return;
        double distance = (double) methods.get("distance").invoke(p, self);
        if (distance > 4096)
            return;
        List<Worn> items = outfit(p, self);
        if (items.isEmpty())
            return;
        if (n.containsKey("light")) {
            light = fields.get("light").getInt(state);
            meshes.animate.invoke(model, state);
        }
        float walk = Math.min(1, Math.abs(fields.get("rx").getFloat(fields.get("legL").get(model))));
        float fly = (boolean) methods.get("flying").invoke(p) ? 1 : 0;
        float seconds = distance > 1024 ? -1 : (System.nanoTime() % 3600000000000L) / 1e9f;
        for (Worn worn : items) {
            if (!visible(p, worn.slot))
                continue;
            for (Bone bone : worn.model.roots) {
                Object part = fields.get(bone.part).get(model);
                if (!fields.get("visible").getBoolean(part))
                    continue;
                if (classic != null)
                    classic.draw(worn, bone, vector(part, ""), vector(part, "r"), seconds, walk, fly);
                else
                    meshes.draw(model, part, pose, out, light, worn, bone, seconds, walk, fly);
            }
        }
    }

    private float[] vector(Object p, String prefix) throws Exception {
        return new float[] {fields.get(prefix + "x").getFloat(p), fields.get(prefix + "y").getFloat(p),
                fields.get(prefix + "z").getFloat(p)};
    }
}
