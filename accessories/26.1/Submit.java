package fun.tnlauncher.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.util.Unit;

final class Submit {
    static void model(SubmitNodeCollector out, Model.Simple mesh, PoseStack pose, Accessories.Worn item,
                      int light, int overlay, int outline) {
        out.submitModel(mesh, Unit.INSTANCE, pose, mesh.renderType(item.model().texture()), light,
            overlay, item.color(), null, outline, null);
    }
}
