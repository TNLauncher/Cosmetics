package probe;

import java.util.Arrays;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

public final class Probe implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        try {
            var player = Class.forName("net.minecraft.client.multiplayer.PlayerInfo", false, getClass().getClassLoader());
            if (Arrays.stream(player.getDeclaredMethods()).noneMatch(m -> m.getName().contains("tncosmetics"))) {
                throw new AssertionError("PlayerInfoMixin missing");
            }
            System.out.println("PlayerInfoMixin applied");
            boolean enabled = "26.4".equals(System.getProperty("probe.game"));
            var loader = getClass().getClassLoader();
            if ((loader.getResource("tnaccessories.mixins.json") != null) != enabled ||
                (loader.getResource("fun/tnlauncher/cosmetics/AccessoryLayer.class") != null) != enabled) {
                throw new AssertionError("Unexpected accessory packaging");
            }
            if (enabled) {
                for (String type : new String[]{"Minecraft", "renderer.entity.player.AvatarRenderer", "renderer.entity.state.AvatarRenderState"}) {
                    var target = Class.forName("net.minecraft.client." + type, false, loader);
                    if (Arrays.stream(target.getDeclaredMethods()).noneMatch(m -> m.getName().contains("tncosmetics"))) {
                        throw new AssertionError("Accessory mixin missing on " + type);
                    }
                }
                System.out.println("Accessory mixins applied");
            }
            System.exit(0);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }
}
