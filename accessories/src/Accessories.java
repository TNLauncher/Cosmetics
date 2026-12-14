package fun.tnlauncher.cosmetics;

import static fun.tnlauncher.cosmetics.AccessoryCatalog.*;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.Base64TextureProvider2d;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Services;
import net.minecraft.world.entity.Avatar;

public final class Accessories {
    static final boolean DISABLED = Boolean.getBoolean("tncosmetics.disabled");
    private static final boolean HIDE_OTHERS = Boolean.getBoolean("tncosmetics.hideOtherAccessories");
    private static Accessories current;

    record Worn(String slot, AccessoryModel model, int color) {}
    static final class Outfit {
        List<Worn> items = List.of();
        float flight, previousFlight;
    }

    private final ClientLevel level;
    private final Path cache;
    private final Map<Avatar, Outfit> players = new IdentityHashMap<>();
    private final Set<Identifier> textures = new HashSet<>();
    private final Cache<UUID, List<Worn>> outfits = CacheBuilder.newBuilder()
        .maximumSize(512).expireAfterWrite(Duration.ofMinutes(2)).build();
    private final Cache<String, Optional<AccessoryModel>> models = CacheBuilder.newBuilder().build();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(3, 3, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(128), task -> {
            var thread = new Thread(task, "TN Accessories");
            thread.setDaemon(true);
            return thread;
        });
    private Map<String, Item> catalog;
    private int ticks;

    private Accessories(Minecraft client) {
        level = client.level;
        cache = client.gameDirectory.toPath().resolve("tncosmetics/accessories");
    }

    public static void reset(Minecraft client) {
        var old = current;
        current = null;
        if (old == null) return;
        old.workers.shutdownNow();
        old.textures.forEach(client.getTextureManager()::release);
    }

    public static void tick(Minecraft client) {
        if (DISABLED) return;
        if (current != null && current.level != client.level) reset(client);
        if (client.level == null || client.player == null) return;
        if (current == null) current = new Accessories(client);
        current.update(client);
    }

    private void update(Minecraft client) {
        if (ticks++ % 10 == 0) {
            var visible = level.players();
            players.keySet().removeIf(Avatar::isRemoved);
            for (var player : visible) {
                if (players.containsKey(player)) continue;
                boolean self = player == client.player;
                if (!self && (HIDE_OTHERS || !TNSkins.eligible(player.getGameProfile()))) continue;
                if (workers.getQueue().remainingCapacity() == 0) break;
                var outfit = new Outfit();
                players.put(player, outfit);
                UUID localId = self ? client.getUser().getProfileId() : null;
                String name = player.getGameProfile().name();
                Services services = client.services();
                workers.execute(() -> {
                    var items = lookup(services, name, localId);
                    if (!items.isEmpty()) client.execute(() -> {
                        if (current == this && players.get(player) == outfit) upload(client, outfit, items);
                    });
                });
            }
        }
        for (var entry : players.entrySet()) {
            var outfit = entry.getValue();
            outfit.previousFlight = outfit.flight;
            outfit.flight = Math.max(0, Math.min(1, outfit.flight + (entry.getKey().isFallFlying() ? .2f : -.2f)));
        }
    }

    static Outfit get(Avatar player) {
        return current == null ? null : current.players.get(player);
    }

    private void upload(Minecraft client, Outfit outfit, List<Worn> items) {
        var manager = client.getTextureManager();
        var ready = new ArrayList<Worn>();
        for (var worn : items) {
            var model = worn.model();
            var id = model.texture();
            if (textures.add(id)) {
                try {
                    manager.registerProvider(id, new Base64TextureProvider2d(model.png()));
                    manager.getTexture(id);
                } catch (RuntimeException failed) {
                    textures.remove(id);
                    manager.release(id);
                    continue;
                }
            }
            ready.add(worn);
        }
        outfit.items = List.copyOf(ready);
    }

    private List<Worn> lookup(Services services, String name, UUID localId) {
        try {
            UUID id = localId != null ? localId : TNSkins.playerId(services, name);
            if (id == null) return List.of();
            return outfits.get(id, () -> {
                try {
                    var bytes = AccessoryCatalog.get("players/" + id.toString().replace("-", "") + "/accessories", 8192);
                    var selection = json(bytes).getAsJsonObject("accessories");
                    if (selection.size() == 0 || workers.isShutdown()) return List.of();
                    return select(selection, index());
                } catch (Exception unavailable) {
                    return List.of();
                }
            });
        } catch (Exception unavailable) {
            return List.of();
        }
    }

    private synchronized Map<String, Item> index() {
        if (catalog == null) {
            try {
                catalog = load(cache);
            } catch (Exception unavailable) {
                catalog = Map.of();
            }
        }
        return catalog;
    }

    static int color(JsonObject chosen, Item item) {
        if (!chosen.has("color")) return -1;
        String color = string(chosen, "color");
        check(item.colorable() && color.matches("#[a-fA-F0-9]{6}"));
        return 0xff000000 | Integer.parseInt(color.substring(1), 16);
    }

    private List<Worn> select(JsonObject selection, Map<String, Item> items) {
        var ready = new ArrayList<Worn>();
        for (var entry : selection.entrySet()) {
            if (workers.isShutdown()) break;
            try {
                var chosen = entry.getValue().getAsJsonObject();
                var item = items.get(string(chosen, "id"));
                String slot = entry.getKey();
                if (item == null || !slot.equals(item.slot())) continue;
                if ((slot.equals("back") && selection.has("wings")) || (slot.equals("wings") && selection.has("back"))
                    || !Collections.disjoint(item.conflicts(), selection.keySet())) continue;
                int tint = color(chosen, item);
                var model = models.get(item.hash(), () -> {
                    try {
                        // shortcut: cap per-world GPU allocations, use eviction for larger collections.
                        if (models.size() >= 128) return Optional.empty();
                        return Optional.of(loadModel(cache, item));
                    } catch (Exception invalid) {
                        return Optional.empty();
                    }
                });
                if (model.isPresent() && model.get().fits(slot)) ready.add(new Worn(slot, model.get(), tint));
            } catch (Exception invalid) {
                // A missing or retired item must not hide the rest of the outfit.
            }
        }
        return List.copyOf(ready);
    }
}
