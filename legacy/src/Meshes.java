package fun.tnlauncher.legacy;

import java.io.ByteArrayInputStream;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.Supplier;
import static fun.tnlauncher.legacy.LegacyData.*;

/** Use Minecraft's own model parts, texture manager and vertex pipeline from 1.15 onward. */
final class Meshes {
    private final Map<Model, Object> textures = new IdentityHashMap<>();
    private final Map<Bone, Object> parts = new IdentityHashMap<>();
    private final Object manager;
    private final Method register, release, read, identifier, cutout, buffer, render, submit;
    private final Method push, pop, translate, transform, root;
    final Method animate;
    private final Constructor<?> cube, part, dynamic, location;
    private final Field cubes, rx, ry, rz;
    private final Set<?> faces;

    Meshes(Wardrobe api, Map<String, String> n, Object client) throws Exception {
        Class<?> pose = api.type("pose"), resource = api.type("resource"), image = api.type("image");
        manager = api.method("minecraft", "manager").invoke(client);
        register = api.method("textures", "register", resource, api.type("abstractTexture"));
        release = api.method("textures", "release", resource);
        read = api.method("image", "read", java.io.InputStream.class);
        identifier =
                n.containsKey("identifier") ? api.method("resource", "identifier", String.class, String.class) : null;
        location = identifier == null ? resource.getConstructor(String.class, String.class) : null;
        Constructor<?> texture;
        try {
            texture = api.type("dynamic").getConstructor(image);
        } catch (NoSuchMethodException newer) {
            texture = api.type("dynamic").getConstructor(Supplier.class, image);
        }
        dynamic = texture;
        cutout = api.method("types", "cutout", resource);
        push = api.method("pose", "push");
        pop = api.method("pose", "pop");
        translate = api.method("pose", "translate", double.class, double.class, double.class);
        transform = api.method("part", "transform", pose);
        root = n.containsKey("root") ? api.method("baseModel", "root") : null;
        submit = n.containsKey("submit") ? api.find("collector", "submit", 11) : null;
        animate = submit != null ? api.method("baseModel", "animate", Object.class) : null;
        buffer = submit == null ? api.method("buffer", "getBuffer", cutout.getReturnType()) : null;
        if (submit == null) {
            Class<?> vc = api.type("consumer");
            Method draw;
            try {
                draw = api.method("part", "draw", pose, vc, int.class, int.class, int.class);
            } catch (NoSuchMethodException old) {
                draw = api.method("part", "draw", pose, vc, int.class, int.class, float.class, float.class, float.class,
                        float.class);
            }
            render = draw;
        } else
            render = null;
        rx = api.field("part", "rx");
        ry = api.field("part", "ry");
        rz = api.field("part", "rz");
        cubes = n.containsKey("cubes") ? api.field("part", "cubes") : null;
        part = cubes == null ? api.type("part").getConstructor(List.class, Map.class)
                             : api.type("part").getConstructor(int.class, int.class, int.class, int.class);
        cube = Arrays.stream(api.type("cube").getConstructors())
                .filter(c -> c.getParameterCount() == 14 ||
                        (c.getParameterCount() == 15 && c.getParameterTypes()[14] == Set.class))
                .findFirst().orElseThrow(NoSuchMethodException::new);
        faces = new HashSet<>(Arrays.asList(api.type("direction").getEnumConstants()));
    }

    void clear() throws Exception {
        for (Object id : textures.values()) release.invoke(manager, id);
        parts.clear();
        textures.clear();
    }

    private Object texture(Model model) throws Exception {
        Object id = textures.get(model);
        if (id != null)
            return id;
        String path = "accessories/" + model.hash;
        id = identifier != null ? identifier.invoke(null, "tncosmetics", path)
                                : location.newInstance("tncosmetics", path);
        Object image = read.invoke(null, new ByteArrayInputStream(model.png));
        Object handle = dynamic.getParameterCount() == 1 ? dynamic.newInstance(image)
                                                         : dynamic.newInstance((Supplier<String>) () -> path, image);
        register.invoke(manager, id, handle);
        textures.put(model, id);
        return id;
    }

    @SuppressWarnings("unchecked")
    private Object bake(Model model, Bone bone) throws Exception {
        Object mesh = parts.get(bone);
        if (mesh != null)
            return mesh;
        int w = model.image.getWidth(), h = model.image.getHeight();
        List<Object> boxes = new ArrayList<>();
        for (Cube c : bone.cubes) {
            Object[] args = {(int) c.uv[0], (int) c.uv[1], c.from[0] - bone.pivot[0], c.from[1] - bone.pivot[1],
                    c.from[2] - bone.pivot[2], c.size[0], c.size[1], c.size[2], 0f, 0f, 0f, false, (float) w, (float) h,
                    faces};
            boxes.add(cube.newInstance(Arrays.copyOf(args, cube.getParameterCount())));
        }
        if (cubes == null)
            mesh = part.newInstance(boxes, Collections.emptyMap());
        else {
            mesh = part.newInstance(w, h, 0, 0);
            ((List<Object>) cubes.get(mesh)).addAll(boxes);
        }
        parts.put(bone, mesh);
        return mesh;
    }

    void draw(Object model, Object limb, Object pose, Object out, int light, Worn item, Bone bone, float seconds,
            float walk, float fly) throws Exception {
        Object type = cutout.invoke(null, texture(item.model));
        Object vertices = submit == null ? buffer.invoke(out, type) : out;
        push.invoke(pose);
        try {
            if (root != null)
                transform.invoke(root.invoke(model), pose);
            transform.invoke(limb, pose);
            bone(pose, vertices, light, type, item, bone, seconds, walk, fly);
        } finally {
            pop.invoke(pose);
        }
    }

    private void bone(Object pose, Object out, int light, Object type, Worn item, Bone bone, float seconds, float walk,
            float fly) throws Exception {
        Object mesh = bake(item.model, bone);
        float[] r = bone.sample(seconds, walk, fly), p = bone.pivot;
        translate.invoke(pose, p[0] / 16d, p[1] / 16d, p[2] / 16d);
        // Keep submitted parts immutable. Some versions consume them only at the end of the frame.
        Object rotation = rotationPart();
        rx.setFloat(rotation, r[0]);
        ry.setFloat(rotation, r[1]);
        rz.setFloat(rotation, r[2]);
        transform.invoke(rotation, pose);
        if (!bone.cubes.isEmpty()) {
            int color = item.color;
            if (submit != null)
                submit.invoke(out, mesh, pose, type, light, 655360, null, false, false, color, null, 0);
            else if (render.getParameterCount() == 5)
                render.invoke(mesh, pose, out, light, 655360, color);
            else
                render.invoke(mesh, pose, out, light, 655360, ((color >> 16) & 255) / 255f, ((color >> 8) & 255) / 255f,
                        (color & 255) / 255f, 1f);
        }
        if (!bone.children.isEmpty())
            translate.invoke(pose, -p[0] / 16d, -p[1] / 16d, -p[2] / 16d);
        for (Bone child : bone.children) {
            push.invoke(pose);
            try {
                bone(pose, out, light, type, item, child, seconds, walk, fly);
            } finally {
                pop.invoke(pose);
            }
        }
    }

    private Object rotation;
    private Object rotationPart() throws Exception {
        if (rotation == null)
            rotation = cubes == null ? part.newInstance(Collections.emptyList(), Collections.emptyMap())
                                     : part.newInstance(16, 16, 0, 0);
        return rotation;
    }
}
