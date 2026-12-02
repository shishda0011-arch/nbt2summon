package com.example.nbt2summon;

import java.util.Locale;
import net.minecraft.network.chat.Component;

/** Координаты в командах: относительные (~ ~ ~) или исходные абсолютные. */
public enum PosMode {
   RELATIVE("rel"),
   ABSOLUTE("abs");

   public final String id;

   PosMode(String id) {
      this.id = id;
   }

   public Component text() {
      return T.text("pos." + this.name().toLowerCase(Locale.ROOT));
   }

   public static PosMode byId(String id) {
      for (PosMode mode : values()) {
         if (mode.id.equalsIgnoreCase(id) || mode.name().equalsIgnoreCase(id)) {
            return mode;
         }
      }
      return null;
   }
}
