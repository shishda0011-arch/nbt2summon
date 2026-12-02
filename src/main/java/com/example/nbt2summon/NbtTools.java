package com.example.nbt2summon;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.Villager;

/** Очистка NBT и построение команд. */
public final class NbtTools {
   public static final int COMMAND_BLOCK_LIMIT = 32500;
   private static final int CHEST_SLOTS = 27;

   private static final Set<String> STRIP_KEYS = Set.of(
      "Pos", "UUID", "sleeping_pos", "SleepingX", "SleepingY", "SleepingZ", "home_pos", "home_radius", "HomePosX", "HomePosY", "HomePosZ",
      "travel_pos", "TravelPosX", "TravelPosY", "TravelPosZ", "bound_pos", "BoundX", "BoundY", "BoundZ", "patrol_target", "PatrolTarget",
      "wander_target", "WanderTarget", "beam_target", "BeamTarget", "exit_portal", "ExitPortal", "APX", "APY", "APZ",
      "Paper.Origin", "Paper.OriginWorld", "Paper.SpawnReason", "Spigot.ticksLived"
   );
   private static final Pattern MOD_KEY_PATTERN = Pattern.compile("^Ev[A-Z].*");
   private static final Map<String, String> DEFAULTS = Map.ofEntries(
      Map.entry("AbsorptionAmount", "0.0f"), Map.entry("Air", "300s"), Map.entry("Age", "0"), Map.entry("ForcedAge", "0"),
      Map.entry("InLove", "0"), Map.entry("DeathTime", "0s"), Map.entry("HurtTime", "0s"), Map.entry("HurtByTimestamp", "0"),
      Map.entry("FallFlying", "0b"), Map.entry("fall_distance", "0.0d"), Map.entry("Rotation", "[0.0f,0.0f]"), Map.entry("PortalCooldown", "0"),
      Map.entry("CanPickUpLoot", "0b"), Map.entry("LeftHanded", "0b"), Map.entry("Invulnerable", "0b"), Map.entry("NoAI", "0b"),
      Map.entry("NoGravity", "0b"), Map.entry("Silent", "0b"), Map.entry("Glowing", "0b"), Map.entry("HasVisualFire", "0b"),
      Map.entry("PersistenceRequired", "0b"), Map.entry("Willing", "0b"), Map.entry("RestocksToday", "0"), Map.entry("CustomNameVisible", "0b"),
      Map.entry("Gossips", "[]"), Map.entry("Tags", "[]"), Map.entry("active_effects", "[]")
   );
   private static final Set<String> VOLATILE_KEYS = Set.of(
      "LastRestock", "LastGossipDecay", "Brain", "Fire", "Motion", "FoodLevel", "Xp", "HurtByTimestamp", "HurtTime", "PortalCooldown", "RestocksToday"
   );
   private static final List<String> EQUIPMENT_ORDER = List.of("mainhand", "offhand", "head", "chest", "legs", "feet", "body", "saddle");
   private static final List<String> BASIC_KEYS = List.of(
      "equipment", "Offers", "CustomName", "CustomNameVisible", "NoAI", "PersistenceRequired", "Silent", "Invulnerable",
      // манекен: скин и внешний вид
      "profile", "hidden_layers", "main_hand", "pose", "description", "hide_description", "immovable"
   );
   private static final Set<String> BLOCK_POSITION_KEYS = Set.of("x", "y", "z", "id");

   private NbtTools() {
   }

   // ---------------------------------------------------------------- очистка

   public static void prepareForSummon(CompoundTag nbt) {
      for (String key : STRIP_KEYS) {
         nbt.remove(key);
      }
      if (nbt.get("leash") instanceof IntArrayTag) {
         nbt.remove("leash");
      }
      stripBrainPositions(nbt);
      forEachPassenger(nbt, NbtTools::prepareForSummon);
   }

   private static void stripBrainPositions(CompoundTag nbt) {
      if (nbt.get("Brain") instanceof CompoundTag brain && brain.get("memories") instanceof CompoundTag memories) {
         for (String key : new ArrayList<>(memories.keySet())) {
            if (memories.get(key) instanceof CompoundTag memory) {
               Tag value = memory.get("value");
               boolean isGlobalPos = value instanceof CompoundTag c && c.contains("pos");
               boolean isBlockPos = value instanceof IntArrayTag arr && arr.getAsIntArray().length == 3;
               if (isGlobalPos || isBlockPos) {
                  memories.remove(key);
               }
            }
         }
      }
   }

   public static void compact(CompoundTag nbt) {
      for (String key : new ArrayList<>(nbt.keySet())) {
         if (VOLATILE_KEYS.contains(key) || MOD_KEY_PATTERN.matcher(key).matches()) {
            nbt.remove(key);
         }
      }
      for (Map.Entry<String, String> entry : DEFAULTS.entrySet()) {
         removeIfDefault(nbt, entry.getKey(), entry.getValue());
      }
      if (nbt.get("VillagerData") instanceof CompoundTag villagerData) {
         removeIfDefault(villagerData, "level", "1");
         removeIfDefault(villagerData, "profession", "\"minecraft:none\"");
         removeIfDefault(villagerData, "type", "\"minecraft:plains\"");
         if (villagerData.keySet().isEmpty()) {
            nbt.remove("VillagerData");
         }
      }
      if (nbt.get("active_effects") instanceof ListTag effects) {
         for (Tag element : effects) {
            if (element instanceof CompoundTag effect) {
               removeIfDefault(effect, "ambient", "0b");
               removeIfDefault(effect, "show_particles", "1b");
               removeIfDefault(effect, "show_icon", "1b");
            }
         }
      }
      if (nbt.get("Offers") instanceof CompoundTag offers && offers.get("Recipes") instanceof ListTag recipes) {
         for (Tag element : recipes) {
            if (element instanceof CompoundTag recipe) {
               removeIfDefault(recipe, "uses", "0");
               removeIfDefault(recipe, "demand", "0");
               removeIfDefault(recipe, "specialPrice", "0");
               removeIfDefault(recipe, "rewardExp", "1b");
               removeIfDefault(recipe, "xp", "1");
               removeIfDefault(recipe, "priceMultiplier", "0.0f");
            }
         }
      }
      forEachPassenger(nbt, NbtTools::compact);
   }

   private static void removeIfDefault(CompoundTag compound, String key, String defaultSnbt) {
      Tag element = compound.get(key);
      if (element != null && element.toString().equals(defaultSnbt)) {
         compound.remove(key);
      }
   }

   public static void removeKeyRecursive(CompoundTag nbt, String key) {
      nbt.remove(key);
      forEachPassenger(nbt, p -> removeKeyRecursive(p, key));
   }

   public static void forEachPassenger(CompoundTag nbt, java.util.function.Consumer<CompoundTag> action) {
      if (nbt.get("Passengers") instanceof ListTag passengers) {
         for (Tag element : passengers) {
            if (element instanceof CompoundTag passenger) {
               action.accept(passenger);
            }
         }
      }
   }

   public static int countPassengers(CompoundTag nbt) {
      int[] count = {0};
      forEachPassenger(nbt, p -> count[0] += 1 + countPassengers(p));
      return count[0];
   }

   public static CompoundTag stripBlockPosition(CompoundTag nbt) {
      CompoundTag copy = nbt.copy();
      for (String key : BLOCK_POSITION_KEYS) {
         copy.remove(key);
      }
      return copy;
   }

   // ---------------------------------------------------------------- режимы

   /** Базовый NBT: только основные ключи, пассажиры сохраняются (тоже в базовом виде). */
   public static CompoundTag buildBasic(CompoundTag full) {
      CompoundTag basic = new CompoundTag();
      Tag id = full.get("id");
      if (id != null) {
         basic.put("id", id.copy());
      }
      for (String key : BASIC_KEYS) {
         Tag element = full.get(key);
         if (element != null) {
            basic.put(key, element.copy());
         }
      }
      if (full.get("Passengers") instanceof ListTag passengers) {
         ListTag list = new ListTag();
         for (Tag element : passengers) {
            if (element instanceof CompoundTag passenger) {
               list.add(buildBasic(passenger));
            }
         }
         basic.put("Passengers", list);
      }
      return basic;
   }

   public static void applyAvlData(CompoundTag nbt) {
      nbt.putBoolean("Bukkit.Aware", false);
      CompoundTag values = nbt.get("BukkitValues") instanceof CompoundTag existing ? existing : new CompoundTag();
      values.putBoolean("antivillagerlag:marker", false);
      for (String key : List.of("antivillagerlag:cooldown", "antivillagerlag:levelcooldown", "antivillagerlag:time")) {
         if (!values.contains(key)) {
            values.putLong(key, 0L);
         }
      }
      nbt.put("BukkitValues", values);
   }

   public static void applyTradeFlags(CompoundTag nbt, Entity target) {
      nbt.remove("attributes");
      nbt.remove("Health");
      nbt.remove("active_effects");
      nbt.putBoolean("Invulnerable", true);
      nbt.putBoolean("Silent", true);
      nbt.putBoolean("NoAI", true);
      nbt.putBoolean("OnGround", true);
      nbt.putBoolean("PersistenceRequired", true);
      if (target instanceof Villager) {
         CompoundTag villagerData = nbt.get("VillagerData") instanceof CompoundTag existing ? existing : new CompoundTag();
         villagerData.putInt("level", 99);
         nbt.put("VillagerData", villagerData);
      }
   }

   /** Все предметы моба (экипировка + инвентарь + эндер-сундук игрока), включая всех пассажиров. */
   public static List<CompoundTag> collectItems(CompoundTag mobNbt, boolean player) {
      List<CompoundTag> items = new ArrayList<>();
      if (mobNbt.get("equipment") instanceof CompoundTag equipment) {
         List<String> keys = new ArrayList<>(equipment.keySet());
         keys.sort(Comparator.comparingInt(k -> {
            int index = EQUIPMENT_ORDER.indexOf(k);
            return index < 0 ? EQUIPMENT_ORDER.size() : index;
         }));
         for (String key : keys) {
            // у игрока предмет в главной руке уже лежит в Inventory
            boolean duplicate = player && key.equals("mainhand") && mobNbt.contains("Inventory");
            if (!duplicate && equipment.get(key) instanceof CompoundTag stack) {
               CompoundTag item = stack.copy();
               item.remove("Slot");
               items.add(item);
            }
         }
      }
      for (String listKey : List.of("Items", "Inventory", "EnderItems")) {
         if (mobNbt.get(listKey) instanceof ListTag list) {
            for (Tag element : list) {
               if (element instanceof CompoundTag stack) {
                  CompoundTag item = stack.copy();
                  item.remove("Slot");
                  items.add(item);
               }
            }
         }
      }
      forEachPassenger(mobNbt, p -> items.addAll(collectItems(p, false)));
      return items;
   }

   public static Identifier spawnEggId(Identifier entityId) {
      Identifier eggId = Identifier.fromNamespaceAndPath(entityId.getNamespace(), entityId.getPath() + "_spawn_egg");
      return BuiltInRegistries.ITEM.containsKey(eggId) ? eggId : Identifier.fromNamespaceAndPath("minecraft", "pig_spawn_egg");
   }

   /** Яйцо призыва с полным NBT моба. */
   public static CompoundTag eggItem(Identifier entityId, CompoundTag mobNbt) {
      CompoundTag components = new CompoundTag();
      components.put("minecraft:entity_data", mobNbt.copy());
      Tag customName = mobNbt.get("CustomName");
      if (customName != null) {
         components.put("minecraft:custom_name", customName.copy());
      }
      CompoundTag egg = new CompoundTag();
      egg.putString("id", spawnEggId(entityId).toString());
      egg.putInt("count", 1);
      egg.put("components", components);
      return egg;
   }

   /** Командный блок, который при активации выполняет команду (например, призывает всю башню). */
   public static CompoundTag commandBlockItem(String command, String name) {
      CompoundTag blockData = new CompoundTag();
      blockData.putString("id", "minecraft:command_block");
      blockData.putString("Command", command.startsWith("/") ? command.substring(1) : command);
      CompoundTag components = new CompoundTag();
      components.put("minecraft:block_entity_data", blockData);
      components.putString("minecraft:custom_name", name);
      CompoundTag item = new CompoundTag();
      item.putString("id", "minecraft:command_block");
      item.putInt("count", 1);
      item.put("components", components);
      return item;
   }

   /** Предмет в синтаксисе аргумента item: id[компонент=значение,...] (без количества). */
   public static String itemArgument(CompoundTag item) {
      StringBuilder sb = new StringBuilder(item.getStringOr("id", "minecraft:air"));
      if (item.get("components") instanceof CompoundTag components && !components.keySet().isEmpty()) {
         List<String> parts = new ArrayList<>();
         for (String key : components.keySet()) {
            parts.add(key.startsWith("!") ? key : key + "=" + components.get(key));
         }
         sb.append('[').append(String.join(",", parts)).append(']');
      }
      return sb.toString();
   }

   /** Перевод предмета из NBT {id,count,components} в синтаксис /give. */
   public static String giveCommand(CompoundTag item) {
      StringBuilder sb = new StringBuilder("/give @p ").append(itemArgument(item));
      int count = item.getIntOr("count", 1);
      if (count != 1) {
         sb.append(' ').append(count);
      }
      return sb.toString();
   }

   /** Все сущности башни: сама сущность и пассажиры любой глубины (каждая — без своих Passengers). */
   private static void collectTower(CompoundTag nbt, List<CompoundTag> out) {
      CompoundTag self = nbt.copy();
      self.remove("Passengers");
      out.add(self);
      forEachPassenger(nbt, p -> collectTower(p, out));
   }

   /**
    * Сундук(и): все предметы моба и пассажиров, затем яйца призыва — по одному на каждую сущность башни
    * (яйца в ванилле не призывают пассажиров) — и командный блок, который призывает всю башню целиком.
    * @param report NBT с id и Passengers
    */
   public static List<String> chestCommands(CompoundTag report, boolean player, IntFunction<String> chestPos, String summonCommand) {
      List<CompoundTag> items = collectItems(report, player);
      List<CompoundTag> extras = new ArrayList<>();
      if (!player) {
         List<CompoundTag> tower = new ArrayList<>();
         collectTower(report, tower);
         for (CompoundTag mob : tower) {
            String id = mob.getStringOr("id", "");
            if (!id.isEmpty()) {
               extras.add(eggItem(Identifier.parse(id), mob));
            }
         }
         if (tower.size() > 1) {
            extras.add(commandBlockItem(summonCommand, T.tr("chest.tower_block", tower.size())));
         }
      }
      List<String> combined = layoutChests(items, extras, chestPos);
      if (combined.stream().allMatch(c -> c.length() <= COMMAND_BLOCK_LIMIT)) {
         return combined;
      }
      List<String> commands = new ArrayList<>(layoutChests(items, List.of(), chestPos));
      for (CompoundTag extra : extras) {
         commands.add(giveCommand(extra));
      }
      return commands;
   }

   private static List<String> layoutChests(List<CompoundTag> items, List<CompoundTag> extras, IntFunction<String> chestPos) {
      List<String> result = new ArrayList<>();
      List<CompoundTag> all = new ArrayList<>(items);
      all.addAll(extras);
      int chestCount = (all.size() + CHEST_SLOTS - 1) / CHEST_SLOTS;
      for (int i = 0; i < chestCount; i++) {
         ListTag list = new ListTag();
         for (int j = i * CHEST_SLOTS; j < Math.min(all.size(), (i + 1) * CHEST_SLOTS); j++) {
            CompoundTag copy = all.get(j).copy();
            copy.putByte("Slot", (byte) (j % CHEST_SLOTS));
            list.add(copy);
         }
         CompoundTag chest = new CompoundTag();
         chest.put("Items", list);
         result.add("/setblock " + chestPos.apply(i) + " minecraft:chest" + chest);
      }
      return result;
   }

   /** /setblock спавнера: SpawnData с мобом (пассажиры спавнятся вместе с ним) + все настройки спавнера. */
   public static String spawnerCommand(String pos, CompoundTag mobNbt, SpawnerSettings settings) {
      CompoundTag spawnData = new CompoundTag();
      spawnData.put("entity", mobNbt.copy());
      CompoundTag spawner = new CompoundTag();
      settings.apply(spawner, spawnData);
      spawner.put("SpawnData", spawnData);
      return "/setblock " + pos + " minecraft:spawner" + spawner;
   }

   /**
    * Игрок → манекен (minecraft:mannequin, 1.21.9+): скин из профиля, экипировка, имя.
    * extended — дополнительно эффекты, теги и поворот.
    */
   public static CompoundTag toMannequin(CompoundTag playerNbt, Tag profile, Tag mainHand, Tag name, boolean crouching, boolean extended) {
      CompoundTag m = new CompoundTag();
      if (profile != null) {
         m.put("profile", profile.copy());
      }
      CompoundTag equipment = playerNbt.get("equipment") instanceof CompoundTag eq ? eq.copy() : new CompoundTag();
      if (mainHand != null && !equipment.contains("mainhand")) {
         equipment.put("mainhand", mainHand.copy());
      }
      if (!equipment.keySet().isEmpty()) {
         m.put("equipment", equipment);
      }
      if (name != null) {
         m.put("CustomName", name.copy());
         m.putBoolean("CustomNameVisible", true);
      }
      m.putBoolean("hide_description", true);
      if (crouching) {
         m.putString("pose", "crouching");
      }
      if (extended) {
         for (String key : List.of("active_effects", "Tags", "Rotation", "Glowing", "Invulnerable")) {
            Tag e = playerNbt.get(key);
            if (e != null) {
               m.put(key, e.copy());
            }
         }
      }
      return m;
   }

   public static String largestKeys(CompoundTag nbt) {
      return new ArrayList<>(nbt.keySet()).stream()
         .sorted(Comparator.<String>comparingInt(k -> nbt.get(k).toString().length()).reversed())
         .limit(5L)
         .map(k -> k + " (" + nbt.get(k).toString().length() + ")")
         .collect(Collectors.joining(", "));
   }
}
