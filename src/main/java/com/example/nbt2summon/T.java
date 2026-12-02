package com.example.nbt2summon;

import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Локализация: все строки мода лежат в assets/nbt2summon/lang/*.json с префиксом "nbt2summon.". */
public final class T {
   private T() {
   }

   public static String tr(String key, Object... args) {
      return I18n.get("nbt2summon." + key, args);
   }

   public static MutableComponent text(String key, Object... args) {
      return Component.literal(tr(key, args));
   }
}
