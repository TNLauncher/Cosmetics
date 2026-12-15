package fun.tnlauncher.cosmetics;

import static fun.tnlauncher.cosmetics.AccessoryCatalog.*;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Vector3f;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

public final class AccessoryCheck {
    private static void reject(Callable<?> action) {
        try {
            action.call();
            throw new AssertionError("Invalid data accepted");
        } catch (Exception expected) {}
    }

    private static void checkStep(JsonObject step, String id, AccessoryModel model) {
        int root = 0;
        for (var point : step.getAsJsonArray("centers")) {
            var marker = point.getAsJsonObject();
            if (!id.equals(string(marker, "id"))) continue;
            var bone = model.roots().get(root++);
            var pose = step.getAsJsonObject("pose").getAsJsonObject(bone.part());
            var part = new ModelPart(List.of(), Map.of());
            var pos = pose.getAsJsonArray("origin");
            var rot = pose.getAsJsonArray("rotation");
            part.setPos(pos.get(0).getAsFloat(), pos.get(1).getAsFloat(), pos.get(2).getAsFloat());
            part.setRotation((float)Math.toRadians(rot.get(0).getAsFloat()), (float)Math.toRadians(rot.get(1).getAsFloat()),
                (float)Math.toRadians(rot.get(2).getAsFloat()));
            var stack = new PoseStack();
            part.translateAndRotate(stack);
            AccessoryLayer.rotate(stack, bone, 0, 0, 0);
            var center = new Vector3f(Float.NaN);
            bone.mesh().root().visit(stack, (transform, path, index, box) -> {
                if (index != integer(marker, "cube")) return;
                center.set(box.minX + box.maxX, box.minY + box.maxY, box.minZ + box.maxZ).div(32);
                transform.pose().transformPosition(center).mul(16);
            });
            var at = marker.getAsJsonArray("at");
            for (int i = 0; i < 3; i++) assert Math.abs(center.get(i) - at.get(i).getAsFloat()) < .0001 : marker;
        }
        assert root == model.roots().size();
    }

    public static void main(String[] args) throws Exception {
        Path fixtures = Path.of(args[0]);
        var envelope = Files.readAllBytes(fixtures.resolve("catalog.json"));
        var key = Files.readString(fixtures.resolve("catalog.pub"));
        var items = verify(envelope, key).items();
        var step = json(Files.readAllBytes(fixtures.resolve("step.json")));
        assert items.size() == 22;
        String releaseKey = new String(read(AccessoryCatalog.class.getResourceAsStream("catalog.pub"), 1024));
        reject(() -> verify(envelope, releaseKey));
        var forged = json(envelope);
        forged.addProperty("data", Base64.getEncoder().encodeToString("{}".getBytes()));
        reject(() -> verify(forged.toString().getBytes(), key));
        reject(() -> read(new ByteArrayInputStream(new byte[11]), 10));

        for (var entry : items.entrySet()) {
            var bytes = Files.readAllBytes(fixtures.resolve(entry.getKey() + ".json"));
            var item = entry.getValue();
            var model = model(item, bytes);
            assert model.fits(item.slot()) && !model.fits("hands");
            if (List.of("gold-crown", "sneakers", "angel-wings").contains(entry.getKey())) {
                checkStep(step, entry.getKey(), model);
            }
            var roots = model.roots();
            switch (entry.getKey()) {
                case "gold-crown" -> {
                    assert roots.size() == 1 && roots.get(0).part().equals("head");
                    reject(() -> Accessories.color(json("{\"color\":\"#abcdef\"}".getBytes()), item));
                }
                case "sneakers", "boots-of-speed", "arcane-boots", "tranquil-boots", "boots-of-travel", "power-treads" -> {
                    assert item.slot().equals("feet");
                    assert roots.size() == 2 && roots.get(0).part().equals("legL") && roots.get(1).part().equals("legR");
                    if (entry.getKey().equals("sneakers")) {
                        assert Accessories.color(json("{\"color\":\"#3688FF\"}".getBytes()), item) == 0xff3688ff;
                    }
                }
                case "radiance", "battle-fury" -> {
                    assert item.slot().equals("back") && item.conflicts().contains("wings");
                    assert roots.size() == 1 && roots.get(0).part().equals("body");
                }
                case "angel-wings" -> {
                    assert roots.size() == 2 && roots.stream().allMatch(b -> b.part().equals("body"));
                    var left = roots.get(0);
                    var right = roots.get(1);
                    float base = AccessoryLayer.angle(left, 1, -1, 0, 0);
                    float fly = AccessoryLayer.angle(left, 1, .3f, 0, 1);
                    assert fly < base && fly == -AccessoryLayer.angle(right, 1, .3f, 0, 1);
                    assert Math.abs(fly - AccessoryLayer.angle(left, 1, .9f, 0, 1)) < .0001;
                }
                case "rune-damage", "rune-haste", "rune-illusion", "rune-invisibility", "rune-regeneration",
                     "rune-arcane", "rune-shield", "rune-bounty", "rune-water",
                     "dragon-ember", "dragon-frost", "dragon-dusk" -> {
                    assert item.slot().equals("pets") && !item.colorable() && item.conflicts().isEmpty();
                    assert roots.size() == 1 && roots.get(0).part().equals("body");
                    var hover = roots.get(0);
                    assert AccessoryLayer.angle(hover, 2, .375f, 0, 0) > 0;
                    assert AccessoryLayer.angle(hover, 2, .25f, 1, 0) > 0;
                    assert AccessoryLayer.angle(hover, 2, .25f, 0, 1) > 0;
                }
                default -> throw new AssertionError(entry.getKey());
            }
            var invalid = json(bytes);
            invalid.addProperty("version", 2);
            reject(() -> AccessoryModel.parse(invalid.toString().getBytes(), item.hash()));
            invalid.addProperty("version", 1);
            var bone = invalid.getAsJsonArray("bones").get(0).getAsJsonObject();
            var box = invalid.getAsJsonArray("bones").asList().stream()
                .flatMap(b -> b.getAsJsonObject().getAsJsonArray("cubes").asList().stream())
                .findFirst().orElseThrow().getAsJsonObject();
            var uv = box.remove("uv");
            box.add("uv", com.google.gson.JsonParser.parseString("[256,0]"));
            reject(() -> AccessoryModel.parse(invalid.toString().getBytes(), item.hash()));
            box.add("uv", uv);
            bone.remove("attachTo");
            bone.addProperty("parent", bone.get("name").getAsString());
            reject(() -> AccessoryModel.parse(invalid.toString().getBytes(), item.hash()));
            bytes[0] ^= 1;
            reject(() -> model(item, bytes));
        }
    }
}
