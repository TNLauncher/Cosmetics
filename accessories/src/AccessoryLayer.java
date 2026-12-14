package fun.tnlauncher.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.Avatar;
import org.joml.Quaternionf;

public final class AccessoryLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
    public interface State {
        void tncosmetics$set(Frame frame);
        Frame tncosmetics$get();
    }

    public record Frame(List<Accessories.Worn> items, float fly) {}

    private final boolean slim;

    public AccessoryLayer(RenderLayerParent<AvatarRenderState, PlayerModel> renderer, boolean slim) {
        super(renderer);
        this.slim = slim;
    }

    public static void extract(Avatar player, AvatarRenderState state, float partialTick) {
        if (!(state instanceof State extra)) return;
        extra.tncosmetics$set(null);
        if (Accessories.DISABLED || state.isInvisible || state.isInvisibleToPlayer || state.isSpectator
            || state.distanceToCameraSq > 64 * 64) return;
        var outfit = Accessories.get(player);
        if (outfit == null || outfit.items.isEmpty()) return;
        float fly = outfit.previousFlight + (outfit.flight - outfit.previousFlight) * partialTick;
        extra.tncosmetics$set(new Frame(outfit.items, fly));
        for (var item : outfit.items) {
            if ((item.slot().equals("wings") || item.slot().equals("back")) && visible(state, item.slot())) {
                state.showCape = false;
            }
        }
    }

    private static boolean visible(AvatarRenderState state, String slot) {
        return switch (slot) {
            case "head", "face" -> state.headEquipment.isEmpty() && state.headItem.isEmpty();
            case "chest", "neck" -> state.chestEquipment.isEmpty();
            case "legs" -> state.legsEquipment.isEmpty();
            case "feet" -> state.feetEquipment.isEmpty();
            case "back", "wings" -> !state.chestEquipment.has(DataComponents.GLIDER);
            case "shoulders" -> state.parrotOnLeftShoulder == null && state.parrotOnRightShoulder == null;
            default -> true;
        };
    }

    @Override
    public void submit(PoseStack pose, SubmitNodeCollector out, int light, AvatarRenderState state, float yaw, float pitch) {
        if (!(state instanceof State extra)) return;
        var frame = extra.tncosmetics$get();
        if (frame == null) return;
        var player = getParentModel();
        for (var item : frame.items()) {
            if (!visible(state, item.slot())) continue;
            for (var bone : item.model().roots()) {
                ModelPart part = switch (bone.part()) {
                    case "head" -> player.head;
                    case "armL" -> player.leftArm;
                    case "armR" -> player.rightArm;
                    case "legL" -> player.leftLeg;
                    case "legR" -> player.rightLeg;
                    default -> player.body;
                };
                if (!part.visible) continue;
                pose.pushPose();
                try {
                    player.root().translateAndRotate(pose);
                    if (slim && (part == player.leftArm || part == player.rightArm)) {
                        pose.translate(part == player.leftArm ? -0.5f / 16 : 0.5f / 16, 0, 0);
                    }
                    part.translateAndRotate(pose);
                    draw(pose, out, light, state, frame.fly(), item, bone);
                } finally {
                    pose.popPose();
                }
            }
        }
    }

    static float angle(AccessoryModel.Bone bone, int axis, float seconds, float walk, float fly) {
        float degrees = bone.rotation()[axis];
        if (seconds >= 0) {
            var tracks = bone.tracks();
            if (tracks[0] != null) degrees += (1 - fly) * (1 - walk) * tracks[0].sample(seconds, axis + 1);
            if (tracks[1] != null) degrees += (1 - fly) * walk * tracks[1].sample(seconds, axis + 1);
            if (tracks[2] != null) degrees += fly * tracks[2].sample(seconds, axis + 1);
        }
        return (float)Math.toRadians(degrees);
    }

    static void rotate(PoseStack pose, AccessoryModel.Bone bone, float time, float walk, float fly) {
        float x = angle(bone, 0, time, walk, fly);
        float y = angle(bone, 1, time, walk, fly);
        float z = angle(bone, 2, time, walk, fly);
        if (x != 0 || y != 0 || z != 0) {
            var pivot = bone.pivot();
            pose.rotateAround(new Quaternionf().rotationZYX(z, y, x), pivot[0] / 16, pivot[1] / 16, pivot[2] / 16);
        }
    }

    private static void draw(PoseStack pose, SubmitNodeCollector out, int light, AvatarRenderState state, float fly,
                             Accessories.Worn item, AccessoryModel.Bone bone) {
        float time = state.distanceToCameraSq > 32 * 32 ? -1 : state.ageInTicks / 20;
        float walk = Math.min(1, Math.abs(state.walkAnimationSpeed) * 2);
        rotate(pose, bone, time, walk, fly);
        var mesh = bone.mesh();
        if (mesh != null) {
            out.submitModel(mesh, Unit.INSTANCE, pose, mesh.renderType(item.model().texture()), light,
                LivingEntityRenderer.getOverlayCoords(state, 0), item.color(), null, state.outlineColor);
        }
        for (var child : bone.children()) {
            pose.pushPose();
            try {
                draw(pose, out, light, state, fly, item, child);
            } finally {
                pose.popPose();
            }
        }
    }
}
