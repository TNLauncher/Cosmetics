package fun.tnlauncher.legacy;

import java.lang.reflect.Method;
import java.nio.*;
import java.util.*;
import static fun.tnlauncher.legacy.LegacyData.*;

/** The 1.12–1.14 player renderer uses the fixed-function matrix stack (LWJGL 2 or 3). */
final class Classic {
    private final Map<Model, Integer> textures = new IdentityHashMap<>();
    private final Map<String, Method> gl = new HashMap<>();
    private final Class<?> api;

    Classic(ClassLoader loader) throws Exception {
        api = Class.forName("org.lwjgl.opengl.GL11", false, loader);
    }

    private Object call(String name, Object... args) throws Exception {
        Method method = gl.get(name);
        if (method == null) {
            Class<?>[] types = new Class<?>[args.length];
            for (int i = 0; i < types.length; i++)
                types[i] = args[i] instanceof Integer ? int.class
                        : args[i] instanceof Float    ? float.class
                                                      : ByteBuffer.class;
            method = api.getMethod("gl" + name, types);
            gl.put(name, method);
        }
        return method.invoke(null, args);
    }

    void close() throws Exception {
        for (int id : textures.values()) call("DeleteTextures", id);
        textures.clear();
    }

    private void bind(Model model) throws Exception {
        Integer id = textures.get(model);
        if (id != null) {
            call("BindTexture", 3553, id);
            return;
        }
        int w = model.image.getWidth(), h = model.image.getHeight();
        ByteBuffer pixels = ByteBuffer.allocateDirect(w * h * 4);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int argb = model.image.getRGB(x, y);
                pixels.putInt(Integer.rotateLeft(argb, 8));
            }
        pixels.flip();
        id = (int) call("GenTextures");
        textures.put(model, id);
        call("BindTexture", 3553, id);
        call("TexParameteri", 3553, 10241, 9728);
        call("TexParameteri", 3553, 10240, 9728);
        call("TexImage2D", 3553, 0, 6408, w, h, 0, 6408, 5121, pixels);
    }

    void draw(Worn worn, Bone bone, float[] xyz, float[] radians, float seconds, float walk, float fly)
            throws Exception {
        call("PushAttrib", 0x00040001 | 0x2000 | 0x1000);
        call("PushMatrix");
        try {
            call("Enable", 3553);
            call("Disable", 2884);
            call("Enable", 32826);
            bind(worn.model);
            int c = worn.color;
            call("Color4f", ((c >> 16) & 255) / 255f, ((c >> 8) & 255) / 255f, (c & 255) / 255f, 1f);
            call("Scalef", .0625f, .0625f, .0625f);
            call("Translatef", xyz[0], xyz[1], xyz[2]);
            rotate(radians);
            drawBone(worn.model, bone, seconds, walk, fly);
        } finally {
            call("PopMatrix");
            call("PopAttrib");
        }
    }

    private void rotate(float[] r) throws Exception {
        for (int i = 2; i >= 0; i--)
            if (r[i] != 0)
                call("Rotatef", (float) Math.toDegrees(r[i]), i == 0 ? 1f : 0f, i == 1 ? 1f : 0f, i == 2 ? 1f : 0f);
    }

    private void drawBone(Model model, Bone bone, float seconds, float walk, float fly) throws Exception {
        float[] p = bone.pivot;
        call("Translatef", p[0], p[1], p[2]);
        rotate(bone.sample(seconds, walk, fly));
        call("Translatef", -p[0], -p[1], -p[2]);
        call("Begin", 7);
        try {
            for (Cube c : bone.cubes) {
                float u = c.uv[0], v = c.uv[1], w = c.size[0], h = c.size[1], d = c.size[2];
                face(model, c, 5, 4, 0, 1, u + d, v, u + d + w, v + d);
                face(model, c, 2, 3, 7, 6, u + d + w, v + d, u + d + w + w, v);
                face(model, c, 0, 4, 7, 3, u, v + d, u + d, v + d + h);
                face(model, c, 1, 0, 3, 2, u + d, v + d, u + d + w, v + d + h);
                face(model, c, 5, 1, 2, 6, u + d + w, v + d, u + d + w + d, v + d + h);
                face(model, c, 4, 5, 6, 7, u + d + w + d, v + d, u + d + w + d + w, v + d + h);
            }
        } finally {
            call("End");
        }
        for (Bone child : bone.children) {
            call("PushMatrix");
            try {
                drawBone(model, child, seconds, walk, fly);
            } finally {
                call("PopMatrix");
            }
        }
    }

    private static final int[][] CORNERS = {
            {0, 0, 0}, {1, 0, 0}, {1, 1, 0}, {0, 1, 0}, {0, 0, 1}, {1, 0, 1}, {1, 1, 1}, {0, 1, 1}};
    private void face(Model model, Cube cube, int a, int b, int c, int d, float u, float v, float u2, float v2)
            throws Exception {
        int[] p = CORNERS[a], q = CORNERS[b], r = CORNERS[d];
        float x = q[0] - p[0], y = q[1] - p[1], z = q[2] - p[2], i = r[0] - p[0], j = r[1] - p[1], k = r[2] - p[2];
        call("Normal3f", y * k - z * j, z * i - x * k, x * j - y * i);
        int n = 0;
        for (int corner : new int[] {a, b, c, d}) {
            call("TexCoord2f", (n == 0 || n == 3 ? u2 : u) / model.image.getWidth(),
                    (n < 2 ? v : v2) / model.image.getHeight());
            int[] pt = CORNERS[corner];
            call("Vertex3f", cube.from[0] + pt[0] * cube.size[0], cube.from[1] + pt[1] * cube.size[1],
                    cube.from[2] + pt[2] * cube.size[2]);
            n++;
        }
    }
}
