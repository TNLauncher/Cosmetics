package com.mojang.authlib;

public class GameProfile {
    public int calls;
    public String getName() {
        calls++;
        return "!"; // Invalid name exercises the server fallback without a network connection.
    }
}
