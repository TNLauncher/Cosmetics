package fun.tnlauncher.legacy;

import static fun.tnlauncher.legacy.LegacyCatalog.*;

import com.google.gson.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Per-world, asynchronous accessory lookups. The render thread only reads completed results. */
final class LegacyData {
    private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9_]{3,16}");
    private static final boolean HIDE_OTHERS = Boolean.getBoolean("tncosmetics.hideOtherAccessories");
    private static final String PROFILE = System.getProperty("tncosmetics.profile", "");
    private static final UUID LOCAL = PROFILE.matches("[a-fA-F0-9]{32}") ? Skins.uuid(PROFILE) : null;
    private static final Path CACHE = Paths.get("tncosmetics", "accessories");
    private static LegacyData current;

    private static final class Entry {
        final long created = System.nanoTime();
        volatile List<Worn> items = Collections.emptyList();
    }

    private final Map<Object, Entry> players = new LinkedHashMap<>(512, .75f, true);
    private final Map<String, Model> models = new HashMap<>();
    private final ThreadPoolExecutor workers =
            new ThreadPoolExecutor(3, 3, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(128), task -> {
                Thread thread = new Thread(task, "TN Accessories");
                thread.setDaemon(true);
                return thread;
            });
    private LegacyCatalog catalog;

    static synchronized void reset() {
        if (current != null)
            current.workers.shutdownNow();
        current = null;
    }

    static synchronized List<Worn> get(String name, UUID id, boolean self) {
        if (!self && HIDE_OTHERS || name == null || !NAME.matcher(name).matches())
            return Collections.emptyList();
        if (current == null)
            current = new LegacyData();
        return current.lookup(name, self ? (LOCAL == null ? id : LOCAL) : null);
    }

    private List<Worn> lookup(String name, UUID localId) {
        Object key = localId == null ? name : localId;
        Entry old = players.get(key);
        if (old != null && System.nanoTime() - old.created < TimeUnit.MINUTES.toNanos(2))
            return old.items;
        if (workers.getQueue().remainingCapacity() == 0)
            return Collections.emptyList();
        Entry next = new Entry();
        if (players.size() >= 512)
            players.remove(players.keySet().iterator().next());
        players.put(key, next);
        workers.execute(() -> {
            try {
                UUID id = localId != null ? localId : Skins.find(name);
                if (id == null || workers.isShutdown())
                    return;
                byte[] bytes = LegacyCatalog.get("players/" + id.toString().replace("-", "") + "/accessories", 8192);
                JsonObject chosen = json(bytes).getAsJsonObject("accessories");
                if (chosen.size() != 0 && !workers.isShutdown())
                    next.items = select(chosen, index(), CACHE);
            } catch (Exception unavailable) {
            } // Empty until the entry expires or the world changes.
        });
        return next.items;
    }

    private synchronized LegacyCatalog index() throws Exception {
        if (catalog == null)
            catalog = LegacyCatalog.load(CACHE);
        return catalog;
    }

    static final class Worn {
        final String slot;
        final Model model;
        final int color;

        Worn(String slot, Model model, int color) {
            this.slot = slot;
            this.model = model;
            this.color = color;
        }
    }

    List<Worn> select(JsonObject selection, LegacyCatalog index, Path cache) {
        List<Worn> ready = new ArrayList<>();
        for (Map.Entry<String, JsonElement> entry : selection.entrySet()) {
            if (workers.isShutdown())
                break;
            try {
                JsonObject chosen = entry.getValue().getAsJsonObject();
                Item item = index.items.get(string(chosen, "id"));
                String slot = entry.getKey();
                if (item == null || !slot.equals(item.slot))
                    continue;
                if ((slot.equals("back") && selection.has("wings")) || (slot.equals("wings") && selection.has("back"))
                        || !Collections.disjoint(item.conflicts, selection.keySet()))
                    continue;
                int color = item.color(chosen);
                Model model;
                synchronized (models) {
                    if (!models.containsKey(item.hash) && models.size() < 128) {
                        models.put(item.hash, null);
                        models.put(item.hash, item.loadModel(cache));
                    }
                    model = models.get(item.hash);
                }
                if (model != null && model.fits(slot))
                    ready.add(new Worn(slot, model, color));
            } catch (Exception invalid) {
            } // A single missing or retired item must not hide valid ones.
        }
        return Collections.unmodifiableList(ready);
    }

    private static float[] vector(JsonElement value, int length) {
        JsonArray array = value.getAsJsonArray();
        check(array.size() == length);
        float[] result = new float[length];
        for (int i = 0; i < length; i++) result[i] = number(array.get(i));
        return result;
    }

    private static float number(JsonElement value) {
        check(value.getAsJsonPrimitive().isNumber());
        float n = value.getAsFloat();
        check(Float.isFinite(n) && Math.abs(n) <= 360);
        return n;
    }

    static final class Cube {
        final float[] from, size, uv;

        Cube(JsonObject box, int width, int height) {
            check(box.keySet().equals(keys("from", "size", "uv")));
            from = vector(box.get("from"), 3);
            size = vector(box.get("size"), 3);
            uv = vector(box.get("uv"), 2);
            for (float v : from) check(Math.abs(v) <= 64);
            for (float v : size) check(v > 0 && v <= 64 && v == (int) v);
            for (float v : uv) check(v >= 0 && v == (int) v);
            check(uv[0] + 2 * (size[0] + size[2]) <= width && uv[1] + size[1] + size[2] <= height);
        }
    }

    private static final class Track {
        final float[][] frames;
        final float duration;

        Track(float duration, JsonArray points) {
            this.duration = duration;
            check(points.size() >= 2 && points.size() <= 256);
            frames = new float[points.size()][];
            for (int i = 0; i < frames.length; i++) {
                frames[i] = vector(points.get(i), 4);
                float t = frames[i][0];
                check(t >= 0 && t <= duration && (i == 0 || t > frames[i - 1][0]));
            }
            float[] last = frames[frames.length - 1];
            check(frames[0][0] == 0 && last[0] == duration);
            for (int axis = 1; axis <= 3; axis++) check(frames[0][axis] == last[axis]);
        }

        void add(float[] result, float seconds, float weight) {
            float t = seconds % duration;
            int i = 0;
            while (i + 2 < frames.length && frames[i + 1][0] <= t) i++;
            float[] a = frames[i], b = frames[i + 1];
            float mix = (t - a[0]) / (b[0] - a[0]);
            for (int j = 1; j <= 3; j++) result[j - 1] += weight * (a[j] + (b[j] - a[j]) * mix);
        }
    }

    static final class Bone {
        final String part;
        final float[] pivot, rotation;
        final List<Cube> cubes = new ArrayList<>();
        final List<Bone> children = new ArrayList<>();
        private final Track[] tracks = new Track[3];

        Bone(String part, JsonObject obj) {
            this.part = part;
            pivot = vector(obj.get("pivot"), 3);
            for (float v : pivot) check(Math.abs(v) <= 64);
            rotation = obj.has("rotation") ? vector(obj.get("rotation"), 3) : new float[3];
        }

        float[] sample(float seconds, float walk, float fly) {
            float[] result = rotation.clone();
            if (seconds >= 0) {
                if (tracks[0] != null)
                    tracks[0].add(result, seconds, (1 - fly) * (1 - walk));
                if (tracks[1] != null)
                    tracks[1].add(result, seconds, (1 - fly) * walk);
                if (tracks[2] != null)
                    tracks[2].add(result, seconds, fly);
            }
            for (int i = 0; i < 3; i++) result[i] = (float) Math.toRadians(result[i]);
            return result;
        }
    }

    static final class Model {
        final String hash;
        final BufferedImage image;
        final byte[] png;
        final List<Bone> roots = new ArrayList<>();

        Model(byte[] bytes, String hash) throws IOException {
            this.hash = hash;
            JsonObject model = json(bytes);
            check(model.keySet().equals(keys("version", "texture", "bones", "clips"))
                    && integer(model, "version") == 1);
            byte[] data = Base64.getDecoder().decode(string(model, "texture"));
            png = data;
            ByteBuffer header = ByteBuffer.wrap(data);
            check(header.getLong() == 0x89504e470d0a1a0aL && header.getInt() == 13 && header.getInt() == 0x49484452);
            int width = header.getInt(), height = header.getInt();
            check(width > 0 && width <= 256 && height > 0 && height <= 256);
            image = ImageIO.read(new MemoryCacheImageInputStream(new ByteArrayInputStream(data)));
            check(image != null && image.getWidth() == width && image.getHeight() == height);

            Map<String, Bone> bones = new HashMap<>();
            int count = 0;
            JsonArray list = model.getAsJsonArray("bones");
            check(list.size() > 0 && list.size() <= 16);
            for (JsonElement entry : list) {
                JsonObject obj = entry.getAsJsonObject();
                check(keys("name", "attachTo", "parent", "pivot", "rotation", "cubes").containsAll(obj.keySet()));
                String name = string(obj, "name");
                check(name.matches("[a-zA-Z0-9_-]{1,64}") && !bones.containsKey(name));
                check(obj.has("attachTo") != obj.has("parent"));
                String part = null;
                List<Bone> siblings = roots;
                if (obj.has("parent")) {
                    Bone parent = bones.get(string(obj, "parent"));
                    check(parent != null);
                    siblings = parent.children;
                } else {
                    part = string(obj, "attachTo");
                    check(keys("head", "body", "armL", "armR", "legL", "legR").contains(part));
                }
                Bone bone = new Bone(part, obj);
                for (JsonElement cube : obj.getAsJsonArray("cubes")) {
                    check(++count <= 64);
                    bone.cubes.add(new Cube(cube.getAsJsonObject(), width, height));
                }
                bones.put(name, bone);
                siblings.add(bone);
            }
            check(count > 0);
            for (Map.Entry<String, JsonElement> clip : model.getAsJsonObject("clips").entrySet()) {
                int id = Arrays.asList("idle", "walk", "fly").indexOf(clip.getKey());
                JsonObject value = clip.getValue().getAsJsonObject();
                check(id >= 0 && value.keySet().equals(keys("duration", "tracks")));
                float duration = number(value.get("duration"));
                check(duration >= .01f && duration <= 60 && value.getAsJsonObject("tracks").size() > 0);
                for (Map.Entry<String, JsonElement> track : value.getAsJsonObject("tracks").entrySet()) {
                    Bone bone = bones.get(track.getKey());
                    check(bone != null);
                    bone.tracks[id] = new Track(duration, track.getValue().getAsJsonArray());
                }
            }
        }

        boolean fits(String slot) {
            for (Bone root : roots) {
                String part = root.part;
                boolean arm = part.equals("armL") || part.equals("armR");
                switch (slot) {
                    case "head":
                    case "face":
                        if (!part.equals("head"))
                            return false;
                        break;
                    case "chest":
                        if (!arm && !part.equals("body"))
                            return false;
                        break;
                    case "hands":
                        if (!arm)
                            return false;
                        break;
                    case "legs":
                    case "feet":
                        if (!part.equals("legL") && !part.equals("legR"))
                            return false;
                        break;
                    default:
                        if (!part.equals("body"))
                            return false;
                }
            }
            return true;
        }
    }
}
