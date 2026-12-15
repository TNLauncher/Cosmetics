package fun.tnlauncher.cosmetics;

import com.google.common.io.BaseEncoding;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class AccessoryCatalog {
    private static final int INDEX_LIMIT = 1024 * 1024;
    private static final Set<String> SLOTS = Set.of("head", "face", "neck", "chest", "back", "wings",
        "hands", "waist", "legs", "feet", "tail", "shoulders", "pets");
    record Item(String slot, boolean colorable, Set<String> conflicts, String hash, int size) {}

    static void check(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid accessory data");
    }

    static JsonObject json(byte[] bytes) throws IOException {
        var text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes));
        var reader = new JsonReader(new StringReader(text.toString()));
        reader.setStrictness(Strictness.STRICT);
        reader.setNestingLimit(16);
        var value = JsonParser.parseReader(reader).getAsJsonObject();
        check(reader.peek() == JsonToken.END_DOCUMENT);
        return value;
    }

    static String string(JsonObject object, String key) {
        var value = object.getAsJsonPrimitive(key);
        check(value.isString());
        return value.getAsString();
    }

    static int integer(JsonObject object, String key) {
        var value = object.getAsJsonPrimitive(key);
        check(value.isNumber());
        return value.getAsBigDecimal().intValueExact();
    }

    record Index(int revision, Map<String, Item> items) {}

    static Index verify(byte[] bytes, String pem) throws Exception {
        check(bytes.length <= INDEX_LIMIT);
        var envelope = json(bytes);
        check(envelope.keySet().equals(Set.of("data", "signature")));
        var base64 = Base64.getDecoder();
        byte[] data = base64.decode(string(envelope, "data"));
        var publicKey = base64.decode(pem.replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "").replaceAll("\\s", ""));
        var signature = Signature.getInstance("Ed25519");
        signature.initVerify(KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(publicKey)));
        signature.update(data);
        check(signature.verify(base64.decode(string(envelope, "signature"))));
        var index = json(data);
        check(index.keySet().equals(Set.of("format", "revision", "items")));
        int revision = integer(index, "revision");
        check(string(index, "format").equals("tn-accessories-v1") && revision > 0);
        Map<String, Item> items = new HashMap<>();
        Map<String, Integer> sizes = new HashMap<>();
        for (var element : index.getAsJsonArray("items")) {
            var entry = element.getAsJsonObject();
            String id = string(entry, "id"), slot = string(entry, "slot"), hash = string(entry, "sha256");
            int size = integer(entry, "size");
            check(id.matches("[a-z0-9][a-z0-9-]{0,63}") && SLOTS.contains(slot) && !string(entry, "name").isBlank());
            check(hash.matches("[a-f0-9]{64}") && size > 0 && size <= 256 * 1024);
            check(sizes.computeIfAbsent(hash, k -> size) == size);
            var conflicts = new HashSet<String>();
            for (var c : entry.getAsJsonArray("conflicts")) {
                check(c.isJsonPrimitive() && SLOTS.contains(c.getAsString()));
                check(!c.getAsString().equals(slot) && conflicts.add(c.getAsString()));
            }
            check(entry.getAsJsonPrimitive("colorable").isBoolean());
            var item = new Item(slot, entry.get("colorable").getAsBoolean(), conflicts, hash, size);
            check(items.put(id, item) == null);
        }
        return new Index(revision, items);
    }

    static byte[] read(InputStream input, int limit) throws IOException {
        try (input) {
            byte[] data = input.readNBytes(limit + 1);
            check(data.length <= limit);
            return data;
        }
    }

    static byte[] get(String path, int limit) throws IOException {
        var request = (HttpURLConnection) URI.create("https://api.tnlauncher.fun/v1/" + path).toURL().openConnection();
        request.setInstanceFollowRedirects(false);
        request.setConnectTimeout(3500);
        request.setReadTimeout(5000);
        request.setUseCaches(false);
        try {
            if (request.getResponseCode() != 200) throw new IOException("Accessory service unavailable");
            return read(request.getInputStream(), limit);
        } finally {
            request.disconnect();
        }
    }

    private static void save(Path path, byte[] data) {
        if (Thread.currentThread().isInterrupted()) return;
        try {
            var dir = Files.createDirectories(path.getParent());
            var temp = Files.createTempFile(dir, "download", ".tmp");
            try {
                Files.write(temp, data);
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException ignored) {} // A read-only cache must not prevent rendering.
    }

    static synchronized Map<String, Item> load(Path cache) throws Exception {
        String key = new String(read(AccessoryCatalog.class.getResourceAsStream("catalog.pub"), 1024), StandardCharsets.US_ASCII);
        var file = cache.resolve("catalog.json");
        Index cached = null;
        try {
            cached = verify(read(Files.newInputStream(file), INDEX_LIMIT), key);
        } catch (Exception missingOrCorrupt) {}
        try {
            byte[] bytes = get("accessories/catalog?pets=1", INDEX_LIMIT);
            var fresh = verify(bytes, key);
            if (cached != null && fresh.revision() < cached.revision()) return cached.items();
            save(file, bytes);
            return fresh.items();
        } catch (Exception unavailable) {
            if (cached == null) throw unavailable;
            return cached.items();
        }
    }

    static AccessoryModel model(Item item, byte[] data) throws Exception {
        check(data.length == item.size());
        var digest = MessageDigest.getInstance("SHA-256").digest(data);
        check(BaseEncoding.base16().lowerCase().encode(digest).equals(item.hash()));
        return AccessoryModel.parse(data, item.hash());
    }

    static AccessoryModel loadModel(Path cache, Item item) throws Exception {
        var file = cache.resolve(item.hash() + ".json");
        try {
            return model(item, read(Files.newInputStream(file), item.size()));
        } catch (Exception missingOrCorrupt) {
            var bytes = get("accessories/assets/" + item.hash(), item.size());
            var model = model(item, bytes);
            save(file, bytes);
            return model;
        }
    }
}
