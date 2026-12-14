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
            System.exit(0);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }
}
