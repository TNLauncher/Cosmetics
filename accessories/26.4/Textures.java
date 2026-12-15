package fun.tnlauncher.cosmetics;

import java.io.IOException;
import net.minecraft.client.renderer.texture.Base64TextureProvider2d;
import net.minecraft.client.renderer.texture.TextureManager;

final class Textures {
    static void register(TextureManager manager, AccessoryModel model) throws IOException {
        manager.registerProvider(model.texture(), new Base64TextureProvider2d(model.png()));
        manager.getTexture(model.texture());
    }
}
