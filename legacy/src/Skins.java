package fun.tnlauncher.legacy;

import java.io.*;
import java.lang.invoke.MethodHandle;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

/** The game and authlib can live in another class loader, so keep the agent independent of both. */
public final class Skins {
    private static final Pattern ID = Pattern.compile("\"id\"\\s*:\\s*\"([0-9a-f]{32})\"");
    private static final Map<String, Entry> cache = new LinkedHashMap<>();
    private static final ThreadPoolExecutor workers = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(128), task -> {
            Thread thread = new Thread(task, "TNLauncher Cosmetics");
            thread.setDaemon(true);
            return thread;
        });
    private static final ThreadLocal<Boolean> loading = new ThreadLocal<>();

    private static final class Entry {
        final long created = System.nanoTime();
        final CompletableFuture<Object> profile;
        Entry(Object service, Object player, String name) {
            profile = CompletableFuture.supplyAsync(() -> {
                try { return resolve(service, player.getClass(), name); }
                catch (Exception unavailable) { return null; }
            }, workers);
        }
    }

    static String name(Object profile) throws Exception {
        try { return (String) profile.getClass().getMethod("getName").invoke(profile); }
        catch (NoSuchMethodException record) { return (String) profile.getClass().getMethod("name").invoke(profile); }
    }

    private static CompletableFuture<Object> profile(Object player, Object service) throws Exception {
        String name = name(player);
        if (name == null || !name.matches("[a-zA-Z0-9_]{3,16}")) return CompletableFuture.completedFuture(null);
        String key = name.toLowerCase(Locale.ROOT);
        synchronized (cache) {
            Entry old = cache.get(key);
            if (old != null && System.nanoTime() - old.created < TimeUnit.MINUTES.toNanos(2)) return old.profile;
            Entry entry = new Entry(service, player, name);
            if (cache.size() >= 512) cache.remove(cache.keySet().iterator().next());
            cache.put(key, entry);
            return entry.profile;
        }
    }

    static UUID uuid(String s) {
        return UUID.fromString(s.substring(0,8)+"-"+s.substring(8,12)+"-"+s.substring(12,16)+"-"+
            s.substring(16,20)+"-"+s.substring(20));
    }

    static UUID find(String name) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(
            "https://api.tnlauncher.fun/yggdrasil/api/profiles/minecraft").openConnection();
        conn.setConnectTimeout(2500);
        conn.setReadTimeout(3000);
        conn.setInstanceFollowRedirects(false);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json");
        try {
            try (OutputStream out = conn.getOutputStream()) {
                out.write(("[\""+name+"\"]").getBytes(StandardCharsets.US_ASCII));
            }
            if (conn.getResponseCode() != 200) return null;
            byte[] data = new byte[1024];
            int len = 0;
            try (InputStream in = conn.getInputStream()) {
                for (int n; len < data.length && (n = in.read(data, len, data.length-len)) >= 0;) len += n;
            }
            Matcher id = ID.matcher(new String(data, 0, len, StandardCharsets.UTF_8));
            if (len == data.length || !id.find()) return null;
            return uuid(id.group(1));
        } finally { conn.disconnect(); }
    }

    static Object resolve(Object service, Class<?> profileType, String name) throws Exception {
        UUID id = find(name);
        if (id == null) return null;
        Class<?> api = profileType.getClassLoader().loadClass("com.mojang.authlib.minecraft.MinecraftSessionService");
        Object profile;
        try {
            Object result = api.getMethod("fetchProfile", UUID.class, boolean.class).invoke(service, id, true);
            if (result == null) return null;
            profile = result.getClass().getMethod("profile").invoke(result);
        } catch (NoSuchMethodException legacy) {
            Object empty = profileType.getConstructor(UUID.class, String.class).newInstance(id, name);
            profile = api.getMethod("fillProfileProperties", profileType, boolean.class).invoke(service, empty, true);
        }
        if (profile == null || !name.equalsIgnoreCase(name(profile))) return null;
        boolean found = false;
        try {
            Object textures = api.getMethod("getTextures", profileType).invoke(service, profile);
            if (!"SIGNED".equals(String.valueOf(textures.getClass().getMethod("signatureState").invoke(textures)))) return null;
            for (String part : new String[]{"skin", "cape", "elytra"}) {
                Object texture = textures.getClass().getMethod(part).invoke(textures);
                if (texture == null) continue;
                if (!trusted(texture)) return null;
                found = true;
            }
        } catch (NoSuchMethodException legacy) {
            Map<?,?> textures = (Map<?,?>) api.getMethod("getTextures", profileType, boolean.class).invoke(service, profile, true);
            for (Object texture : textures.values()) {
                if (!trusted(texture)) return null;
                found = true;
            }
        }
        return found ? profile : null;
    }

    private static boolean trusted(Object texture) throws Exception {
        String url = (String) texture.getClass().getMethod("getUrl").invoke(texture);
        return url.matches("https://api[.]tnlauncher[.]fun/textures/[a-f0-9]{64}");
    }

    public static Object prefer(Object player, Object service) {
        try {
            Object resolved = profile(player, service).get(5, TimeUnit.SECONDS);
            if (resolved != null) return resolved;
        } catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
        catch (Exception unavailable) { return player; }
        return player;
    }

    public static CompletableFuture<Object> lookup(CompletableFuture<Object> original, Object manager, Object player,
                                               Object service, MethodHandle load) {
        if (loading.get() != null) return original;
        try {
            CompletableFuture<Object> result = profile(player, service).thenComposeAsync(resolved -> {
                if (resolved == null) return original;
                loading.set(true);
                try {
                    CompletableFuture<?> preferred = (CompletableFuture<?>) load.invoke(manager, resolved);
                    return preferred.handle((skin, error) -> error == null && skin != null && !Optional.empty().equals(skin)
                        ? CompletableFuture.<Object>completedFuture(skin) : original).thenCompose(f -> f);
                } catch (Throwable unavailable) { return original; }
                finally { loading.remove(); }
            }, workers);
            return result.handle((value, error) -> error == null ? CompletableFuture.completedFuture(value) : original)
                .thenCompose(f -> f);
        } catch (Exception unavailable) { return original; }
    }
}
