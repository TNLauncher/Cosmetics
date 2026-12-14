package fun.tnlauncher.cosmetics;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.SignatureState;
import com.mojang.authlib.minecraft.MinecraftProfileTextures;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import net.minecraft.world.entity.player.PlayerModelType;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.entity.player.PlayerSkin;

public class SkinCheck {
    public static void main(String[] args) {
        var offline = UUIDUtil.createOfflineProfile("PlayerOne");
        var custom = new GameProfile(UUID.randomUUID(), offline.name());
        assert TNSkins.eligible(offline);
        assert TNSkins.eligible(custom);
        assert !TNSkins.eligible(UUIDUtil.createOfflineProfile("bad name"));

        var valid = new MinecraftProfileTexture("https://api.tnlauncher.fun/textures/" + "a".repeat(64), null);
        var foreign = new MinecraftProfileTexture("https://other.invalid/cape", null);
        assert TNSkins.trusted(new MinecraftProfileTextures(null, valid, null, SignatureState.SIGNED));
        assert TNSkins.trusted(new MinecraftProfileTextures(null, null, valid, SignatureState.SIGNED));
        assert !TNSkins.trusted(new MinecraftProfileTextures(valid, foreign, null, SignatureState.SIGNED));
        assert !TNSkins.trusted(new MinecraftProfileTextures(null, null, null, SignatureState.SIGNED));
        var slim = new PlayerSkin(null, null, null, PlayerModelType.SLIM, true);
        assert TNSkins.merge(new PlayerSkin(null, null, null, null, true), slim, false).model() == slim.model();

        var server = new PlayerSkin(null, null, null, null, true);
        var tn = new PlayerSkin(null, null, null, null, true);
        var pending = new CompletableFuture<Optional<TNSkins.Loaded>>();
        var skin = TNSkins.preferSigned(pending, () -> server);
        assert skin.get() == server;
        pending.complete(Optional.of(new TNSkins.Loaded(tn, true)));
        assert skin.get().equals(tn);
        assert skin.get() == skin.get();
        var delayed = new PlayerSkin[]{server};
        var cloak = TNSkins.preferSigned(CompletableFuture.completedFuture(Optional.of(new TNSkins.Loaded(tn, false))), () -> delayed[0]);
        assert cloak.get().model() == server.model();
        delayed[0] = slim;
        assert cloak.get().model() == slim.model();
        var unsigned = new PlayerSkin(null, null, null, null, false);
        assert TNSkins.preferSigned(CompletableFuture.completedFuture(Optional.of(new TNSkins.Loaded(unsigned, true))), () -> server).get() == server;
        assert TNSkins.preferSigned(CompletableFuture.completedFuture(Optional.empty()), () -> server).get() == server;
        assert TNSkins.preferSigned(CompletableFuture.failedFuture(new RuntimeException()), () -> server).get() == server;
    }
}
