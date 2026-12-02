package com.example.nbt2summon;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

/** Запись файлов, сообщения в чат, история и вставка сохранённых команд. */
public final class Output {
   private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("HH_mm-dd_MM_yy");
   private static final int PASTE_DELAY_TICKS = 2;
   private static final Deque<String> PASTE_QUEUE = new ArrayDeque<>();
   private static int pasteCooldown;
   private static int pasteTotal;

   private Output() {
   }

   public static Path dir() {
      return FabricLoader.getInstance().getGameDir().resolve("nbt2summon");
   }

   /** Имя для .txt: можно кириллицу. */
   public static String txtName(String name) {
      String base = name.replaceAll("[^\\p{L}\\p{N}._-]+", "_").replaceAll("_+", "_").replaceAll("^_|_$", "");
      return base.isBlank() ? "entity" : base;
   }

   /** Имя для .mcfunction: только [a-z0-9_.-], как требует игра. */
   public static String functionName(String typePath, String customName) {
      String name = customName == null ? "" : customName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]+", "_").replaceAll("_+", "_").replaceAll("^_|_$", "");
      String type = typePath.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]+", "_");
      return name.isEmpty() ? type : type + "_" + name;
   }

   private static Path uniqueFile(String baseName, String extension) {
      String timestamp = FILE_TIME.format(LocalDateTime.now());
      Path file = dir().resolve(baseName + "_" + timestamp + extension);
      for (int counter = 2; Files.exists(file); counter++) {
         file = dir().resolve(baseName + "_" + counter + "_" + timestamp + extension);
      }
      return file;
   }

   /**
    * Сохранить команды в выбранных форматах и вывести кликабельное сообщение.
    * @param title  что сохранено (для заголовка .mcfunction)
    * @param label  режим и флаги (для сообщения)
    */
   public static void writeCommands(List<String> commands, Options opts, String title, String label, String txtBase, String functionBase) {
      if (commands.isEmpty()) {
         Nbt2SummonMod.error(T.tr("error.nothing_to_save"));
         return;
      }
      int totalLength = 0;
      int longest = 0;
      for (String command : commands) {
         totalLength += command.length();
         longest = Math.max(longest, command.length());
      }
      List<Path> written = new ArrayList<>();
      try {
         Files.createDirectories(dir());
         if (opts.format.txt) {
            Path file = uniqueFile(txtBase, ".txt");
            Files.writeString(file, String.join(System.lineSeparator(), commands) + System.lineSeparator(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
            written.add(file);
         }
         if (opts.format.mcfunction) {
            Path file = uniqueFile(functionBase, ".mcfunction");
            Files.writeString(file, mcfunction(commands, title, label), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
            written.add(file);
         }
      } catch (IOException e) {
         Nbt2SummonMod.error(T.tr("error.write_failed", e.getMessage()));
         return;
      }
      String clipboard = String.join("\n", commands);
      if (opts.copy) {
         Minecraft.getInstance().keyboardHandler.setClipboard(clipboard);
      }
      sendSaved(T.tr("msg.saved", label, commands.size(), totalLength), written, clipboard, opts.copy, commands.size());
      if (longest > NbtTools.COMMAND_BLOCK_LIMIT && opts.format.txt) {
         Nbt2SummonMod.error(T.tr("warn.too_long", NbtTools.COMMAND_BLOCK_LIMIT));
      }
   }

   /** Сохранить произвольный текст (например, таблицу сделок .md). */
   public static void writeText(String text, String baseName, String extension, String message) {
      try {
         Files.createDirectories(dir());
         Path file = uniqueFile(baseName, extension);
         Files.writeString(file, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
         sendSaved(message, List.of(file), text, false, 0);
      } catch (IOException e) {
         Nbt2SummonMod.error(T.tr("error.write_failed", e.getMessage()));
      }
   }

   private static String mcfunction(List<String> commands, String title, String label) {
      StringBuilder sb = new StringBuilder();
      sb.append("# NBT2Summon: ").append(title).append('\n');
      sb.append("# ").append(label).append('\n');
      sb.append("# ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"))).append('\n');
      sb.append("# ").append(T.tr("mcfunction.hint")).append('\n');
      for (String command : commands) {
         sb.append(command.startsWith("/") ? command.substring(1) : command).append('\n');
      }
      return sb.toString();
   }

   private static void sendSaved(String message, List<Path> files, String clipboard, boolean copied, int count) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player == null) {
         return;
      }
      MutableComponent msg = Component.literal(message).withStyle(ChatFormatting.GREEN);
      for (Path file : files) {
         msg.append(" ").append(link("[" + file.getFileName() + "]", ChatFormatting.AQUA, new ClickEvent.OpenFile(file.toAbsolutePath()),
            T.tr("chat.open_file") + "\n" + file.toAbsolutePath()));
      }
      msg.append(" ").append(link(T.tr("chat.folder"), ChatFormatting.YELLOW, new ClickEvent.OpenFile(dir().toAbsolutePath()),
         T.tr("chat.open_folder") + "\n" + dir().toAbsolutePath()));
      msg.append(" ").append(link(copied ? T.tr("chat.copied") : T.tr("chat.copy"), ChatFormatting.LIGHT_PURPLE, new ClickEvent.CopyToClipboard(clipboard),
         T.tr("chat.copy_hint")));
      if (count > 0 && !files.isEmpty()) {
         String name = files.get(0).getFileName().toString();
         msg.append(" ").append(link(T.tr("chat.paste"), ChatFormatting.GOLD, new ClickEvent.SuggestCommand("/nbt2summon paste " + name), T.tr("chat.paste_hint")));
      }
      player.sendSystemMessage(msg);
   }

   static MutableComponent link(String label, ChatFormatting color, ClickEvent click, String hover) {
      return Component.literal(label).withStyle(style -> style.withColor(color).withClickEvent(click).withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
   }

   // ---------------------------------------------------------------- история

   public static List<Path> savedFiles() {
      if (!Files.isDirectory(dir())) {
         return List.of();
      }
      try (Stream<Path> stream = Files.list(dir())) {
         return stream.filter(Files::isRegularFile)
            .filter(p -> {
               String n = p.getFileName().toString();
               return n.endsWith(".txt") || n.endsWith(".mcfunction") || n.endsWith(".md");
            })
            .sorted(Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed())
            .toList();
      } catch (IOException e) {
         return List.of();
      }
   }

   public static void showHistory(int limit) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player == null) {
         return;
      }
      List<Path> files = savedFiles();
      if (files.isEmpty()) {
         Nbt2SummonMod.info(T.tr("history.empty"));
         return;
      }
      player.sendSystemMessage(T.text("history.title", Math.min(limit, files.size()), files.size()).withStyle(ChatFormatting.GOLD));
      for (Path file : files.subList(0, Math.min(limit, files.size()))) {
         String name = file.getFileName().toString();
         MutableComponent line = Component.literal(" • ").withStyle(ChatFormatting.GRAY)
            .append(link(name, ChatFormatting.AQUA, new ClickEvent.OpenFile(file.toAbsolutePath()), T.tr("chat.open_file")));
         if (!name.endsWith(".md")) {
            line.append(" ").append(link(T.tr("chat.paste"), ChatFormatting.GOLD, new ClickEvent.SuggestCommand("/nbt2summon paste " + name), T.tr("chat.paste_hint")));
         }
         player.sendSystemMessage(line);
      }
   }

   // ---------------------------------------------------------------- вставка (выполнение сохранённых команд)

   public static void paste(String name) {
      Path file = dir().resolve(name).normalize();
      if (!file.startsWith(dir().normalize()) || !Files.isRegularFile(file)) {
         Nbt2SummonMod.error(T.tr("paste.not_found", name));
         return;
      }
      if (!PASTE_QUEUE.isEmpty()) {
         Nbt2SummonMod.error(T.tr("paste.busy"));
         return;
      }
      List<String> lines;
      try {
         lines = Files.readAllLines(file, StandardCharsets.UTF_8);
      } catch (IOException e) {
         Nbt2SummonMod.error(T.tr("error.read_failed", e.getMessage()));
         return;
      }
      for (String line : lines) {
         String command = line.strip();
         if (command.isEmpty() || command.startsWith("#")) {
            continue;
         }
         PASTE_QUEUE.add(command.startsWith("/") ? command.substring(1) : command);
      }
      pasteTotal = PASTE_QUEUE.size();
      if (pasteTotal == 0) {
         Nbt2SummonMod.error(T.tr("paste.empty"));
      } else {
         Nbt2SummonMod.info(T.tr("paste.start", pasteTotal, name));
      }
   }

   public static void onTick(Minecraft client) {
      if (PASTE_QUEUE.isEmpty() || client.getConnection() == null) {
         return;
      }
      if (--pasteCooldown > 0) {
         return;
      }
      pasteCooldown = PASTE_DELAY_TICKS;
      client.getConnection().sendCommand(PASTE_QUEUE.poll());
      if (PASTE_QUEUE.isEmpty()) {
         Nbt2SummonMod.info(T.tr("paste.done", pasteTotal));
      }
   }

   public static List<String> pasteCandidates() {
      List<String> names = new ArrayList<>();
      for (Path p : savedFiles()) {
         String n = p.getFileName().toString();
         if (!n.endsWith(".md")) {
            names.add(n);
         }
      }
      return names;
   }
}
