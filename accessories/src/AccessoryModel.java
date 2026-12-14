package fun.tnlauncher.cosmetics;

import static fun.tnlauncher.cosmetics.AccessoryCatalog.*;

import com.google.gson.JsonElement;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;

record AccessoryModel(Identifier texture, String png, List<Bone> roots) {
    record Bone(String part, float[] pivot, float[] rotation, Model.Simple mesh, List<Bone> children, Track[] tracks) {}

    record Track(float duration, float[][] frames) {
        float sample(float time, int axis) {
            float t = time % duration;
            int i = 0;
            while (i + 1 < frames.length && frames[i + 1][0] <= t) i++;
            if (i + 1 == frames.length || t <= frames[i][0]) return frames[i][axis];
            var a = frames[i];
            var b = frames[i + 1];
            return a[axis] + (b[axis] - a[axis]) * ((t - a[0]) / (b[0] - a[0]));
        }
    }

    boolean fits(String slot) {
        for (var root : roots) {
            String part = root.part();
            boolean arm = part.equals("armL") || part.equals("armR");
            boolean allowed = switch (slot) {
                case "head", "face" -> part.equals("head");
                case "chest" -> arm || part.equals("body");
                case "hands" -> arm;
                case "legs", "feet" -> part.equals("legL") || part.equals("legR");
                default -> part.equals("body");
            };
            if (!allowed) return false;
        }
        return true;
    }

    private static float number(JsonElement value) {
        check(value.getAsJsonPrimitive().isNumber());
        float n = value.getAsFloat();
        check(Float.isFinite(n) && Math.abs(n) <= 360);
        return n;
    }

    private static float[] vector(JsonElement value, int length) {
        var array = value.getAsJsonArray();
        check(array.size() == length);
        float[] result = new float[length];
        for (int i = 0; i < length; i++) result[i] = number(array.get(i));
        return result;
    }

    static AccessoryModel parse(byte[] bytes, String hash) throws IOException {
        var model = json(bytes);
        check(model.keySet().equals(Set.of("version", "texture", "bones", "clips")) && integer(model, "version") == 1);
        String png = string(model, "texture");
        var data = Base64.getDecoder().decode(png);
        var header = ByteBuffer.wrap(data);
        check(header.getLong() == 0x89504e470d0a1a0aL && header.getInt() == 13 && header.getInt() == 0x49484452);
        int width = header.getInt(), height = header.getInt();
        check(width > 0 && width <= 256 && height > 0 && height <= 256);
        try (var image = NativeImage.read(data)) {
            check(image.getWidth() == width && image.getHeight() == height);
        }

        Map<String, Bone> bones = new HashMap<>();
        List<Bone> roots = new ArrayList<>();
        int count = 0;
        var list = model.getAsJsonArray("bones");
        check(list.size() > 0 && list.size() <= 16);
        for (var entry : list) {
            var obj = entry.getAsJsonObject();
            check(Set.of("name", "attachTo", "parent", "pivot", "rotation", "cubes").containsAll(obj.keySet()));
            String name = string(obj, "name");
            check(name.matches("[a-zA-Z0-9_-]{1,64}") && !bones.containsKey(name));
            check(obj.has("attachTo") != obj.has("parent"));
            String part = null;
            List<Bone> siblings = roots;
            if (obj.has("parent")) {
                var parent = bones.get(string(obj, "parent"));
                check(parent != null);
                siblings = parent.children();
            } else {
                part = string(obj, "attachTo");
                check(Set.of("head", "body", "armL", "armR", "legL", "legR").contains(part));
            }
            var cubes = new ArrayList<ModelPart.Cube>();
            for (var cube : obj.getAsJsonArray("cubes")) {
                check(++count <= 64);
                var box = cube.getAsJsonObject();
                check(box.keySet().equals(Set.of("from", "size", "uv")));
                var from = vector(box.get("from"), 3);
                var size = vector(box.get("size"), 3);
                var uv = vector(box.get("uv"), 2);
                for (float v : from) check(Math.abs(v) <= 64);
                for (float v : size) check(v > 0 && v <= 64 && v == (int)v);
                for (float v : uv) check(v >= 0 && v == (int)v);
                check(uv[0] + 2 * (size[0] + size[2]) <= width && uv[1] + size[1] + size[2] <= height);
                cubes.add(new ModelPart.Cube((int)uv[0], (int)uv[1], from[0], from[1], from[2],
                    size[0], size[1], size[2], 0, 0, 0, false, width, height, EnumSet.allOf(Direction.class)));
            }
            var pivot = vector(obj.get("pivot"), 3);
            for (float v : pivot) check(Math.abs(v) <= 64);
            var rotation = obj.has("rotation") ? vector(obj.get("rotation"), 3) : new float[3];
            var mesh = cubes.isEmpty() ? null : new Model.Simple(new ModelPart(cubes, Map.of()), RenderTypes::entityCutout);
            var bone = new Bone(part, pivot, rotation, mesh, new ArrayList<>(), new Track[3]);
            bones.put(name, bone);
            siblings.add(bone);
        }
        check(count > 0);
        for (var clip : model.getAsJsonObject("clips").entrySet()) {
            int id = List.of("idle", "walk", "fly").indexOf(clip.getKey());
            var value = clip.getValue().getAsJsonObject();
            check(id >= 0 && value.keySet().equals(Set.of("duration", "tracks")));
            float duration = number(value.get("duration"));
            check(duration >= .01f && duration <= 60 && value.getAsJsonObject("tracks").size() > 0);
            for (var track : value.getAsJsonObject("tracks").entrySet()) {
                var bone = bones.get(track.getKey());
                var keys = track.getValue().getAsJsonArray();
                check(bone != null && keys.size() >= 2 && keys.size() <= 256);
                var frames = new float[keys.size()][];
                for (int i = 0; i < frames.length; i++) {
                    frames[i] = vector(keys.get(i), 4);
                    float t = frames[i][0];
                    check(t >= 0 && t <= duration && (i == 0 || t > frames[i - 1][0]));
                }
                var last = frames[frames.length - 1];
                check(frames[0][0] == 0 && last[0] == duration);
                for (int axis = 1; axis <= 3; axis++) check(frames[0][axis] == last[axis]);
                bone.tracks()[id] = new Track(duration, frames);
            }
        }
        return new AccessoryModel(Identifier.fromNamespaceAndPath("tncosmetics", "accessories/" + hash), png, roots);
    }
}
