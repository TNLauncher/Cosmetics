package probe;

import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;

public final class Hooks {
    public static void verify() {
        check(PlayerInfo.class, "lookup");
        check(Minecraft.class, "tick", "reset");
        check(AvatarRenderer.class, "install", "extract");
        check(AvatarRenderState.class, "get", "set");
        System.out.println("TN Cosmetics hooks verified");
        System.exit(0);
    }

    private static void check(Class<?> type, String... hooks) {
        for (String hook : hooks) {
            if (Arrays.stream(type.getDeclaredMethods()).noneMatch(m -> m.getName().contains("tncosmetics$" + hook))) {
                throw new AssertionError("Missing " + hook + " on " + type.getName());
            }
        }
    }
}
