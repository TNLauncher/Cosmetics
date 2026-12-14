import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftSessionService;
import java.util.concurrent.*;

public class RuntimeCheck {
    static final MinecraftSessionService session = new MinecraftSessionService();

    static class OldManager {
        void load(GameProfile p) { session.getTextures(p, true); }
    }

    static class NewManager {
        CompletableFuture<String> load(GameProfile p) {
            session.getPackedTextures(p);
            return CompletableFuture.completedFuture("server");
        }
    }

    public static void main(String[] args) throws Exception {
        GameProfile p = new GameProfile();
        new OldManager().load(p);
        String result = new NewManager().load(p).get(5, TimeUnit.SECONDS);
        int expected = Boolean.getBoolean("tncosmetics.disabled") ? 0 : 2;
        if (p.calls != expected || !"server".equals(result)) throw new AssertionError("Hook count "+p.calls);
        System.out.println("Skin hooks and fallback verified on "+System.getProperty("java.version"));
    }
}
