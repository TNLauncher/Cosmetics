package fun.tnlauncher.cosmetics.accessory.mixin;

import fun.tnlauncher.cosmetics.AccessoryLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(AvatarRenderState.class)
abstract class AvatarStateMixin implements AccessoryLayer.State {
    @Unique private AccessoryLayer.Frame tncosmetics$frame;

    public void tncosmetics$set(AccessoryLayer.Frame frame) {
        tncosmetics$frame = frame;
    }

    public AccessoryLayer.Frame tncosmetics$get() {
        return tncosmetics$frame;
    }
}
