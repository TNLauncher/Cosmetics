package fun.tnlauncher.cosmetics;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.ProfileLookupCallback;
import com.mojang.authlib.SignatureState;
import com.mojang.authlib.minecraft.MinecraftProfileTextures;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.server.Services;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.PlayerSkin;

public final class TNSkins {
    record Resolved(GameProfile profile, boolean hasSkin) {}

    private static final Cache<String, CompletableFuture<Optional<Resolved>>> PROFILES =
        CacheBuilder.newBuilder().maximumSize(512).expireAfterWrite(Duration.ofMinutes(2)).build();

    public static Supplier<PlayerSkin> lookup(Minecraft client, GameProfile player, Supplier<PlayerSkin> original) {
        if (!eligible(player)) return original;
        var user = client.getUser();
        boolean self = player.name().equalsIgnoreCase(user.getName());

        var services = client.services();
        var skins = client.getSkinManager();
        var id = self ? user.getProfileId() : null;
        var profile = PROFILES.asMap().computeIfAbsent(player.name().toLowerCase(Locale.ROOT), name ->
            CompletableFuture.supplyAsync(() -> resolve(services, name, id), Util.nonCriticalIoPool()));
        var skin = profile.thenComposeAsync(result -> result.map(tn ->
            skins.get(tn.profile()).thenApply(loaded -> loaded.map(value -> new Loaded(value, tn.hasSkin()))))
            .orElseGet(() -> CompletableFuture.completedFuture(Optional.empty())), client);
        return preferSigned(skin, original);
    }

    record Loaded(PlayerSkin skin, boolean hasSkin) {}

    static Supplier<PlayerSkin> preferSigned(CompletableFuture<Optional<Loaded>> skin, Supplier<PlayerSkin> original) {
        var ready = skin.thenApply(result -> result.filter(tn -> tn.skin().secure())).exceptionally(error -> Optional.empty());
        // The server can finish loading after TN. Reuse the merged skin until that happens.
        return new Supplier<>() {
            private PlayerSkin previous, merged;

            public PlayerSkin get() {
                var server = original.get();
                var tn = ready.getNow(Optional.empty());
                if (tn.isEmpty()) return server;
                if (server != previous || merged == null) {
                    merged = merge(tn.get().skin(), server, tn.get().hasSkin());
                    previous = server;
                }
                return merged;
            }
        };
    }

    static PlayerSkin merge(PlayerSkin tn, PlayerSkin server, boolean hasSkin) {
        return new PlayerSkin(hasSkin ? tn.body() : server.body(),
            tn.cape() != null ? tn.cape() : server.cape(),
            tn.elytra() != null ? tn.elytra() : server.elytra(),
            hasSkin ? tn.model() : server.model(), hasSkin ? tn.secure() : server.secure());
    }

    static boolean eligible(GameProfile player) {
        // Server UUIDs can be arbitrary. A name match is only used for rendering.
        return player.name().matches("[A-Za-z0-9_]{3,16}");
    }

    private static final Cache<String, Optional<UUID>> IDS =
        CacheBuilder.newBuilder().maximumSize(512).expireAfterWrite(Duration.ofMinutes(2)).build();

    static UUID playerId(Services services, String name) {
        return IDS.asMap().computeIfAbsent(name.toLowerCase(Locale.ROOT), key -> {
            // authlib-injector routes the batch lookup to TNLauncher's Yggdrasil API.
            class Lookup implements ProfileLookupCallback {
                UUID found;
                public void onProfileLookupSucceeded(String match, UUID uuid) {
                    if (name.equalsIgnoreCase(match)) found = uuid;
                }
                public void onProfileLookupFailed(String match, Exception error) {}
            }
            var lookup = new Lookup();
            services.profileRepository().findProfilesByNames(new String[]{name}, lookup);
            return Optional.ofNullable(lookup.found);
        }).orElse(null);
    }

    static Optional<Resolved> resolve(Services services, String name, UUID localId) {
        UUID id = localId != null ? localId : playerId(services, name);
        if (id == null) return Optional.empty();
        var session = services.sessionService();
        var result = session.fetchProfile(id, true);
        if (result == null || !name.equalsIgnoreCase(result.profile().name())) return Optional.empty();
        var textures = session.getTextures(result.profile());
        if (!trusted(textures)) return Optional.empty();
        return Optional.of(new Resolved(result.profile(), textures.skin() != null));
    }

    static boolean trusted(MinecraftProfileTextures textures) {
        if (textures.signatureState() != SignatureState.SIGNED) return false;
        boolean found = false;
        for (var texture : new MinecraftProfileTexture[]{textures.skin(), textures.cape(), textures.elytra()}) {
            if (texture == null) continue;
            if (!texture.getUrl().matches("https://api[.]tnlauncher[.]fun/textures/[a-f0-9]{64}")) return false;
            found = true;
        }
        return found;
    }
}
