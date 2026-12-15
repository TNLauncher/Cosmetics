package fun.tnlauncher.cosmetics;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.util.Base64;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;

final class Textures {
    static void register(TextureManager manager, AccessoryModel model) throws IOException {
        var image = NativeImage.read(Base64.getDecoder().decode(model.png()));
        DynamicTexture texture = null;
        try {
            texture = new DynamicTexture(model.texture()::toString, image);
            manager.register(model.texture(), texture);
        } catch (RuntimeException failed) {
            if (texture == null) image.close();
            else texture.close();
            throw failed;
        }
    }
}
