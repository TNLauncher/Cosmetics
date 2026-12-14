package com.mojang.authlib.minecraft;

import com.mojang.authlib.GameProfile;
import java.util.*;

public class MinecraftSessionService {
    public Map<?, ?> getTextures(GameProfile profile, boolean secure) {
        if (!secure) throw new AssertionError("Lost secure flag");
        return Collections.emptyMap();
    }

    public Object getPackedTextures(GameProfile profile) { return null; }
}
