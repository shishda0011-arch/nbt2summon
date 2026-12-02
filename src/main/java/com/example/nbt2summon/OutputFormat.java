package com.example.nbt2summon;

import net.minecraft.network.chat.Component;

public enum OutputFormat {
   TXT("txt", "TXT", true, false),
   MCFUNCTION("mcfunction", ".mcfunction", false, true),
   BOTH("both", "TXT + .mcfunction", true, true);

   public final String id;
   public final String label;
   public final boolean txt;
   public final boolean mcfunction;

   OutputFormat(String id, String label, boolean txt, boolean mcfunction) {
      this.id = id;
      this.label = label;
      this.txt = txt;
      this.mcfunction = mcfunction;
   }

   public Component text() {
      return Component.literal(this.label);
   }

   public static OutputFormat byId(String id) {
      for (OutputFormat format : values()) {
         if (format.id.equalsIgnoreCase(id) || format.name().equalsIgnoreCase(id)) {
            return format;
         }
      }
      return null;
   }
}
