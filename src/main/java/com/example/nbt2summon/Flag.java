package com.example.nbt2summon;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/** Флаги, которые можно включить (+флаг) или выключить (-флаг) в любом режиме. Применяются ко всей башне пассажиров. */
public enum Flag {
   // Булевы флаги сущности: + ставит 1b, - убирает
   NOAI("noai", true, "NoAI"),
   SILENT("silent", true, "Silent"),
   INVULNERABLE("invulnerable", true, "Invulnerable"),
   PERSISTENT("persistent", true, "PersistenceRequired"),
   GLOWING("glowing", true, "Glowing"),
   NOGRAVITY("nogravity", true, "NoGravity"),
   NAMEVISIBLE("namevisible", true, "CustomNameVisible"),
   ONGROUND("onground", true, "OnGround"),
   // Разделы данных: + добавляет раздел из полного NBT (даже в базовом режиме), - убирает
   NAME("name", false, "CustomName", "CustomNameVisible"),
   EQUIPMENT("equipment", false, "equipment", "drop_chances"),
   TRADES("trades", false, "Offers"),
   VILLAGER("villager", false, "VillagerData", "Gossips", "Xp"),
   EFFECTS("effects", false, "active_effects"),
   ATTRIBUTES("attributes", false, "attributes"),
   HEALTH("health", false, "Health"),
   TAGS("tags", false, "Tags"),
   ROTATION("rotation", false, "Rotation"),
   PASSENGERS("passengers", false, "Passengers"),
   INVENTORY("inventory", false, "Items", "Inventory", "ChestedHorse"),
   OWNER("owner", false, "Owner", "LoveCause", "angry_at", "AngryAt", "leash"),
   PLUGINS("plugins", false, "BukkitValues", "Bukkit.Aware");

   public final String id;
   public final boolean bool;
   public final List<String> keys;

   Flag(String id, boolean bool, String... keys) {
      this.id = id;
      this.bool = bool;
      this.keys = List.of(keys);
   }

   public String label() {
      return T.tr("flag." + this.id);
   }

   public String description() {
      return T.tr("flag." + this.id + ".desc");
   }

   public static Flag byId(String id) {
      for (Flag flag : values()) {
         if (flag.id.equalsIgnoreCase(id)) {
            return flag;
         }
      }
      return null;
   }

   public enum State {
      DEFAULT("—", ChatFormatting.GRAY),
      ON("+", ChatFormatting.GREEN),
      OFF("−", ChatFormatting.RED);

      final String symbol;
      final ChatFormatting color;

      State(String symbol, ChatFormatting color) {
         this.symbol = symbol;
         this.color = color;
      }

      public Component text() {
         return Component.literal(this.symbol).withStyle(this.color, ChatFormatting.BOLD);
      }
   }
}
