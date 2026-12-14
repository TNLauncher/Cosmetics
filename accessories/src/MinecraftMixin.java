package fun.tnlauncher.cosmetics.accessory.mixin;

import fun.tnlauncher.cosmetics.Accessories;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void tncosmetics$tick(CallbackInfo ci) {
        Accessories.tick((Minecraft)(Object)this);
    }

    @Inject(method = {"setLevel", "clearClientLevel", "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V"}, at = @At("HEAD"))
    private void tncosmetics$reset(CallbackInfo ci) {
        Accessories.reset((Minecraft)(Object)this);
    }
}
