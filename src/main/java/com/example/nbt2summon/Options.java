package com.example.nbt2summon;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Набор флагов и настроек вывода для одного сохранения. */
public final class Options {
   public final EnumMap<Flag, Flag.State> flags = new EnumMap<>(Flag.class);
   public OutputFormat format;
   public boolean copy;
   public PosMode pos;
   /** Настройки спавнера (режим spawner). */
   public SpawnerSettings spawner = new SpawnerSettings();

   public Options(OutputFormat format, boolean copy, PosMode pos) {
      this.format = format;
      this.copy = copy;
      this.pos = pos;
   }

   public static Options fromConfig() {
      Config c = Config.get();
      Options opts = new Options(c.outputFormat(), c.copyToClipboard, c.posMode());
      opts.spawner = SpawnerSettings.fromMap(c.spawner);
      return opts;
   }

   public Flag.State state(Flag flag) {
      return this.flags.getOrDefault(flag, Flag.State.DEFAULT);
   }

   /** Разбор строки вида "+noai -trades format:mcfunction pos:abs +copy". */
   public static Options parse(String input) {
      Options opts = fromConfig();
      for (String raw : input.trim().split("\\s+")) {
         if (raw.isEmpty()) {
            continue;
         }
         String token = raw.toLowerCase();
         if (token.startsWith("format:") || token.startsWith("format=")) {
            OutputFormat format = OutputFormat.byId(token.substring(7));
            if (format == null) {
               throw new IllegalArgumentException(T.tr("error.unknown_format", raw.substring(7)));
            }
            opts.format = format;
            continue;
         }
         if (token.startsWith("pos:") || token.startsWith("pos=")) {
            PosMode pos = PosMode.byId(token.substring(4));
            if (pos == null) {
               throw new IllegalArgumentException(T.tr("error.unknown_pos", raw.substring(4)));
            }
            opts.pos = pos;
            continue;
         }
         if (opts.spawner.parseToken(token)) {
            continue;
         }
         boolean on = !token.startsWith("-");
         String id = token.startsWith("+") || token.startsWith("-") ? token.substring(1) : token;
         if (id.equals("copy")) {
            opts.copy = on;
            continue;
         }
         Flag flag = Flag.byId(id);
         if (flag == null) {
            throw new IllegalArgumentException(T.tr("error.unknown_flag", raw));
         }
         opts.flags.put(flag, on ? Flag.State.ON : Flag.State.OFF);
      }
      opts.spawner.validate();
      return opts;
   }

   /** Применяет флаги к итоговому NBT и ко всем пассажирам. full — полный NBT (источник для +раздел). */
   public void applyFlags(CompoundTag target, CompoundTag full) {
      for (Map.Entry<Flag, Flag.State> entry : this.flags.entrySet()) {
         Flag flag = entry.getKey();
         Flag.State state = entry.getValue();
         if (state == Flag.State.OFF) {
            for (String key : flag.keys) {
               target.remove(key);
            }
         } else if (state == Flag.State.ON) {
            if (flag.bool) {
               target.putBoolean(flag.keys.get(0), true);
            } else if (full != null && full != target) {
               for (String key : flag.keys) {
                  Tag element = full.get(key);
                  if (element != null) {
                     target.put(key, element.copy());
                  }
               }
            }
         }
      }
      if (target.get("Passengers") instanceof ListTag passengers) {
         ListTag fullPassengers = full != null && full.get("Passengers") instanceof ListTag list ? list : null;
         for (int i = 0; i < passengers.size(); i++) {
            if (passengers.get(i) instanceof CompoundTag passenger) {
               CompoundTag fullPassenger = fullPassengers != null && i < fullPassengers.size() && fullPassengers.get(i) instanceof CompoundTag c ? c : null;
               this.applyFlags(passenger, fullPassenger);
            }
         }
      }
   }

   /** Короткое описание для сообщений и заголовка .mcfunction. */
   public String describe() {
      StringBuilder sb = new StringBuilder();
      for (Map.Entry<Flag, Flag.State> entry : this.flags.entrySet()) {
         if (entry.getValue() != Flag.State.DEFAULT) {
            sb.append(' ').append(entry.getValue() == Flag.State.ON ? '+' : '-').append(entry.getKey().id);
         }
      }
      return sb.toString();
   }

   /** Эквивалентная команда (показывается в GUI). */
   public String toCommand(Mode mode) {
      StringBuilder sb = new StringBuilder(mode.label).append(describe());
      if (mode == Mode.SPAWNER) {
         sb.append(this.spawner.describe());
      }
      Config c = Config.get();
      if (this.format != c.outputFormat()) {
         sb.append(" format:").append(this.format.id);
      }
      if (this.pos != c.posMode()) {
         sb.append(" pos:").append(this.pos.id);
      }
      if (this.copy != c.copyToClipboard) {
         sb.append(this.copy ? " +copy" : " -copy");
      }
      return sb.toString();
   }

   public static CompletableFuture<Suggestions> suggest(CommandContext<FabricClientCommandSource> ctx, SuggestionsBuilder builder) {
      String remaining = builder.getRemaining();
      int lastSpace = remaining.lastIndexOf(' ');
      String done = lastSpace < 0 ? "" : remaining.substring(0, lastSpace + 1);
      String current = remaining.substring(lastSpace + 1).toLowerCase();
      Set<String> used = new HashSet<>();
      for (String token : done.trim().split("\\s+")) {
         String t = token.toLowerCase();
         int sep = t.indexOf(':');
         used.add(sep > 0 ? t.substring(0, sep) : t.replaceFirst("^[+-]", ""));
      }
      List<String> candidates = new ArrayList<>();
      for (Flag flag : Flag.values()) {
         if (!used.contains(flag.id)) {
            candidates.add("+" + flag.id);
            candidates.add("-" + flag.id);
         }
      }
      if (!used.contains("copy")) {
         candidates.add("+copy");
         candidates.add("-copy");
      }
      if (!used.contains("format")) {
         for (OutputFormat format : OutputFormat.values()) {
            candidates.add("format:" + format.id);
         }
      }
      if (!used.contains("pos")) {
         for (PosMode pos : PosMode.values()) {
            candidates.add("pos:" + pos.id);
         }
      }
      for (SpawnerSettings.Key key : SpawnerSettings.Key.values()) {
         if (!used.contains(key.id)) {
            candidates.add(key.id + ":" + key.defText());
         }
      }
      SuggestionsBuilder offset = builder.createOffset(builder.getStart() + done.length());
      for (String candidate : candidates) {
         boolean bare = !current.isEmpty() && !current.startsWith("+") && !current.startsWith("-");
         if (candidate.startsWith(current) || bare && candidate.length() > 1 && candidate.substring(1).startsWith(current)) {
            offset.suggest(candidate);
         }
      }
      return offset.buildFuture();
   }
}
