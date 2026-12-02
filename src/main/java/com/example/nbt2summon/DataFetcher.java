package com.example.nbt2summon;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.HorseInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerData;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Получение NBT: со встроенного сервера (одиночная игра), через /data get у удалённого сервера
 * (очередь запросов, по одному за раз) или из данных клиента, если прав на /data нет.
 */
public final class DataFetcher {
   private static final int RESPONSE_TIMEOUT_TICKS = 60;
   private static final int PLAYER_MAIN_SLOTS = 36;

   private static final Map<UUID, Tag> OFFERS_CACHE = new HashMap<>();
   private static UUID merchantEntity;
   private static MerchantOffers lastOffers;
   private static final Map<UUID, CompoundTag> HORSE_CACHE = new HashMap<>();
   private static UUID horseEntity;
   private static AbstractContainerMenu horseHandler;

   /** Содержимое контейнеров, открытых игроком (без прав OP): блоки по координатам, сущности по UUID. */
   private static final Map<BlockPos, ListTag> BLOCK_CONTAINER_CACHE = new HashMap<>();
   private static final Map<UUID, ListTag> ENTITY_CONTAINER_CACHE = new HashMap<>();
   private static ListTag enderCache;
   private static AbstractContainerMenu containerHandler;
   private static Runnable containerSnapshot;

   private static final Deque<Request> QUEUE = new ArrayDeque<>();
   private static Request current;
   private static boolean noPermission;
   /** Сколько тиков ещё скрывать строку «...<--[HERE]» после ответа «Unknown or incomplete command». */
   private static int swallowContextTicks;

   private DataFetcher() {
   }

   private static final class Request {
      final String command;
      final boolean block;
      final java.util.function.Consumer<CompoundTag> ok;
      final Runnable fail;
      int ticksLeft = RESPONSE_TIMEOUT_TICKS;

      Request(String command, boolean block, java.util.function.Consumer<CompoundTag> ok, Runnable fail) {
         this.command = command;
         this.block = block;
         this.ok = ok;
         this.fail = fail;
      }
   }

   public static boolean busy() {
      return current != null || !QUEUE.isEmpty();
   }

   /** Сбросить флаг «нет прав» перед новой командой пользователя. */
   public static void newSession() {
      noPermission = false;
   }

   // ---------------------------------------------------------------- сущности

   /** Получить NBT для списка сущностей. Результат приходит в клиентском потоке; null — не удалось. */
   public static void fetchEntities(List<Entity> targets, Mode mode, BiConsumer<List<CompoundTag>, List<String>> done) {
      Minecraft client = Minecraft.getInstance();
      MinecraftServer server = client.getSingleplayerServer();
      Set<String> warnings = new LinkedHashSet<>();
      if (server != null) {
         ResourceKey<Level> worldKey = client.level.dimension();
         server.execute(() -> {
            List<CompoundTag> result = new ArrayList<>();
            ServerLevel world = server.getLevel(worldKey);
            for (Entity target : targets) {
               try {
                  Entity serverEntity = world == null ? null : world.getEntity(target.getUUID());
                  result.add(serialize(serverEntity != null ? serverEntity : target, warnings));
               } catch (IllegalStateException e) {
                  warnings.add(e.getMessage());
                  result.add(null);
               }
            }
            client.execute(() -> done.accept(result, new ArrayList<>(warnings)));
         });
         return;
      }

      CompoundTag[] results = new CompoundTag[targets.size()];
      int[] left = {targets.size()};
      if (targets.isEmpty()) {
         done.accept(new ArrayList<>(), new ArrayList<>());
         return;
      }
      for (int i = 0; i < targets.size(); i++) {
         int index = i;
         Entity target = targets.get(i);
         Runnable complete = () -> {
            if (--left[0] == 0) {
               done.accept(new ArrayList<>(List.of(results)), new ArrayList<>(warnings));
            }
         };
         enqueue(new Request("data get entity " + target.getStringUUID(), false, nbt -> {
            results[index] = nbt;
            complete.run();
         }, () -> {
            try {
               results[index] = buildClientNbt(target, mode, warnings);
            } catch (RuntimeException e) {
               Nbt2SummonMod.LOGGER.error("Client fallback failed", e);
               warnings.add(T.tr("error.client_data", e.toString()));
            }
            complete.run();
         }));
      }
      Nbt2SummonMod.info(T.tr("msg.requesting", targets.size()));
   }

   // ---------------------------------------------------------------- блоки

   /** Получить NBT блок-сущности. done(nbt или null, предупреждения). */
   public static void fetchBlock(BlockPos pos, BiConsumer<CompoundTag, List<String>> done) {
      Minecraft client = Minecraft.getInstance();
      MinecraftServer server = client.getSingleplayerServer();
      List<String> warnings = new ArrayList<>();
      if (server != null) {
         ResourceKey<Level> worldKey = client.level.dimension();
         server.execute(() -> {
            ServerLevel world = server.getLevel(worldKey);
            BlockEntity be = world == null ? null : world.getBlockEntity(pos);
            CompoundTag nbt = be == null ? null : be.saveWithFullMetadata(server.registryAccess());
            client.execute(() -> done.accept(nbt, warnings));
         });
         return;
      }
      BlockEntity clientBe = client.level.getBlockEntity(pos);
      if (clientBe == null) {
         done.accept(null, warnings);
         return;
      }
      enqueue(new Request("data get block " + pos.getX() + " " + pos.getY() + " " + pos.getZ(), true, nbt -> done.accept(nbt, warnings), () -> {
         CompoundTag nbt = clientBe.saveWithFullMetadata(client.level.registryAccess());
         ListTag cached = BLOCK_CONTAINER_CACHE.get(pos);
         if (cached != null) {
            nbt.put("Items", cached.copy());
            warnings.add(T.tr("warn.block_cached_items"));
         } else if (clientBe instanceof Container) {
            warnings.add(T.tr("warn.block_open_container"));
         } else {
            warnings.add(T.tr("warn.block_client_data"));
         }
         done.accept(nbt, warnings);
      }));
      Nbt2SummonMod.info(T.tr("msg.requesting", 1));
   }

   // ---------------------------------------------------------------- очередь /data

   private static void enqueue(Request request) {
      QUEUE.add(request);
      pump();
   }

   private static void pump() {
      while (current == null && !QUEUE.isEmpty()) {
         Request next = QUEUE.poll();
         ClientPacketListener handler = Minecraft.getInstance().getConnection();
         if (noPermission || handler == null) {
            next.fail.run();
            continue;
         }
         current = next;
         handler.sendCommand(next.command);
      }
   }

   private static void failCurrent(String warning, boolean markNoPermission) {
      Request request = current;
      current = null;
      if (markNoPermission) {
         noPermission = true;
      }
      if (warning != null) {
         Nbt2SummonMod.error(warning);
      }
      request.fail.run();
      pump();
   }

   /**
    * Первый переводимый компонент сообщения. Ошибки команд сервер присылает обёрнутыми
    * (sendFailure: Component.empty().append(msg).withStyle(RED)), поэтому смотрим и вложенные части.
    */
   private static TranslatableContents findTranslatable(Component message, int depth) {
      if (message.getContents() instanceof TranslatableContents t) {
         return t;
      }
      if (depth < 3) {
         for (Component sibling : message.getSiblings()) {
            TranslatableContents found = findTranslatable(sibling, depth + 1);
            if (found != null) {
               return found;
            }
         }
      }
      return null;
   }

   public static boolean onGameMessage(Component message, boolean overlay) {
      Request request = current;
      TranslatableContents content = overlay || (request == null && swallowContextTicks <= 0) ? null : findTranslatable(message, 0);
      if (content == null) {
         return true;
      }
      String key = content.getKey();
      if (request == null) {
         return !(swallowContextTicks > 0 && "command.context.here".equals(key));
      }
      if (swallowContextTicks > 0 && "command.context.here".equals(key)) {
         return false;
      }
      Nbt2SummonMod.LOGGER.info("Server message while waiting for /data: key={} text={}", key, message.getString());
      if ("command.unknown.command".equals(key)) {
         swallowContextTicks = 5;
         failCurrent(T.tr("warn.no_data_permission"), true);
         return false;
      }
      if (key.startsWith("argument.entity.notfound") || key.equals("commands.data.block.invalid") || key.equals("commands.data.entity.invalid")) {
         failCurrent(null, false);
         return false;
      }
      String expected = request.block ? "commands.data.block.query" : "commands.data.entity.query";
      if (!expected.equals(key)) {
         return true;
      }
      Object[] args = content.getArgs();
      int index = request.block ? 3 : 1;
      if (args.length <= index) {
         return true;
      }
      String snbt = args[index] instanceof Component text ? text.getString() : String.valueOf(args[index]);
      current = null;
      try {
         request.ok.accept(TagParser.parseCompoundFully(snbt));
      } catch (CommandSyntaxException e) {
         Nbt2SummonMod.LOGGER.error("Cannot parse server response", e);
         Nbt2SummonMod.error(T.tr("warn.parse_failed", e.getMessage()));
         request.fail.run();
      }
      pump();
      return false;
   }

   public static void onTick(Minecraft client) {
      if (swallowContextTicks > 0) {
         swallowContextTicks--;
      }
      if (current != null && --current.ticksLeft <= 0) {
         Nbt2SummonMod.LOGGER.warn("Server did not answer /data in {} ticks", RESPONSE_TIMEOUT_TICKS);
         failCurrent(T.tr("warn.data_timeout"), true);
      }
      trackTradeScreen(client);
      trackHorseScreen(client);
      trackContainerScreen(client);
   }

   // ---------------------------------------------------------------- кэш из окон торговли и инвентаря животного

   private static void trackTradeScreen(Minecraft client) {
      if (client.gui.screen() instanceof MerchantScreen merchant && client.level != null) {
         if (merchantEntity == null && client.crosshairPickEntity != null) {
            merchantEntity = client.crosshairPickEntity.getUUID();
         }
         if (merchantEntity != null) {
            MerchantOffers offers = ((MerchantMenu) merchant.getMenu()).getOffers();
            if (offers != null && !offers.isEmpty() && offers != lastOffers) {
               lastOffers = offers;
               Tag encoded = encodeValue(client.level.registryAccess(), MerchantOffers.CODEC, offers);
               if (encoded != null) {
                  OFFERS_CACHE.put(merchantEntity, encoded);
               }
            }
         }
      } else {
         merchantEntity = null;
         lastOffers = null;
      }
   }

   private static void trackHorseScreen(Minecraft client) {
      if (client.gui.screen() instanceof HorseInventoryScreen horse) {
         if (horseEntity == null && client.crosshairPickEntity != null) {
            horseEntity = client.crosshairPickEntity.getUUID();
         }
         horseHandler = horse.getMenu();
      } else if (horseHandler != null) {
         AbstractContainerMenu handler = horseHandler;
         UUID id = horseEntity;
         horseHandler = null;
         horseEntity = null;
         if (id != null && client.level != null) {
            CompoundTag data = new CompoundTag();
            int horseSlots = handler.slots.size() - PLAYER_MAIN_SLOTS;
            if (horseSlots > 2) {
               ListTag items = new ListTag();
               for (int i = 2; i < horseSlots; i++) {
                  ItemStack stack = handler.slots.get(i).getItem();
                  if (!stack.isEmpty() && encodeValue(client.level.registryAccess(), ItemStack.CODEC, stack) instanceof CompoundTag item) {
                     item.putByte("Slot", (byte) (i - 2));
                     items.add(item);
                  }
               }
               data.putBoolean("ChestedHorse", true);
               data.put("Items", items);
            }
            HORSE_CACHE.put(id, data);
         }
      }
   }

   /**
    * Запоминает содержимое открытого контейнера: сундук/бочка/шалкер/воронка/печь (по блоку под прицелом),
    * эндер-сундук (как EnderItems своего игрока), вагонетка/лодка с сундуком, а также GUI инвентаря игрока или NPC,
    * открытые, пока игрок смотрит на него (/invsee, /npc inventory). Так содержимое доступно и без прав OP.
    */
   private static void trackContainerScreen(Minecraft client) {
      if (client.level == null || client.player == null) {
         return;
      }
      if (!(client.gui.screen() instanceof AbstractContainerScreen<?> screen) || screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen
         || screen instanceof MerchantScreen || screen instanceof HorseInventoryScreen) {
         if (containerSnapshot != null) {
            containerSnapshot.run();
         }
         containerHandler = null;
         containerSnapshot = null;
         return;
      }
      AbstractContainerMenu handler = screen.getMenu();
      if (handler != containerHandler) {
         containerHandler = handler;
         containerSnapshot = createSnapshot(client, screen, handler);
      }
      if (containerSnapshot != null) {
         containerSnapshot.run();
      }
   }

   private static Runnable createSnapshot(Minecraft client, AbstractContainerScreen<?> screen, AbstractContainerMenu handler) {
      List<Slot> slots = new ArrayList<>();
      for (Slot slot : handler.slots) {
         if (!(slot.container instanceof Inventory)) {
            slots.add(slot);
         }
      }
      if (slots.isEmpty()) {
         return null;
      }
      RegistryAccess registries = client.level.registryAccess();
      java.util.function.Supplier<ListTag> read = () -> {
         ListTag items = new ListTag();
         for (Slot slot : slots) {
            ItemStack stack = slot.getItem();
            if (!stack.isEmpty() && encodeValue(registries, ItemStack.CODEC, stack) instanceof CompoundTag item) {
               item.putByte("Slot", (byte) slot.getContainerSlot());
               items.add(item);
            }
         }
         return items;
      };
      boolean ender = screen.getTitle().getContents() instanceof TranslatableContents t && "container.enderchest".equals(t.getKey());
      HitResult hit = client.hitResult;
      if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
         BlockPos pos = blockHit.getBlockPos().immutable();
         BlockEntity be = client.level.getBlockEntity(pos);
         if (be instanceof EnderChestBlockEntity || ender) {
            return () -> enderCache = read.get();
         }
         if (!(be instanceof Container inventory)) {
            return null;
         }
         BlockState state = client.level.getBlockState(pos);
         if (slots.size() == 54 && state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            // двойной сундук: слоты 0–26 — половина типа RIGHT, 27–53 — половина типа LEFT
            BlockPos other = pos.relative(ChestBlock.getConnectedDirection(state));
            boolean right = state.getValue(ChestBlock.TYPE) == ChestType.RIGHT;
            BlockPos first = right ? pos : other;
            BlockPos second = right ? other : pos;
            return () -> {
               ListTag a = new ListTag();
               ListTag b = new ListTag();
               for (Tag element : read.get()) {
                  CompoundTag item = (CompoundTag) element;
                  int slot = item.getByteOr("Slot", (byte) 0);
                  if (slot < 27) {
                     a.add(item);
                  } else {
                     item.putByte("Slot", (byte) (slot - 27));
                     b.add(item);
                  }
               }
               BLOCK_CONTAINER_CACHE.put(first, a);
               BLOCK_CONTAINER_CACHE.put(second, b);
            };
         }
         if (slots.size() != inventory.getContainerSize()) {
            return null;
         }
         return () -> BLOCK_CONTAINER_CACHE.put(pos, read.get());
      }
      if (ender) {
         return () -> enderCache = read.get();
      }
      // client.hitResult ограничен дистанцией взаимодействия (~3 блока); GUI сервера (/invsee, /npc inventory)
      // открывают и на цель подальше — тогда ищем её так же, как основные команды мода
      Entity looked = hit instanceof EntityHitResult entityHit ? entityHit.getEntity() : Nbt2SummonMod.findEntity(client.player, Nbt2SummonMod.DEFAULT_REACH);
      if (looked != null && !(looked instanceof AbstractHorse)) {
         UUID id = looked.getUUID();
         return () -> ENTITY_CONTAINER_CACHE.put(id, read.get());
      }
      return null;
   }

   static <T> Tag encodeValue(RegistryAccess registryManager, Codec<T> codec, T value) {
      try {
         return codec.encodeStart(registryManager.createSerializationContext(NbtOps.INSTANCE), value).result().orElse(null);
      } catch (RuntimeException e) {
         Nbt2SummonMod.LOGGER.error("Cannot encode value", e);
         return null;
      }
   }

   // ---------------------------------------------------------------- данные клиента (без прав на /data)

   private static CompoundTag buildClientNbt(Entity target, Mode mode, Set<String> warnings) {
      CompoundTag nbt = new CompoundTag();
      RegistryAccess registryManager = target.registryAccess();
      Component customName = target.getCustomName();
      if (customName != null) {
         Tag encoded = encodeValue(registryManager, ComponentSerialization.CODEC, customName);
         if (encoded != null) {
            nbt.put("CustomName", encoded);
         }
         if (target.isCustomNameVisible()) {
            nbt.putBoolean("CustomNameVisible", true);
         }
      }
      if (target.isSilent()) {
         nbt.putBoolean("Silent", true);
      }
      if (target.isNoGravity()) {
         nbt.putBoolean("NoGravity", true);
      }
      if (target instanceof Mob mob && mob.isNoAi()) {
         nbt.putBoolean("NoAI", true);
      }
      if (target instanceof LivingEntity living) {
         CompoundTag equipment = new CompoundTag();
         for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (!(target instanceof Player) || slot != EquipmentSlot.MAINHAND || target != Minecraft.getInstance().player) {
               ItemStack stack = living.getItemBySlot(slot);
               if (!stack.isEmpty()) {
                  Tag encoded = encodeValue(registryManager, ItemStack.CODEC, stack);
                  if (encoded != null) {
                     equipment.put(slot.getName(), encoded);
                  }
               }
            }
         }
         if (!equipment.keySet().isEmpty()) {
            nbt.put("equipment", equipment);
         }
         nbt.putFloat("Health", living.getHealth());
         ListTag effects = new ListTag();
         for (MobEffectInstance effect : living.getActiveEffects()) {
            Tag encoded = encodeValue(registryManager, MobEffectInstance.CODEC, effect);
            if (encoded != null) {
               effects.add(encoded);
            }
         }
         if (!effects.isEmpty()) {
            nbt.put("active_effects", effects);
         }
      }
      ListTag opened = ENTITY_CONTAINER_CACHE.get(target.getUUID());
      if (target instanceof Player player) {
         if (player.equals(Minecraft.getInstance().player)) {
            ListTag inventory = playerInventoryList(player);
            if (!inventory.isEmpty()) {
               nbt.put("Inventory", inventory);
            }
            if (enderCache != null) {
               nbt.put("EnderItems", enderCache.copy());
            } else if (mode == Mode.MOB_CHEST || mode == Mode.GIVE || mode == Mode.EXTENDED) {
               warnings.add(T.tr("warn.open_ender_chest"));
            }
         } else if (opened != null) {
            // инвентарь открывали через GUI сервера (например, /invsee или /npc inventory), глядя на игрока/NPC
            nbt.put("Inventory", opened.copy());
         } else if (Citizens.isNpc(player)) {
            warnings.add(T.tr("warn.npc_inventory"));
         } else {
            warnings.add(T.tr("warn.other_player_inventory"));
         }
      } else if (opened != null && !(target instanceof AbstractHorse)) {
         // вагонетка/лодка с сундуком и т. п.
         nbt.put("Items", opened.copy());
      }
      if (target instanceof AbstractHorse) {
         CompoundTag horseData = HORSE_CACHE.get(target.getUUID());
         if (horseData != null) {
            for (String key : horseData.keySet()) {
               nbt.put(key, horseData.get(key).copy());
            }
         } else if (mode == Mode.EXTENDED || mode == Mode.MOB_CHEST || mode == Mode.GIVE) {
            warnings.add(T.tr("warn.open_horse_inventory"));
         }
      }
      if (target instanceof net.minecraft.world.entity.decoration.Mannequin) {
         Tag profile = Citizens.profileNbt(target);
         if (profile != null) {
            nbt.put("profile", profile);
         }
      }
      if (target instanceof Villager villager) {
         Tag data = encodeValue(registryManager, VillagerData.CODEC, villager.getVillagerData());
         if (data != null) {
            nbt.put("VillagerData", data);
         }
      }
      if (target instanceof AbstractVillager) {
         Tag offers = OFFERS_CACHE.get(target.getUUID());
         if (offers != null) {
            nbt.put("Offers", offers.copy());
         } else {
            warnings.add(T.tr("warn.open_trades"));
         }
      }
      // пассажиры (данные клиента)
      ListTag passengers = new ListTag();
      for (Entity passenger : target.getPassengers()) {
         if (passenger instanceof Player) {
            continue;
         }
         CompoundTag passengerNbt = buildClientNbt(passenger, mode, warnings);
         passengerNbt.putString("id", BuiltInRegistries.ENTITY_TYPE.getKey(passenger.getType()).toString());
         passengers.add(passengerNbt);
      }
      if (!passengers.isEmpty()) {
         nbt.put("Passengers", passengers);
      }
      warnings.add(T.tr("warn.client_data_limited"));
      return nbt;
   }

   static ListTag playerInventoryList(Player player) {
      ListTag inventory = new ListTag();
      Inventory playerInventory = player.getInventory();
      for (int i = 0; i < PLAYER_MAIN_SLOTS; i++) {
         ItemStack stack = playerInventory.getItem(i);
         if (!stack.isEmpty() && encodeValue(player.registryAccess(), ItemStack.CODEC, stack) instanceof CompoundTag item) {
            item.putByte("Slot", (byte) i);
            inventory.add(item);
         }
      }
      return inventory;
   }

   private static CompoundTag buildPlayerNbt(Player player) {
      CompoundTag nbt = new CompoundTag();
      ListTag inventory = playerInventoryList(player);
      if (!inventory.isEmpty()) {
         nbt.put("Inventory", inventory);
      }
      CompoundTag equipment = new CompoundTag();
      for (EquipmentSlot slot : EquipmentSlot.values()) {
         if (slot != EquipmentSlot.MAINHAND) {
            ItemStack stack = player.getItemBySlot(slot);
            if (!stack.isEmpty()) {
               Tag encoded = encodeValue(player.registryAccess(), ItemStack.CODEC, stack);
               if (encoded != null) {
                  equipment.put(slot.getName(), encoded);
               }
            }
         }
      }
      if (!equipment.keySet().isEmpty()) {
         nbt.put("equipment", equipment);
      }
      return nbt;
   }

   private static CompoundTag serialize(Entity entity, Set<String> warnings) {
      ProblemReporter.ScopedCollector reporter = new ProblemReporter.ScopedCollector(Nbt2SummonMod.LOGGER);
      TagValueOutput view = TagValueOutput.createWithContext(reporter, entity.registryAccess());
      if (entity instanceof Player player) {
         // игрок: полный NBT (инвентарь, эндер-сундук, эффекты, атрибуты…)
         try {
            player.saveWithoutId(view);
            return view.buildResult();
         } catch (RuntimeException e) {
            Nbt2SummonMod.LOGGER.error("Player serialization failed", e);
            return buildPlayerNbt(player);
         }
      }
      boolean saved;
      try {
         // пассажира сохраняем отдельно (вместе с теми, кто сидит на нём), голову — вместе со всей башней
         saved = entity.isPassenger() ? entity.saveAsPassenger(view) : entity.save(view);
      } catch (RuntimeException e) {
         Nbt2SummonMod.LOGGER.error("Entity serialization failed {}", entity.getType(), e);
         throw new IllegalStateException(T.tr("error.serialize", e.toString()));
      }
      if (!saved) {
         throw new IllegalStateException(T.tr(entity.isPassenger() ? "error.riding" : "error.not_serializable"));
      }
      if (!reporter.isEmpty()) {
         warnings.add(T.tr("warn.partial_nbt", reporter.getReport()));
      }
      return view.buildResult();
   }
}
