package com.example.examplemod.ai;

import com.example.examplemod.ai.compat.tacznpcs.NpcNameEncoding;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

public final class NpcNameEncodingTest {
    public static void main(String[] args) {
        var windows = Charset.forName("windows-1251");
        for (String name : new String[] {"Рейдовый стрелок", "Рейдовый боец", "Зелёный новичок", "Ветеран рейда"}) {
            String corrupted = new String(name.getBytes(StandardCharsets.UTF_8), windows);
            require(NpcNameEncoding.repair(corrupted).equals(name), "Saved name was not repaired: " + name);
            require(NpcNameEncoding.repair(name).equals(name), "Correct name changed: " + name);
        }
        for (String name : new String[] {"", "NomadStalker", "Бандит-штурмовик (Новичок)",
                "Сталкер", "Роман", "Сидорович", "Stalker // Сталкер", "Р\uFFFD", "Р🚀"}) {
            require(NpcNameEncoding.repair(name).equals(name), "Unrelated name changed: " + name);
        }
        System.out.println("NPC saved-name encoding passed; correct and unrelated names preserved; no game.");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
