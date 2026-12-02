package com.example.nbt2summon;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;

/**
 * Настройки спавнера, как в ванильном minecraft:spawner:
 * Delay, MinSpawnDelay, MaxSpawnDelay, SpawnCount, MaxNearbyEntities, RequiredPlayerRange, SpawnRange
 * и правила спавна SpawnData.custom_spawn_rules (block_light_limit, sky_light_limit).
 * Синтаксис: delay:20 mindelay:200 maxdelay:800 count:4 maxnearby:6 range:16 spawnrange:4 blocklight:0-15 skylight:0-15
 */
public final class SpawnerSettings {
   public enum Key {
      DELAY("delay", "Delay", 20, 0, 32767),
      MIN_DELAY("mindelay", "MinSpawnDelay", 200, 0, 32767),
      MAX_DELAY("maxdelay", "MaxSpawnDelay", 800, 1, 32767),
      COUNT("count", "SpawnCount", 4, 1, 1000),
      MAX_NEARBY("maxnearby", "MaxNearbyEntities", 6, 1, 1000),
      PLAYER_RANGE("range", "RequiredPlayerRange", 16, 1, 1000),
      SPAWN_RANGE("spawnrange", "SpawnRange", 4, 1, 1000),
      BLOCK_LIGHT("blocklight", "block_light_limit", -1, 0, 15),
      SKY_LIGHT("skylight", "sky_light_limit", -1, 0, 15);

      public final String id;
      public final String nbtKey;
      public final int def;
      public final int min;
      public final int max;

      Key(String id, String nbtKey, int def, int min, int max) {
         this.id = id;
         this.nbtKey = nbtKey;
         this.def = def;
         this.min = min;
         this.max = max;
      }

      public boolean light() {
         return this == BLOCK_LIGHT || this == SKY_LIGHT;
      }

      public String label() {
         return T.tr("spawner." + this.id);
      }

      public String defText() {
         return this.light() ? "0-15" : String.valueOf(this.def);
      }

      public static Key byId(String id) {
         for (Key key : values()) {
            if (key.id.equalsIgnoreCase(id)) {
               return key;
            }
         }
         return null;
      }
   }

   /** Для обычных ключей — одно число; для света — [min, max]. */
   private final EnumMap<Key, int[]> values = new EnumMap<>(Key.class);

   public boolean isEmpty() {
      return this.values.isEmpty();
   }

   /** Разбор токена «ключ:значение». false — это не ключ спавнера. Неверное значение — IllegalArgumentException. */
   public boolean parseToken(String token) {
      int sep = token.indexOf(':');
      if (sep < 0) {
         sep = token.indexOf('=');
      }
      if (sep <= 0) {
         return false;
      }
      Key key = Key.byId(token.substring(0, sep));
      if (key == null) {
         return false;
      }
      this.set(key, token.substring(sep + 1));
      return true;
   }

   public void set(Key key, String raw) {
      String value = raw == null ? "" : raw.trim();
      if (value.isEmpty()) {
         this.values.remove(key);
         return;
      }
      try {
         if (key.light()) {
            String[] parts = value.split("-", 2);
            int lo = Integer.parseInt(parts[0].trim());
            int hi = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : lo;
            if (lo < key.min || hi > key.max || lo > hi) {
               throw new NumberFormatException();
            }
            this.values.put(key, new int[]{lo, hi});
         } else {
            int v = Integer.parseInt(value);
            if (v < key.min || v > key.max) {
               throw new NumberFormatException();
            }
            this.values.put(key, new int[]{v});
         }
      } catch (NumberFormatException e) {
         throw new IllegalArgumentException(T.tr("error.spawner_value", key.id, raw, key.light() ? "0-15" : key.min + ".." + key.max));
      }
   }

   public String text(Key key) {
      int[] v = this.values.get(key);
      if (v == null) {
         return "";
      }
      return key.light() ? (v[0] == v[1] ? String.valueOf(v[0]) : v[0] + "-" + v[1]) : String.valueOf(v[0]);
   }

   private int get(Key key) {
      int[] v = this.values.get(key);
      return v == null ? key.def : v[0];
   }

   /** MaxSpawnDelay должен быть больше MinSpawnDelay. */
   public void validate() {
      if (this.get(Key.MAX_DELAY) <= this.get(Key.MIN_DELAY)) {
         throw new IllegalArgumentException(T.tr("error.spawner_delays", this.get(Key.MIN_DELAY), this.get(Key.MAX_DELAY)));
      }
   }

   /** Заполняет NBT спавнера (все параметры; незаданные — ванильные) и правила спавна в SpawnData. */
   public void apply(CompoundTag spawner, CompoundTag spawnData) {
      for (Key key : Key.values()) {
         if (!key.light()) {
            spawner.putShort(key.nbtKey, (short) this.get(key));
         }
      }
      CompoundTag rules = new CompoundTag();
      for (Key key : new Key[]{Key.BLOCK_LIGHT, Key.SKY_LIGHT}) {
         int[] v = this.values.get(key);
         if (v != null) {
            CompoundTag range = new CompoundTag();
            range.putInt("min_inclusive", v[0]);
            range.putInt("max_inclusive", v[1]);
            rules.put(key.nbtKey, range);
         }
      }
      if (!rules.keySet().isEmpty()) {
         spawnData.put("custom_spawn_rules", rules);
      }
   }

   public String describe() {
      StringBuilder sb = new StringBuilder();
      for (Map.Entry<Key, int[]> e : this.values.entrySet()) {
         sb.append(' ').append(e.getKey().id).append(':').append(this.text(e.getKey()));
      }
      return sb.toString();
   }

   public static SpawnerSettings fromMap(Map<String, String> map) {
      SpawnerSettings s = new SpawnerSettings();
      if (map != null) {
         map.forEach((k, v) -> {
            Key key = Key.byId(k.toLowerCase(Locale.ROOT));
            if (key != null) {
               try {
                  s.set(key, v);
               } catch (IllegalArgumentException ignored) {
               }
            }
         });
      }
      return s;
   }

   public void toMap(Map<String, String> map) {
      map.clear();
      for (Key key : this.values.keySet()) {
         map.put(key.id, this.text(key));
      }
   }
}
