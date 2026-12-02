package com.example.nbt2summon;

import java.util.Locale;
import net.minecraft.network.chat.Component;

/** Режимы сохранения сущности. */
public enum Mode {
   BASIC(""),
   EXTENDED("extended"),
   TRADE("trade"),
   MOB_CHEST("mob_chest"),
   GIVE("give"),
   EGG("egg"),
   SPAWNER("spawner"),
   CITIZENS("citizens");

   public final String id;
   public final String label;

   Mode(String id) {
      this.id = id;
      this.label = id.isEmpty() ? "/nbt2summon" : "/nbt2summon " + id;
   }

   public String key() {
      return this.name().toLowerCase(Locale.ROOT);
   }

   public Component displayName() {
      return T.text("mode." + this.key());
   }

   public Component description() {
      return Component.literal(this.label + "\n").append(T.text("mode." + this.key() + ".desc"));
   }

   /** Режимы, которые можно применить к игроку (или NPC-игроку Citizens). */
   public boolean allowsPlayer() {
      return this != TRADE;
   }

   /** Режимы, в которых игрок превращается в манекен (minecraft:mannequin) с его скином. */
   public boolean playerAsMannequin() {
      return this == BASIC || this == EXTENDED || this == EGG || this == SPAWNER;
   }

   public boolean needsMerchant() {
      return this == TRADE;
   }
}
