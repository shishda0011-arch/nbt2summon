package com.example.nbt2summon;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.Team;

/**
 * NPC плагина Citizens (сервер Spigot/Paper). Мод клиентский, поэтому NPC распознаются по тому, что видит клиент:
 * Citizens выдаёт своим NPC UUID версии 2. Экспорт — набор команд /npc для повторного создания NPC.
 */
public final class Citizens {
   private static final Map<String, String> SLOTS = Map.of(
      "mainhand", "hand", "offhand", "off_hand", "head", "helmet", "chest", "chestplate",
      "legs", "leggings", "feet", "boots", "body", "body", "saddle", "saddle"
   );
   private static final List<String> SLOT_ORDER = List.of("head", "chest", "legs", "feet", "offhand", "body", "saddle", "mainhand");

   private Citizens() {
   }

   /** NPC Citizens: UUID версии 2 (у обычных игроков и мобов — версии 4/3). */
   public static boolean isNpc(Entity entity) {
      return entity != null && entity.getUUID().version() == 2;
   }

   // ---------------------------------------------------------------- профиль/скин

   /** Профиль сущности, как его видит клиент: игрок/NPC-игрок или манекен (в т. ч. NPC Citizens типа MANNEQUIN). */
   public static GameProfile profile(Entity entity) {
      if (entity instanceof Player player) {
         return player.getGameProfile();
      }
      if (entity instanceof Mannequin) {
         ResolvableProfile component = entity.get(DataComponents.PROFILE);
         if (component != null) {
            return component.partialProfile();
         }
      }
      return null;
   }

   /**
    * Скин (свойство textures). Сначала из профиля сущности; если его там нет — из списка игроков
    * (Citizens отправляет скин NPC через список игроков, а потом убирает NPC из TAB).
    */
   public static Property textures(Entity entity) {
      GameProfile profile = profile(entity);
      Property found = first(profile);
      if (found == null && Minecraft.getInstance().getConnection() != null) {
         PlayerInfo entry = Minecraft.getInstance().getConnection().getPlayerInfo(entity.getUUID());
         if (entry != null) {
            found = first(entry.getProfile());
         }
      }
      return found;
   }

   private static Property first(GameProfile profile) {
      if (profile == null) {
         return null;
      }
      PropertyMap properties = profile.properties();
      for (Property property : properties.get("textures")) {
         return property;
      }
      return null;
   }

   /** Имя профиля, допустимое для игры: только [A-Za-z0-9_], до 16 символов (у NPC имя бывает с цветами/пробелами). */
   private static String safeName(String raw) {
      String name = raw == null ? "" : raw.replaceAll("§.", "").replaceAll("[^A-Za-z0-9_]", "");
      if (name.length() > 16) {
         name = name.substring(0, 16);
      }
      return name.isEmpty() ? "NPC" : name;
   }

   /**
    * Профиль со скином в NBT для mannequin.profile: {id, name, properties:[{name:"textures", value, signature}]}.
    * Собирается вручную, чтобы неподходящее имя NPC не ломало сохранение скина.
    */
   public static Tag profileNbt(Entity entity) {
      GameProfile profile = profile(entity);
      Property skin = textures(entity);
      if (profile == null && skin == null) {
         return null;
      }
      CompoundTag nbt = new CompoundTag();
      nbt.put("id", new IntArrayTag(UUIDUtil.uuidToIntArray(profile != null && profile.id() != null ? profile.id() : entity.getUUID())));
      nbt.putString("name", safeName(profile != null ? profile.name() : entity.getName().getString()));
      if (skin != null && skin.value() != null) {
         CompoundTag property = new CompoundTag();
         property.putString("name", "textures");
         property.putString("value", skin.value());
         if (skin.signature() != null) {
            property.putString("signature", skin.signature());
         }
         ListTag properties = new ListTag();
         properties.add(property);
         nbt.put("properties", properties);
      }
      return nbt;
   }

   // ---------------------------------------------------------------- имя

   /** Текст → MiniMessage (Citizens понимает его в именах и голограммах). */
   public static String miniMessage(Component text) {
      StringBuilder sb = new StringBuilder();
      text.visit((style, string) -> {
         if (string.isEmpty()) {
            return Optional.empty();
         }
         List<String> close = new ArrayList<>();
         TextColor color = style.getColor();
         if (color != null) {
            sb.append("<color:").append(color.formatValue().toLowerCase(Locale.ROOT)).append('>');
            close.add(0, "</color>");
         }
         decorate(sb, close, style.isBold(), "b");
         decorate(sb, close, style.isItalic(), "i");
         decorate(sb, close, style.isUnderlined(), "u");
         decorate(sb, close, style.isStrikethrough(), "st");
         decorate(sb, close, style.isObfuscated(), "obf");
         sb.append(string.replace("\\", "\\\\").replace("<", "\\<"));
         close.forEach(sb::append);
         return Optional.empty();
      }, Style.EMPTY);
      return sb.toString().replace('\n', ' ').trim();
   }

   private static void decorate(StringBuilder sb, List<String> close, boolean on, String tag) {
      if (on) {
         sb.append('<').append(tag).append('>');
         close.add(0, "</" + tag + ">");
      }
   }

   /** Имя так, как его видит игрок: своё имя или имя профиля с префиксом/суффиксом команды. */
   public static Component displayName(Entity entity) {
      if (entity.getCustomName() != null) {
         return entity.getCustomName();
      }
      return entity.getDisplayName();
   }

   /** Голограммы над NPC (text_display и невидимые стойки с именем), сверху вниз. */
   public static List<Component> holograms(Entity entity) {
      double top = entity.getY() + entity.getBbHeight();
      AABB box = new AABB(entity.getX() - 0.6, top - 0.3, entity.getZ() - 0.6, entity.getX() + 0.6, top + 4.0, entity.getZ() + 0.6);
      List<Entity> found = new ArrayList<>(entity.level().getEntities(entity, box, e ->
         e instanceof Display.TextDisplay || e instanceof ArmorStand stand && stand.isInvisible() && stand.hasCustomName()));
      found.sort(Comparator.<Entity>comparingDouble(e -> e.getY()).reversed());
      List<Component> lines = new ArrayList<>();
      for (Entity e : found) {
         Component line = e instanceof Display.TextDisplay display ? display.getText() : e.getCustomName();
         if (line != null && !line.getString().isBlank()) {
            lines.add(line);
         }
      }
      return lines;
   }

   private static boolean nameplateHidden(Entity entity) {
      Team team = entity.getTeam();
      return team != null && team.getNameTagVisibility() == Team.Visibility.NEVER;
   }

   // ---------------------------------------------------------------- команды

   private static String num(double v) {
      String s = String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
      return s.equals("-0") ? "0" : s;
   }

   /**
    * Команды Citizens для создания копии NPC (или любого моба/игрока как NPC).
    * Экипировка выдаётся через руку: /item replace … weapon.mainhand + /npc setequipment <слот> hand.
    */
   public static List<String> commands(Entity target, CompoundTag nbt, Options opts) {
      List<String> out = new ArrayList<>();
      boolean player = target instanceof Player;
      String type = player ? "PLAYER" : BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).getPath().toUpperCase(Locale.ROOT);
      String name = miniMessage(displayName(target));
      if (name.isBlank()) {
         name = target.getName().getString();
      }
      String plainName = displayName(target).getString().trim();
      List<Component> holograms = new ArrayList<>(holograms(target));
      boolean hidden = nameplateHidden(target);
      if (hidden && !holograms.isEmpty()) {
         // имя скрыто, а над NPC голограмма: нижняя строка — это и есть видимое имя
         Component nameLine = holograms.remove(holograms.size() - 1);
         name = miniMessage(nameLine);
         plainName = nameLine.getString().trim();
         hidden = false;
      }

      out.add("# NBT2Summon -> Citizens: " + plainName + (isNpc(target) ? " (NPC Citizens)" : ""));
      out.add("# " + T.tr("citizens.hint.hand"));
      if (opts.pos == PosMode.ABSOLUTE) {
         out.add("/tp @s " + num(target.getX()) + " " + num(target.getY()) + " " + num(target.getZ()) + " " + num(target.getYRot()) + " " + num(target.getXRot()));
      } else {
         out.add("# " + T.tr("citizens.hint.position"));
      }
      StringBuilder create = new StringBuilder("/npc create ").append(name).append(" --type ").append(type);
      if (target instanceof LivingEntity living && living.isBaby()) {
         create.append(" -b");
      }
      if (hidden) {
         create.append(" --nameplate false");
      }
      out.add(create.toString());

      if (player || target instanceof Mannequin) {
         Property skin = textures(target);
         GameProfile profile = profile(target);
         if (skin != null && skin.value() != null) {
            String skinName = profile == null ? "npc" : safeName(profile.name());
            out.add("/npc skin -t " + skinName + " " + skin.value() + (skin.signature() != null ? " " + skin.signature() : ""));
         } else {
            out.add("# " + T.tr("citizens.hint.no_skin"));
         }
      }

      if (nbt.get("equipment") instanceof CompoundTag equipment && !equipment.keySet().isEmpty()) {
         for (String slot : SLOT_ORDER) {
            if (equipment.get(slot) instanceof CompoundTag item) {
               int count = item.getIntOr("count", 1);
               out.add("/item replace entity @s weapon.mainhand with " + NbtTools.itemArgument(item) + (count != 1 ? " " + count : ""));
               out.add("/npc setequipment " + SLOTS.get(slot) + " hand");
            }
         }
         out.add("/item replace entity @s weapon.mainhand with minecraft:air");
      }

      if (target.isCurrentlyGlowing() || nbt.getBooleanOr("Glowing", false)) {
         out.add("/npc glowing");
      }
      if (!player && (target.isSilent() || nbt.getBooleanOr("Silent", false))) {
         out.add("/npc vsound -n");
      }
      if (target.isCrouching()) {
         out.add("/npc entitypose SNEAKING");
      }
      for (Component line : holograms) {
         if (!line.getString().trim().equals(plainName)) {
            out.add("/npc hologram add " + miniMessage(line));
         }
      }
      return out;
   }
}
