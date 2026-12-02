package com.example.nbt2summon;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Настройки мода: config/nbt2summon.json */
public final class Config {
   private static final Logger LOGGER = LoggerFactory.getLogger("nbt2summon");
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
   private static Config instance = new Config();

   /** Формат файла по умолчанию: txt, mcfunction или both. */
   public String format = "txt";
   /** Автоматически копировать команду в буфер обмена. */
   public boolean copyToClipboard = false;
   /** Координаты по умолчанию: rel (~ ~ ~) или abs (исходные). */
   public String pos = "rel";
   /** Последний выбранный в GUI режим. */
   public String guiMode = "BASIC";
   /** Последние выбранные в GUI флаги: id -> ON/OFF. */
   public Map<String, String> guiFlags = new LinkedHashMap<>();
   /** Настройки спавнера по умолчанию: delay, mindelay, maxdelay, count, maxnearby, range, spawnrange, blocklight, skylight. */
   public Map<String, String> spawner = new LinkedHashMap<>();

   public static Config get() {
      return instance;
   }

   public OutputFormat outputFormat() {
      OutputFormat f = OutputFormat.byId(this.format == null ? "" : this.format);
      return f == null ? OutputFormat.TXT : f;
   }

   public PosMode posMode() {
      PosMode p = PosMode.byId(this.pos == null ? "" : this.pos);
      return p == null ? PosMode.RELATIVE : p;
   }

   private static Path path() {
      return FabricLoader.getInstance().getConfigDir().resolve("nbt2summon.json");
   }

   public static void load() {
      Path path = path();
      if (Files.exists(path)) {
         try {
            Config loaded = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), Config.class);
            if (loaded != null) {
               if (loaded.guiFlags == null) {
                  loaded.guiFlags = new LinkedHashMap<>();
               }
               if (loaded.spawner == null) {
                  loaded.spawner = new LinkedHashMap<>();
               }
               instance = loaded;
            }
         } catch (Exception e) {
            LOGGER.error("Не удалось прочитать {}", path, e);
         }
      }
      save();
   }

   public static void save() {
      try {
         Files.createDirectories(path().getParent());
         Files.writeString(path(), GSON.toJson(instance), StandardCharsets.UTF_8);
      } catch (IOException e) {
         LOGGER.error("Не удалось сохранить настройки", e);
      }
   }
}
