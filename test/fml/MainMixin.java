package fun.tnlauncher.probe;

import net.minecraft.client.main.Main;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Main.class)
abstract class MainMixin {
    // Check actual loader transformations before the game initializes graphics.
    @Inject(method = "main", at = @At("HEAD"))
    private static void probe(String[] args, CallbackInfo callback) {
        probe.Hooks.verify();
    }
}
