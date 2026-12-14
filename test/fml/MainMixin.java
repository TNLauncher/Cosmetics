package fun.tnlauncher.probe;

import net.minecraft.client.main.Main;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Main.class)
abstract class MainMixin {
    // Ask the real loader to transform PlayerInfo before the game initializes graphics.
    @Inject(method = "main", at = @At("HEAD"))
    private static void probe(String[] args, CallbackInfo callback) {
        for (var method : PlayerInfo.class.getDeclaredMethods()) {
            if (method.getName().contains("tncosmetics")) {
                System.out.println("TN Cosmetics hook verified");
                System.exit(0);
            }
        }
        throw new AssertionError("PlayerInfoMixin missing");
    }
}
