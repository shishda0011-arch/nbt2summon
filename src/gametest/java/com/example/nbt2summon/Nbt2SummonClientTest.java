package com.example.nbt2summon;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public class Nbt2SummonClientTest implements FabricClientGameTest {
   private final List<String> report = new ArrayList<>();
   private ClientGameTestContext ctx;
   private TestServerContext server;

   private void log(String s) {
      report.add(s);
      Nbt2SummonMod.LOGGER.info("[GAMETEST] {}", s);
   }

   private interface Step { void run() throws Exception; }

   private void step(String name, Step s) {
      try {
         s.run();
         log("PASS " + name);
      } catch (Throwable t) {
         log("FAIL " + name + " :: " + t);
         Nbt2SummonMod.LOGGER.error("[GAMETEST] step failed: " + name, t);
         try { ctx.takeScreenshot("fail_" + name.replaceAll("[^a-z0-9]+", "_")); } catch (Throwable ignored) { }
         try { ctx.runOnClient(c -> { if (c.gui.screen() != null && !(c.gui.screen() instanceof net.minecraft.client.gui.screens.ChatScreen)) c.gui.setScreen(null); }); } catch (Throwable ignored) { }
      }
   }

   private static void check(boolean cond, String msg) {
      if (!cond) throw new AssertionError(msg);
   }

   private Set<Path> files() throws Exception {
      Path dir = Output.dir();
      if (!Files.isDirectory(dir)) return new HashSet<>();
      try (Stream<Path> s = Files.list(dir)) { return new HashSet<>(s.toList()); }
   }

   /** Выполнить клиентскую команду и дождаться новых файлов; возвращает содержимое .txt (или первого файла). */
   private String run(String cmd) throws Exception {
      Set<Path> before = files();
      ctx.runOnClient(c -> c.player.connection.sendCommand(cmd));
      return waitNew(before, cmd);
   }

   private String waitNew(Set<Path> before, String what) throws Exception {
      for (int i = 0; i < 200; i++) {
         ctx.waitTick();
         Set<Path> now = files();
         now.removeAll(before);
         if (!now.isEmpty()) {
            ctx.waitTicks(2);
            now = files();
            now.removeAll(before);
            Path pick = now.stream().filter(p -> p.toString().endsWith(".txt")).findFirst().orElse(now.iterator().next());
            String text = Files.readString(pick, StandardCharsets.UTF_8);
            log("  file " + pick.getFileName() + " (" + text.length() + " chars) for: " + what);
            return text;
         }
      }
      throw new AssertionError("no output file for: " + what);
   }

   private static List<String> commands(String text) {
      return text.lines().filter(l -> l.startsWith("/")).toList();
   }

   /** Выполнить команду на встроенном сервере от имени консоли в точке pos; true — успех. */
   private boolean exec(String cmd, Vec3 pos) {
      String c = cmd.startsWith("/") ? cmd.substring(1) : cmd;
      int[] ok = {0};
      List<String> msgs = new ArrayList<>();
      server.runOnServer(s -> {
         CommandSourceStack src = s.createCommandSourceStack().withPosition(pos).withCallback((success, result) -> { if (success) ok[0]++; });
         s.getCommands().performPrefixedCommand(src, c);
      });
      if (ok[0] == 0) log("  command failed: " + c.substring(0, Math.min(200, c.length())));
      return ok[0] > 0;
   }

   private int countAt(Vec3 p, double r) {
      return computeServer(s -> s.overworld().getEntities((Entity) null, new AABB(p, p).inflate(r), e -> !(e instanceof net.minecraft.world.entity.player.Player)).size());
   }

   private <T> T computeServer(java.util.function.Function<MinecraftServer, T> f) {
      return server.computeOnServer(f::apply);
   }

   private void cmd(String c) {
      server.runCommand(c);
   }

   private void home() {
      cmd("tp @a 0.5 100 0.5 0 0");
      ctx.waitTicks(5);
   }

   /** Повернуть камеру клиента на точку. */
   private void lookAt(Vec3 p) {
      ctx.runOnClient(c -> {
         Vec3 eye = c.player.getEyePosition();
         double dx = p.x - eye.x, dy = p.y - eye.y, dz = p.z - eye.z;
         float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
         float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
         c.player.setYRot(yaw); c.player.setXRot(pitch); c.player.yRotO = yaw; c.player.xRotO = pitch;
      });
      ctx.waitTicks(3);
   }

   private void lookBlock(int x, int y, int z) {
      cmd("tp @a " + (x + 0.5) + " 100 0.5 0 0");
      ctx.waitTicks(5);
      lookAt(new Vec3(x + 0.5, y + 0.5, z + 0.5));
   }

   /** Навести прицел на клиентскую сущность данного типа (frac — доля высоты хитбокса). */
   private void lookEntity(String type, double frac) {
      home();
      Vec3 p = ctx.computeOnClient(c -> {
         for (Entity e : c.level.entitiesForRendering()) {
            if (net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath().equals(type)) {
               AABB b = e.getBoundingBox();
               return new Vec3((b.minX + b.maxX) / 2, b.minY + (b.maxY - b.minY) * frac, (b.minZ + b.maxZ) / 2);
            }
         }
         return null;
      });
      check(p != null, "client entity not found: " + type);
      lookAt(p);
      String hit = ctx.computeOnClient(c -> String.valueOf(Nbt2SummonMod.findEntity(c.player, 64)));
      log("  aim " + type + " -> " + hit);
   }

   private void resetArea() {
      cmd("kill @e[type=!player]");
      cmd("fill -10 99 -10 30 110 10 air");
      cmd("fill -10 99 -10 30 99 10 stone");
   }

   private void summonTower() {
      cmd("summon pig 0.5 100 4.5 {NoAI:1b,PersistenceRequired:1b,Invulnerable:1b,Tags:[\"base\"],Passengers:[{id:\"minecraft:zombie\",NoAI:1b,PersistenceRequired:1b,Tags:[\"mid\"],CustomName:\"Bob\",equipment:{mainhand:{id:\"minecraft:iron_sword\",count:1}},Passengers:[{id:\"minecraft:chicken\",NoAI:1b,PersistenceRequired:1b,Tags:[\"top\"]}]}]}");
      ctx.waitTicks(5);
   }

   private int passengersDepth(String text) {
      int n = 0, i = 0;
      while ((i = text.indexOf("Passengers", i)) >= 0) { n++; i++; }
      return n;
   }

   /** Центр видимого виджета, чей текст содержит needle. */
   private double[] widget(String needle) {
      return ctx.computeOnClient(c -> {
         for (var child : c.gui.screen().children()) {
            if (child instanceof AbstractWidget w && w.visible && w.getMessage().getString().contains(needle)) {
               return new double[]{w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0};
            }
         }
         return null;
      });
   }

   private void clickAt(double[] p) {
      check(p != null, "widget not found");
      double scale = ctx.computeOnClient(c -> (double) c.getWindow().getGuiScale());
      ctx.getInput().setCursorPos(p[0] * scale, p[1] * scale);
      ctx.waitTick();
      ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
      ctx.waitTicks(2);
   }

   private void hover(double[] p) {
      double scale = ctx.computeOnClient(c -> (double) c.getWindow().getGuiScale());
      ctx.getInput().setCursorPos(p[0] * scale, p[1] * scale);
      ctx.waitTicks(30);
   }

   @Override
   public void runTest(ClientGameTestContext context) {
      this.ctx = context;
      try {
         singleplayer();
      } catch (Throwable t) {
         log("FAIL singleplayer block :: " + t);
         Nbt2SummonMod.LOGGER.error("[GAMETEST]", t);
      }
      try {
         dedicated();
      } catch (Throwable t) {
         log("FAIL dedicated block :: " + t);
         Nbt2SummonMod.LOGGER.error("[GAMETEST]", t);
      }
      step("modmenu", this::modMenu);
      try {
         Files.writeString(FabricLoader.getInstance().getGameDir().resolve("gametest-report.txt"), String.join("\n", report) + "\n");
      } catch (Exception e) {
         throw new RuntimeException(e);
      }
   }

   // ================================================================= singleplayer
   private void singleplayer() throws Exception {
      try (TestSingleplayerContext world = ctx.worldBuilder().adjustSettings(st -> st.setAllowCommands(true)).create()) {
         world.getConnection().waitForChunksRender();
         server = world.getServer();
         cmd("difficulty normal");
         cmd("time set noon");
         resetArea();
         summonTower();
         lookEntity("pig", 0.3);

         step("sp basic tower (look at bottom)", () -> {
            String t = run("nbt2summon");
            check(t.contains("minecraft:pig"), "pig summon");
            check(t.contains("minecraft:zombie") && t.contains("minecraft:chicken"), "tower passengers");
            for (String c : commands(t)) check(exec(c, new Vec3(20, 100, 4)), "exec basic");
            ctx.waitTicks(3);
            int n = countAt(new Vec3(20, 101, 4), 3);
            check(n == 3, "expected 3 entities after summon, got " + n);
            cmd("kill @e[x=15,y=95,z=-5,dx=10,dy=15,dz=10,type=!player]");
         });
         step("sp extended", () -> {
            String t = run("nbt2summon extended");
            check(passengersDepth(t) >= 2, "Passengers nested");
            check(t.contains("iron_sword"), "equipment kept");
         });
         lookEntity("zombie", 0.7);
         step("sp rider only", () -> {
            String t = run("nbt2summon extended");
            check(t.contains("minecraft:zombie") && !t.contains("chicken") && !t.contains("minecraft:pig"), "only rider: " + t.substring(0, Math.min(300, t.length())));
         });
         step("sp rider +passengers", () -> {
            String t = run("nbt2summon extended +passengers");
            check(t.contains("minecraft:zombie") && t.contains("chicken") && !t.contains("minecraft:pig"), "rider+above");
         });
         lookEntity("pig", 0.3);
         step("sp egg (+tower command block)", () -> {
            String t = run("nbt2summon egg");
            check(t.contains("pig_spawn_egg"), "egg");
            check(t.contains("command_block"), "tower command block");
            for (String c : commands(t)) check(exec(c, new Vec3(0, 100, 0)), "exec give");
         });
         step("sp mob_chest", () -> {
            String t = run("nbt2summon mob_chest");
            for (String c : commands(t)) check(exec(c, new Vec3(20, 100, 0)), "exec chest");
            String chest = computeServer(s -> {
               var be = s.overworld().getBlockEntity(new net.minecraft.core.BlockPos(20, 100, 0));
               return be == null ? "null" : be.saveWithoutMetadata(s.registryAccess()).toString();
            });
            log("  chest@20,100,0: " + chest.substring(0, Math.min(400, chest.length())));
            check(chest.contains("pig_spawn_egg") && chest.contains("zombie_spawn_egg") && chest.contains("chicken_spawn_egg"), "eggs for each mob");
            check(chest.contains("command_block"), "command block in chest");
            check(chest.contains("iron_sword"), "mob items in chest");
         });
         step("sp spawner with settings", () -> {
            String t = run("nbt2summon spawner delay:5 count:2 range:10 blocklight:7");
            for (String c : commands(t)) check(exec(c, new Vec3(22, 100, 0)), "exec spawner");
            String sp1 = computeServer(s -> {
               var be = s.overworld().getBlockEntity(new net.minecraft.core.BlockPos(22, 100, 0));
               return be == null ? "null" : be.saveWithoutMetadata(s.registryAccess()).toString();
            });
            log("  spawner: " + sp1.substring(0, Math.min(400, sp1.length())));
            check(sp1.contains("SpawnCount:2s") && sp1.contains("RequiredPlayerRange:10s"), "settings applied");
         });
         step("sp citizens (UUID v2 NPC)", () -> {
            cmd("kill @e[type=!player]");
            ctx.waitTicks(10);
            cmd("summon zombie 0.5 100 4.5 {NoAI:1b,PersistenceRequired:1b,Tags:[\"npc\"],CustomName:\"Guard\",CustomNameVisible:1b,Glowing:1b,UUID:[I;305419896,8192,-2147483648,1],equipment:{mainhand:{id:\"minecraft:diamond_sword\",count:1},head:{id:\"minecraft:iron_helmet\",count:1}}}");
            ctx.waitTicks(10);
            lookEntity("zombie", 0.6);
            String t = run("nbt2summon citizens");
            log("  citizens:\n" + t);
            check(t.contains("/npc create"), "npc create");
            check(t.contains("setequipment") && t.contains("weapon.mainhand"), "equipment");
            check(t.contains("NPC Citizens"), "detected as NPC");
         });
         step("sp self as mannequin", () -> {
            Set<Path> before = files();
            ctx.runOnClient(c -> Nbt2SummonMod.start(Mode.BASIC, Options.fromConfig(), c.player));
            String t = waitNew(before, "self");
            check(t.contains("minecraft:mannequin") && t.contains("profile"), "mannequin+profile");
            for (String c : commands(t)) check(exec(c, new Vec3(24, 100, 0)), "exec mannequin");
         });

         step("sp format:both +copy", () -> {
            cmd("kill @e[type=!player]");
            summonTower();
            lookEntity("pig", 0.3);
            Set<Path> before = files();
            ctx.runOnClient(c -> c.player.connection.sendCommand("nbt2summon format:both +copy"));
            waitNew(before, "both");
            ctx.waitTicks(3);
            Set<Path> now = files(); now.removeAll(before);
            log("  new files: " + now.stream().map(p -> p.getFileName().toString()).toList());
            check(now.stream().anyMatch(p -> p.toString().endsWith(".mcfunction")) && now.stream().anyMatch(p -> p.toString().endsWith(".txt")), "txt + mcfunction");
            String clip = ctx.computeOnClient(c -> c.keyboardHandler.getClipboard());
            check(clip.startsWith("/summon minecraft:pig"), "clipboard: " + clip.substring(0, Math.min(60, clip.length())));
         });
         step("sp area", () -> {
            cmd("summon cow 3.5 100 2.5 {NoAI:1b}");
            cmd("summon sheep -2.5 100 2.5 {NoAI:1b,Color:3b}");
            ctx.waitTicks(5);
            String t = run("nbt2summon area 10");
            log("  area lines: " + commands(t).size());
            check(t.contains("minecraft:cow") && t.contains("minecraft:sheep") && t.contains("minecraft:pig") && !t.contains("summon minecraft:zombie"), "area roots only");
         });
         step("sp history + paste", () -> {
            ctx.runOnClient(c -> c.player.connection.sendCommand("nbt2summon history 3"));
            ctx.waitTicks(5);
            String name = Output.pasteCandidates().stream().filter(n -> n.startsWith("Pig") && n.endsWith(".txt")).findFirst().orElseThrow();
            int before = countAt(new Vec3(0.5, 100, 0.5), 2);
            ctx.runOnClient(c -> c.player.connection.sendCommand("nbt2summon paste " + name));
            ctx.waitTicks(40);
            int after = countAt(new Vec3(0.5, 101, 0.5), 3);
            log("  paste " + name + ": entities near player " + before + " -> " + after);
            check(after >= before + 3, "pasted tower summoned");
            cmd("kill @e[type=!player]");
         });
         step("sp trade", () -> {
            cmd("kill @e[type=!player]");
            ctx.waitTicks(5);
            cmd("summon villager 0.5 100 4.5 {NoAI:1b,VillagerData:{profession:\"minecraft:librarian\",level:2,type:\"minecraft:plains\"},Offers:{Recipes:[{buy:{id:\"minecraft:emerald\",count:3},sell:{id:\"minecraft:bookshelf\",count:1},maxUses:12}]}}");
            ctx.waitTicks(5);
            lookEntity("villager", 0.5);
            String t = run("nbt2summon trade");
            check(t.contains("Offers") && t.contains("bookshelf"), "offers");
            cmd("kill @e[type=!player]");
         });

         // ---------------- GUI
         cmd("kill @e[type=!player]");
         summonTower();
         lookEntity("pig", 0.3);
         step("gui hotkey N opens screen", () -> {
            ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_N);
            ctx.waitForScreen(Nbt2SummonScreen.class);
            ctx.waitTicks(5);
            ctx.takeScreenshot("gui_main");
         });
         step("gui flag button cycles + tooltip", () -> {
            String label = Flag.values()[0].label();
            double[] p = widget(label);
            hover(p);
            ctx.takeScreenshot("gui_tooltip");
            String beforeTxt = ctx.computeOnClient(c -> msgOf(c.gui.screen(), label));
            clickAt(p);
            String afterTxt = ctx.computeOnClient(c -> msgOf(c.gui.screen(), label));
            log("  flag button: '" + beforeTxt + "' -> '" + afterTxt + "'");
            check(!beforeTxt.equals(afterTxt), "flag state changed");
            clickAt(p); clickAt(p); // back to default
         });
         step("gui spawner fields", () -> {
            String modeLabel = T.tr("gui.mode");
            for (int i = 0; i < Mode.values().length && !ctx.computeOnClient(c -> hasEditBox(c.gui.screen())); i++) {
               clickAt(widget(modeLabel));
            }
            check(ctx.computeOnClient(c -> hasEditBox(c.gui.screen())), "spawner edit boxes visible");
            ctx.takeScreenshot("gui_spawner");
            String saveLabel = T.tr("gui.save");
            boolean saveOnScreen = ctx.computeOnClient(c -> {
               for (var ch : c.gui.screen().children()) if (ch instanceof AbstractWidget w && w.visible && w.getMessage().getString().contains(saveLabel)) return w.getBottom() <= c.gui.screen().height;
               return false;
            });
            check(saveOnScreen, "Save button inside the screen");
            ctx.getInput().setCursorPos(100, 300);
            for (int i = 0; i < 6; i++) { ctx.getInput().scroll(-1); ctx.waitTicks(2); }
            ctx.takeScreenshot("gui_spawner_scrolled");
            int visibleBoxes = ctx.computeOnClient(c -> { int n = 0; for (var ch : c.gui.screen().children()) if (ch instanceof EditBox e && e.visible) n++; return n; });
            log("  visible spawner fields after scroll: " + visibleBoxes);
            check(visibleBoxes == SpawnerSettings.Key.values().length, "all spawner fields reachable by scrolling");

            // ввести неверное значение в первое поле и нажать «Сохранить»
            ctx.runOnClient(c -> { for (var ch : c.gui.screen().children()) if (ch instanceof EditBox e) { c.gui.screen().setFocused(e); e.setValue(""); break; } });
            ctx.getInput().typeChars("99999");
            ctx.waitTicks(2);
            clickAt(widget(T.tr("gui.save")));
            ctx.waitTicks(3);
            ctx.takeScreenshot("gui_spawner_error");
            check(ctx.computeOnClient(c -> c.gui.screen() instanceof Nbt2SummonScreen), "screen stays open on invalid value");
            ctx.runOnClient(c -> { for (var ch : c.gui.screen().children()) if (ch instanceof EditBox e) { e.setValue("7"); break; } });
            Set<Path> before = files();
            clickAt(widget(T.tr("gui.save")));
            String t = waitNew(before, "gui spawner save");
            check(t.contains("spawner") && t.contains("Delay:7"), "spawner via gui: " + t.substring(0, Math.min(200, t.length())));
         });
         step("gui settings persisted", () -> {
            String json = Files.readString(FabricLoader.getInstance().getConfigDir().resolve("nbt2summon.json"));
            log("  config: " + json.replace("\n", " "));
            check(json.contains("SPAWNER") && json.contains("\"delay\": \"7\""), "config saved");
            // вернуть режим по умолчанию
            Config.get().guiMode = "BASIC"; Config.get().spawner.clear(); Config.save();
         });
         step("tab-completion of flags", () -> {
            ctx.setScreen(() -> new net.minecraft.client.gui.screens.ChatScreen("/nbt2summon extended +pa", false));
            ctx.waitTicks(5);
            ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_TAB);
            ctx.waitTicks(10);
            ctx.takeScreenshot("chat_suggest");
            ctx.setScreen(() -> null);
         });
         server = null;
      }
   }

   private static String msgOf(Screen s, String needle) {
      for (var ch : s.children()) if (ch instanceof AbstractWidget w && w.getMessage().getString().contains(needle)) return w.getMessage().getString();
      return "";
   }

   private static boolean hasEditBox(Screen s) {
      if (s == null) return false;
      for (var ch : s.children()) if (ch instanceof EditBox) return true;
      return false;
   }

   // ================================================================= dedicated server, no OP
   private void dedicated() throws Exception {
      Properties props = new Properties();
      props.setProperty("online-mode", "false");
      props.setProperty("difficulty", "normal");
      try (TestDedicatedServerContext ded = ctx.worldBuilder().createServer(props)) {
         server = ded;
         try (TestDedicatedServerConnection conn = ded.connect()) {
            conn.waitForChunksRender();
            cmd("time set noon");
            resetArea();
            cmd("setblock 0 100 3 chest");
            cmd("item replace block 0 100 3 container.4 with minecraft:diamond 7");
            cmd("setblock 3 100 3 chest[type=left,facing=north]");
            cmd("setblock 4 100 3 chest[type=right,facing=north]");
            cmd("item replace block 3 100 3 container.0 with minecraft:gold_ingot 3");
            cmd("item replace block 4 100 3 container.1 with minecraft:redstone 9");
            cmd("setblock -3 100 3 ender_chest");
            cmd("item replace entity @a enderchest.2 with minecraft:emerald 5");
            ctx.waitTicks(10);

            step("ded block without cache", () -> {
               lookBlock(0, 100, 3);
               String t = run("nbt2summon block");
               log("  " + t.trim());
               check(!t.contains("diamond"), "no items before opening");
            });
            step("ded chest cache", () -> {
               lookBlock(0, 100, 3);
               ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
               ctx.waitFor(c -> c.gui.screen() instanceof AbstractContainerScreen<?>, 100);
               ctx.waitTicks(5);
               ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
               ctx.waitTicks(5);
               String t = run("nbt2summon block");
               log("  " + t.trim());
               check(t.contains("diamond") && t.contains("Slot:4b"), "cached items");
            });
            step("ded double chest cache", () -> {
               lookBlock(3, 100, 3);
               ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
               ctx.waitFor(c -> c.gui.screen() instanceof AbstractContainerScreen<?>, 100);
               ctx.waitTicks(5);
               ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
               ctx.waitTicks(5);
               lookBlock(3, 100, 3);
               String a = run("nbt2summon block");
               lookBlock(4, 100, 3);
               String b = run("nbt2summon block");
               log("  right: " + a.trim());
               log("  left: " + b.trim());
               check(a.contains("type=left") && a.contains("gold_ingot") && !a.contains("redstone"), "left half (x=3)");
               check(b.contains("type=right") && b.contains("redstone") && b.contains("Slot:1b") && !b.contains("gold"), "right half (x=4)");
            });
            step("ded ender chest -> EnderItems", () -> {
               lookBlock(-3, 100, 3);
               ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
               ctx.waitFor(c -> c.gui.screen() instanceof AbstractContainerScreen<?>, 100);
               ctx.waitTicks(5);
               ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
               ctx.waitTicks(5);
               Set<Path> before = files();
               ctx.runOnClient(c -> Nbt2SummonMod.start(Mode.GIVE, Options.parse("+inventory"), c.player));
               String t = waitNew(before, "self give");
               log("  " + t.trim().replace("\n", " | "));
               check(t.contains("emerald"), "ender items cached (give)");
            });
            step("ded chest minecart cache", () -> {
               cmd("summon chest_minecart 0.5 100 3.5 {Tags:[\"cart\"],Items:[{Slot:2b,id:\"minecraft:apple\",count:4}]}");
               cmd("setblock 0 100 3 air");
               ctx.waitTicks(10);
               lookEntity("chest_minecart", 0.5);
               ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
               ctx.waitFor(c -> c.gui.screen() instanceof AbstractContainerScreen<?>, 100);
               ctx.waitTicks(5);
               ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
               ctx.waitTicks(5);
               String t = run("nbt2summon extended");
               log("  " + t.trim());
               check(t.contains("chest_minecart") && t.contains("apple"), "cart items");
               cmd("kill @e[tag=cart]");
            });
            step("ded server GUI while looking at entity (/invsee, /npc inventory emulation)", () -> {
               cmd("summon zombie 0.5 100 4.5 {NoAI:1b,PersistenceRequired:1b,Tags:[\"inv\"]}");
               ctx.waitTicks(5);
               lookEntity("zombie", 0.6);
               server.runOnServer(s -> {
                  var player = s.getPlayerList().getPlayers().get(0);
                  var cont = new net.minecraft.world.SimpleContainer(27);
                  cont.setItem(5, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BLAZE_ROD, 2));
                  player.openMenu(new net.minecraft.world.SimpleMenuProvider((id, inv, p) -> net.minecraft.world.inventory.ChestMenu.threeRows(id, inv, cont),
                     net.minecraft.network.chat.Component.literal("NPC inventory")));
               });
               ctx.waitFor(c -> c.gui.screen() instanceof AbstractContainerScreen<?>, 100);
               ctx.waitTicks(5);
               ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
               ctx.waitTicks(5);
               String t = run("nbt2summon extended +inventory");
               log("  " + t.trim());
               check(t.contains("blaze_rod"), "server GUI cached for looked-at entity");
            });
            step("ded tower without OP", () -> {
               cmd("kill @e[type=!player]");
               summonTower();
               lookEntity("pig", 0.3);
               String t = run("nbt2summon");
               check(t.contains("minecraft:pig") && t.contains("minecraft:zombie") && t.contains("minecraft:chicken"), "tower via client data");
            });
            step("ded trade cache from merchant screen", () -> {
               cmd("kill @e[type=!player]");
               cmd("summon villager 0.5 100 2.5 {NoAI:1b,VillagerData:{profession:\"minecraft:librarian\",level:2,type:\"minecraft:plains\"},Offers:{Recipes:[{buy:{id:\"minecraft:emerald\",count:3},sell:{id:\"minecraft:bookshelf\",count:1},maxUses:12}]}}");
               ctx.waitTicks(10);
               lookEntity("villager", 0.5);
               ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
               ctx.waitFor(c -> c.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.MerchantScreen, 100);
               ctx.waitTicks(5);
               ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
               ctx.waitTicks(5);
               String t = run("nbt2summon trade");
               log("  " + t.trim());
               check(t.contains("bookshelf"), "offers from screen");
               cmd("kill @e[type=!player]");
            });
            step("ded donkey inventory cache", () -> {
               cmd("summon donkey 0.5 100 2.5 {NoAI:1b,Tame:1b,ChestedHorse:1b,Items:[{Slot:3b,id:\"minecraft:carrot\",count:6}]}");
               ctx.waitTicks(10);
               lookEntity("donkey", 0.5);
               ctx.getInput().holdKey(o -> o.keyShift);
               ctx.waitTicks(3);
               ctx.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT);
               ctx.waitFor(c -> c.gui.screen() instanceof net.minecraft.client.gui.screens.inventory.HorseInventoryScreen, 100);
               ctx.getInput().releaseKey(o -> o.keyShift);
               ctx.waitTicks(5);
               ctx.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
               ctx.waitTicks(5);
               String t = run("nbt2summon extended +inventory");
               log("  " + t.trim());
               check(t.contains("carrot") && t.contains("ChestedHorse"), "donkey items");
               cmd("kill @e[type=!player]");
               summonTower();
            });
            step("ded no-permission detected fast", () -> {
               lookEntity("pig", 0.3);
               Set<Path> before = files();
               ctx.runOnClient(c -> c.player.connection.sendCommand("nbt2summon"));
               int ticks = 0;
               while (files().size() == before.size() && ticks < 200) { ctx.waitTick(); ticks++; }
               log("  file after " + ticks + " ticks");
               ctx.waitTicks(5);
               check(ticks < 40, "should not wait for 60-tick timeout");
            });
            step("ded with OP uses /data get", () -> {
               cmd("op Player0");
               ctx.waitTicks(20);
               lookEntity("pig", 0.3);
               String t = run("nbt2summon extended");
               log("  " + t.substring(0, Math.min(300, t.length())));
               check(t.contains("Invulnerable:1b") && t.contains("PersistenceRequired:1b"), "server-side fields present");
               check(t.contains("minecraft:chicken"), "passengers");
               lookBlock(-3, 100, 3);
               cmd("setblock -3 100 3 barrel");
               cmd("item replace block -3 100 3 container.0 with minecraft:cake 1");
               ctx.waitTicks(5);
               String b = run("nbt2summon block");
               log("  " + b.trim());
               check(b.contains("cake"), "block via /data get");
            });
         }
         server = null;
      }
   }

   // ================================================================= Mod Menu
   private void modMenu() throws Exception {
      ctx.waitFor(c -> c.gui.screen() instanceof TitleScreen, 600);
      check(FabricLoader.getInstance().isModLoaded("modmenu"), "modmenu loaded in dev");
      Screen cfg = ctx.computeOnClient(c -> {
         for (var ec : FabricLoader.getInstance().getEntrypointContainers("modmenu", Object.class)) {
            if (ec.getProvider().getMetadata().getId().equals("nbt2summon")) {
               Object api = ec.getEntrypoint();
               Object factory = api.getClass().getMethod("getModConfigScreenFactory").invoke(api);
               java.lang.reflect.Method create = Class.forName("com.terraformersmc.modmenu.api.ConfigScreenFactory").getMethod("create", Screen.class);
               return (Screen) create.invoke(factory, c.gui.screen());
            }
         }
         return null;
      });
      check(cfg instanceof Nbt2SummonScreen, "config factory returns screen");
      ctx.setScreen(() -> cfg);
      ctx.waitTicks(5);
      ctx.takeScreenshot("modmenu_config");
      ctx.setScreen(() -> {
         try {
            return (Screen) Class.forName("com.terraformersmc.modmenu.gui.ModsScreen").getConstructor(Screen.class).newInstance(new TitleScreen());
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      });
      ctx.waitTicks(10);
      ctx.takeScreenshot("modmenu_list");
      ctx.setScreen(TitleScreen::new);
   }
}
