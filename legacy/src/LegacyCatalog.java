package fun.tnlauncher.legacy;

import com.google.gson.*;
import com.google.gson.stream.*;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.bouncycastle.math.ec.rfc8032.Ed25519;

/** Signed TN accessory catalog for the bootstrap class loader, including Java 8. */
final class LegacyCatalog {
    private static final int LIMIT = 1024 * 1024;
    private static final Set<String> SLOTS = keys(
            "head", "face", "neck", "chest", "back", "wings", "hands", "waist", "legs", "feet", "tail", "shoulders", "pets");
    private static final byte[] ED25519_PREFIX = Base64.getDecoder().decode("MCowBQYDK2VwAyEA");

    static void check(boolean valid) {
        if (!valid)
            throw new IllegalArgumentException("Invalid accessory data");
    }

    static Set<String> keys(String... names) {
        return new HashSet<>(Arrays.asList(names));
    }

    static JsonObject json(byte[] bytes) throws IOException {
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        JsonReader reader = new JsonReader(new StringReader(text));
        reader.setStrictness(Strictness.STRICT);
        reader.setNestingLimit(16);
        JsonObject value = JsonParser.parseReader(reader).getAsJsonObject();
        check(reader.peek() == JsonToken.END_DOCUMENT);
        return value;
    }

    static String string(JsonObject object, String key) {
        JsonPrimitive value = object.getAsJsonPrimitive(key);
        check(value.isString());
        return value.getAsString();
    }

    static int integer(JsonObject object, String key) {
        JsonPrimitive value = object.getAsJsonPrimitive(key);
        check(value.isNumber());
        return value.getAsBigDecimal().intValueExact();
    }

    static final class Item {
        final String slot, hash;
        final boolean colorable;
        final int size;
        final Set<String> conflicts = new HashSet<>();

        Item(JsonObject entry) {
            slot = string(entry, "slot");
            hash = string(entry, "sha256");
            size = integer(entry, "size");
            check(SLOTS.contains(slot) && !string(entry, "name").trim().isEmpty());
            check(hash.matches("[a-f0-9]{64}") && size > 0 && size <= 256 * 1024);
            check(entry.getAsJsonPrimitive("colorable").isBoolean());
            colorable = entry.get("colorable").getAsBoolean();
            for (JsonElement c : entry.getAsJsonArray("conflicts")) {
                check(c.isJsonPrimitive() && SLOTS.contains(c.getAsString()));
                check(!c.getAsString().equals(slot) && conflicts.add(c.getAsString()));
            }
        }

        int color(JsonObject chosen) {
            if (!chosen.has("color"))
                return -1;
            String value = string(chosen, "color");
            check(colorable && value.matches("#[a-fA-F0-9]{6}"));
            return 0xff000000 | Integer.parseInt(value.substring(1), 16);
        }

        LegacyData.Model model(byte[] data) throws Exception {
            check(data.length == size);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            for (int i = 0; i < digest.length; i++) {
                check((digest[i] & 255) == Integer.parseInt(hash.substring(2 * i, 2 * i + 2), 16));
            }
            return new LegacyData.Model(data, hash);
        }

        LegacyData.Model loadModel(Path cache) throws Exception {
            Path file = cache.resolve(hash + ".json");
            try {
                return model(read(Files.newInputStream(file), size));
            } catch (Exception missingOrCorrupt) {
                byte[] data = get("accessories/assets/" + hash, size);
                LegacyData.Model result = model(data);
                save(file, data);
                return result;
            }
        }
    }

    final int revision;
    final Map<String, Item> items = new HashMap<>();

    private LegacyCatalog(JsonObject index) {
        check(index.keySet().equals(keys("format", "revision", "items")));
        revision = integer(index, "revision");
        check(string(index, "format").equals("tn-accessories-v1") && revision > 0);
        Map<String, Integer> sizes = new HashMap<>();
        for (JsonElement element : index.getAsJsonArray("items")) {
            JsonObject entry = element.getAsJsonObject();
            String id = string(entry, "id");
            check(id.matches("[a-z0-9][a-z0-9-]{0,63}"));
            Item item = new Item(entry);
            check(sizes.computeIfAbsent(item.hash, k -> item.size) == item.size);
            check(items.put(id, item) == null);
        }
    }

    static LegacyCatalog verify(byte[] bytes, byte[] pem) throws IOException {
        check(bytes.length <= LIMIT);
        JsonObject envelope = json(bytes);
        check(envelope.keySet().equals(keys("data", "signature")));
        Base64.Decoder base64 = Base64.getDecoder();
        byte[] data = base64.decode(string(envelope, "data"));
        byte[] signature = base64.decode(string(envelope, "signature"));
        byte[] key = base64.decode(new String(pem, StandardCharsets.US_ASCII)
                        .replace("-----BEGIN PUBLIC KEY-----", "")
                        .replace("-----END PUBLIC KEY-----", "")
                        .replaceAll("\\s", ""));
        int prefix = ED25519_PREFIX.length;
        check(key.length == prefix + Ed25519.PUBLIC_KEY_SIZE
                && Arrays.equals(Arrays.copyOf(key, prefix), ED25519_PREFIX));
        check(signature.length == Ed25519.SIGNATURE_SIZE
                && Ed25519.verify(signature, 0, key, prefix, data, 0, data.length));
        return new LegacyCatalog(json(data));
    }

    static byte[] read(InputStream input, int limit) throws IOException {
        try (InputStream in = input) {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) != -1;) {
                check(data.size() + n <= limit);
                data.write(buffer, 0, n);
            }
            return data.toByteArray();
        }
    }

    static byte[] get(String path, int limit) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL("https://api.tnlauncher.fun/v1/" + path).openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(3500);
        conn.setReadTimeout(5000);
        conn.setUseCaches(false);
        try {
            if (conn.getResponseCode() != 200)
                throw new IOException("Accessory service unavailable");
            return read(conn.getInputStream(), limit);
        } finally {
            conn.disconnect();
        }
    }

    private static void save(Path path, byte[] data) {
        if (Thread.currentThread().isInterrupted())
            return;
        try {
            Path dir = Files.createDirectories(path.getParent());
            Path temp = Files.createTempFile(dir, "download", ".tmp");
            try {
                Files.write(temp, data);
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException ignored) {
        } // Rendering must work with a read-only cache.
    }

    static synchronized LegacyCatalog load(Path cache) throws Exception {
        byte[] key = read(LegacyCatalog.class.getResourceAsStream("catalog.pub"), 1024);
        Path file = cache.resolve("catalog.json");
        LegacyCatalog cached = null;
        try {
            cached = verify(read(Files.newInputStream(file), LIMIT), key);
        } catch (Exception missingOrCorrupt) {
        }
        try {
            byte[] bytes = get("accessories/catalog?pets=1", LIMIT);
            LegacyCatalog fresh = verify(bytes, key);
            if (cached != null && fresh.revision < cached.revision)
                return cached;
            save(file, bytes);
            return fresh;
        } catch (Exception unavailable) {
            if (cached == null)
                throw unavailable;
            return cached;
        }
    }
}
