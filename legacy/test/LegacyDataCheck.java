package fun.tnlauncher.legacy;

import java.nio.file.*;
import java.util.*;

public final class LegacyDataCheck {
    public static void main(String[] args) throws Exception {
        Path dir = Paths.get(args[0]);
        byte[] bytes = Files.readAllBytes(dir.resolve("catalog.json"));
        byte[] key = Files.readAllBytes(dir.resolve("catalog.pub"));
        LegacyCatalog index = LegacyCatalog.verify(bytes, key);
        if (index.items.isEmpty())
            throw new AssertionError();
        for (String id : index.items.keySet()) {
            LegacyCatalog.Item item = index.items.get(id);
            byte[] data = Files.readAllBytes(dir.resolve(id + ".json"));
            LegacyData.Model model = item.model(data);
            if (!model.fits(item.slot) || model.roots.isEmpty())
                throw new AssertionError(id);
            for (LegacyData.Bone bone : model.roots)
                for (float value : bone.sample(1, .5f, .5f))
                    if (!Float.isFinite(value))
                        throw new AssertionError();
            data[0] ^= 1;
            try {
                item.model(data);
                throw new AssertionError("Corrupt model accepted");
            } catch (IllegalArgumentException expected) {
            }
        }
        byte[] other = Files.readAllBytes(dir.resolve("../../catalog.pub"));
        try {
            LegacyCatalog.verify(bytes, other);
            throw new AssertionError("Wrong signing key accepted");
        } catch (IllegalArgumentException expected) {
        }
        System.out.println(
                "Verified " + index.items.size() + " accessory models on Java " + System.getProperty("java.version"));
    }
}
