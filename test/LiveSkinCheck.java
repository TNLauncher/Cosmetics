package fun.tnlauncher.cosmetics;

import com.mojang.authlib.services.MinecraftServicesDiscoveryService;
import java.io.File;
import java.net.Proxy;
import java.util.Locale;
import net.minecraft.server.Services;

// Optional live check for 26.4 with authlib-injector and a TNLauncher account name.
public class LiveSkinCheck {
    public static void main(String[] args) {
        if (args.length == 0) return;
        var discovery = MinecraftServicesDiscoveryService.create(Proxy.NO_PROXY, "26.4");
        var services = Services.create(discovery, new File("."));
        var remote = TNSkins.resolve(services, args[0].toLowerCase(Locale.ROOT), null).orElseThrow().profile();
        var local = TNSkins.resolve(services, args[0], remote.id()).orElseThrow().profile();
        assert local.id().equals(remote.id());
        assert TNSkins.resolve(services, "OtherName", remote.id()).isEmpty();
        System.out.println("Signed skin resolved for both local and remote profiles");
        System.exit(0);
    }
}
