package com.example.nbt2summon;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntFunction;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Nbt2SummonMod implements ClientModInitializer {
   public static final String MOD_ID = "nbt2summon";
   public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
   static final double DEFAULT_REACH = 64.0;
   private static final int MAX_AREA_RADIUS = 64;
   private static final Set<String> AVL_DISABLING_NAMES = Set.of("optimize", "bonk");

   private static KeyMapping openGuiKey;
   private static boolean openGuiNextTick;

   @Override
   public void onInitializeClient() {
      Config.load();
      ClientCommandRegistrationCallback.EVENT.register(Nbt2SummonMod::registerCommands);
      ClientReceiveMessageEvents.ALLOW_GAME.register(DataFetcher::onGameMessage);
      ClientTickEvents.END_CLIENT_TICK.register(DataFetcher::onTick);
      ClientTickEvents.END_CLIENT_TICK.register(Output::onTick);
      openGuiKey = KeyMappingHelper.registerKeyMapping(
         new KeyMapping("key.nbt2summon.open_gui", InputConstants.Type.KEYBOARD, InputConstants.KEY_N, KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main")))
      );
      ClientTickEvents.END_CLIENT_TICK.register(Nbt2SummonMod::handleGuiOpening);
   }

   // ---------------------------------------------------------------- GUI

   private static void handleGuiOpening(Minecraft client) {
      while (openGuiKey.consumeClick()) {
         if (client.gui.screen() == null) {
            openGuiNextTick = true;
         }
      }
      if (openGuiNextTick && client.gui.screen() == null && client.player != null) {
         openGuiNextTick = false;
         client.gui.setScreen(new Nbt2SummonScreen(null, findEntity(client.player, DEFAULT_REACH)));
      }
   }

   // ---------------------------------------------------------------- команды

   private static Options parseFlags(CommandContext<FabricClientCommandSource> ctx) {
      return Options.parse(StringArgumentType.getString(ctx, "flags"));
   }

   private interface OptionsCommand {
      int run(Options opts);
   }

   /** Узел "flags" с подсказками; ошибки разбора выводятся в чат. */
   private static RequiredArgumentBuilder<FabricClientCommandSource, String> flagsArgument(java.util.function.Function<CommandContext<FabricClientCommandSource>, OptionsCommand> action) {
      return ClientCommands.argument("flags", StringArgumentType.greedyString())
         .suggests(Options::suggest)
         .executes(ctx -> {
            Options opts;
            try {
               opts = parseFlags(ctx);
            } catch (IllegalArgumentException e) {
               error(e.getMessage());
               return 0;
            }
            return action.apply(ctx).run(opts);
         });
   }

   private static LiteralArgumentBuilder<FabricClientCommandSource> modeNode(Mode mode) {
      return ClientCommands.literal(mode.id)
         .executes(ctx -> start(mode, Options.fromConfig(), null))
         .then(flagsArgument(ctx -> opts -> start(mode, opts, null)));
   }

   private static void registerCommands(CommandDispatcher<FabricClientCommandSource> dispatcher, CommandBuildContext registryAccess) {
      LiteralArgumentBuilder<FabricClientCommandSource> root = ClientCommands.literal("nbt2summon")
         .executes(ctx -> start(Mode.BASIC, Options.fromConfig(), null));
      for (Mode mode : Mode.values()) {
         if (mode != Mode.BASIC) {
            root.then(modeNode(mode));
         }
      }
      root.then(ClientCommands.literal("block")
            .executes(ctx -> startBlock(Options.fromConfig()))
            .then(flagsArgument(ctx -> Nbt2SummonMod::startBlock)))
         .then(ClientCommands.literal("area")
            .then(ClientCommands.argument("radius", IntegerArgumentType.integer(1, MAX_AREA_RADIUS))
               .executes(ctx -> startArea(IntegerArgumentType.getInteger(ctx, "radius"), Options.fromConfig()))
               .then(flagsArgument(ctx -> opts -> startArea(IntegerArgumentType.getInteger(ctx, "radius"), opts)))))
         .then(ClientCommands.literal("paste")
            .then(ClientCommands.argument("file", StringArgumentType.greedyString())
               .suggests((ctx, builder) -> {
                  String typed = builder.getRemaining().toLowerCase(Locale.ROOT);
                  for (String name : Output.pasteCandidates()) {
                     if (name.toLowerCase(Locale.ROOT).startsWith(typed)) {
                        builder.suggest(name);
                     }
                  }
                  return builder.buildFuture();
               })
               .executes(ctx -> {
                  Output.paste(StringArgumentType.getString(ctx, "file"));
                  return 1;
               })))
         .then(ClientCommands.literal("history")
            .executes(ctx -> {
               Output.showHistory(10);
               return 1;
            })
            .then(ClientCommands.argument("count", IntegerArgumentType.integer(1, 100))
               .executes(ctx -> {
                  Output.showHistory(IntegerArgumentType.getInteger(ctx, "count"));
                  return 1;
               })))
         .then(ClientCommands.literal("gui").executes(ctx -> {
            openGuiNextTick = true;
            return 1;
         }))
         .then(ClientCommands.literal("help").executes(ctx -> {
            printHelp();
            return 1;
         }))
         .then(flagsArgument(ctx -> opts -> start(Mode.BASIC, opts, null)));
      dispatcher.register(root);
   }

   private static void printHelp() {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player == null) {
         return;
      }
      player.sendSystemMessage(T.text("help.title").withStyle(ChatFormatting.GOLD));
      for (Mode mode : Mode.values()) {
         player.sendSystemMessage(Component.literal("  " + mode.label).withStyle(ChatFormatting.YELLOW)
            .append(Component.literal(" — " + T.tr("mode." + mode.key() + ".desc")).withStyle(ChatFormatting.WHITE)));
      }
      for (String cmd : List.of("block", "area", "paste", "history", "gui")) {
         player.sendSystemMessage(Component.literal("  " + T.tr("help.cmd." + cmd)).withStyle(ChatFormatting.YELLOW)
            .append(Component.literal(" — " + T.tr("help.cmd." + cmd + ".desc")).withStyle(ChatFormatting.WHITE)));
      }
      player.sendSystemMessage(T.text("help.flags").withStyle(ChatFormatting.GOLD));
      for (Flag flag : Flag.values()) {
         player.sendSystemMessage(Component.literal("  ±" + flag.id).withStyle(ChatFormatting.YELLOW)
            .append(Component.literal(" — " + flag.description()).withStyle(ChatFormatting.WHITE)));
      }
      player.sendSystemMessage(T.text("help.options").withStyle(ChatFormatting.AQUA));
      player.sendSystemMessage(T.text("help.example").withStyle(ChatFormatting.GRAY));
   }

   static void info(String message) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null) {
         player.sendSystemMessage(Component.literal(message));
      }
   }

   static void error(String message) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null) {
         player.sendSystemMessage(Component.literal(message).withStyle(ChatFormatting.RED));
      }
   }

   private static boolean ready() {
      Minecraft client = Minecraft.getInstance();
      if (client.player == null || client.level == null) {
         return false;
      }
      if (DataFetcher.busy()) {
         error(T.tr("error.busy"));
         return false;
      }
      DataFetcher.newSession();
      return true;
   }

   // ---------------------------------------------------------------- координаты

   private static String num(double value) {
      String s = String.format(Locale.ROOT, "%.2f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
      return s.equals("-0") ? "0" : s;
   }

   private static String rel(double value) {
      return Math.abs(value) < 0.005 ? "~" : "~" + num(value);
   }

   private static String entityPos(Entity entity, Options opts) {
      return opts.pos == PosMode.ABSOLUTE ? num(entity.getX()) + " " + num(entity.getY()) + " " + num(entity.getZ()) : "~ ~ ~";
   }

   private static String blockPos(BlockPos pos, Options opts, int dx) {
      if (opts.pos == PosMode.ABSOLUTE) {
         return (pos.getX() + dx) + " " + pos.getY() + " " + pos.getZ();
      }
      return (dx == 0 ? "~" : "~" + dx) + " ~ ~";
   }

   // ---------------------------------------------------------------- сущность

   public static int start(Mode mode, Options opts, Entity preset) {
      Minecraft client = Minecraft.getInstance();
      if (!ready()) {
         return 0;
      }
      Entity target = preset != null && !preset.isRemoved() ? preset : findEntity(client.player, DEFAULT_REACH);
      if (target == null) {
         error(T.tr("error.no_entity"));
         return 0;
      }
      boolean rider = target.isPassenger();
      if (rider) {
         int above = (int) target.getPassengersAndSelf().count() - 1;
         boolean withPassengers = opts.state(Flag.PASSENGERS) == Flag.State.ON;
         info(withPassengers && above > 0 ? T.tr("msg.rider_with_passengers", target.getName().getString(), above)
            : T.tr("msg.rider_only", target.getName().getString()));
      }
      if (target instanceof Player && !mode.allowsPlayer()) {
         error(T.tr("error.player"));
         return 0;
      }
      if (mode.needsMerchant() && !(target instanceof AbstractVillager)) {
         error(T.tr("error.not_merchant", mode.label));
         return 0;
      }
      LOGGER.info("{} on {} ({})", mode.label, BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()), target.getUUID());
      Entity finalTarget = target;
      DataFetcher.fetchEntities(List.of(target), mode, (nbts, warnings) -> {
         for (String warning : warnings) {
            error(warning);
         }
         CompoundTag nbt = nbts.isEmpty() ? null : nbts.get(0);
         if (nbt == null) {
            error(T.tr("error.no_data"));
            return;
         }
         try {
            if (rider && opts.state(Flag.PASSENGERS) != Flag.State.ON) {
               // смотрят на сидящего — сохраняем только его (+passengers — вместе с теми, кто сидит на нём)
               nbt.remove("Passengers");
            }
            finish(mode, opts, finalTarget, nbt);
         } catch (RuntimeException e) {
            LOGGER.error("Command build failed", e);
            error(T.tr("error.build_failed", e.toString()));
         }
      });
      return 1;
   }

   private static void finish(Mode mode, Options opts, Entity target, CompoundTag nbt) {
      if (mode.needsMerchant() && !nbt.contains("Offers")) {
         error(T.tr("error.no_trades"));
         return;
      }
      NbtTools.prepareForSummon(nbt);
      NbtTools.compact(nbt);
      nbt.remove("id");
      CompoundTag full = nbt.copy();
      if (mode != Mode.EXTENDED) {
         NbtTools.removeKeyRecursive(nbt, "Rotation");
      }

      Identifier typeId = BuiltInRegistries.ENTITY_TYPE.getKey(target.getType());
      boolean player = target instanceof Player;
      boolean mannequinMode = false;
      String name = target.getName().getString();
      Component customName = target.getCustomName();

      if (player && mode.playerAsMannequin()) {
         // игрока призвать нельзя — превращаем в манекен с его скином и экипировкой
         Player p = (Player) target;
         Tag mainHand = p.getMainHandItem().isEmpty() ? null : DataFetcher.encodeValue(target.registryAccess(), ItemStack.CODEC, p.getMainHandItem());
         Tag nameNbt = DataFetcher.encodeValue(target.registryAccess(), ComponentSerialization.CODEC, Citizens.displayName(target));
         CompoundTag mannequin = NbtTools.toMannequin(nbt, Citizens.profileNbt(p), mainHand, nameNbt, p.isCrouching(), mode == Mode.EXTENDED);
         nbt = mannequin;
         full = mannequin.copy();
         typeId = Identifier.fromNamespaceAndPath("minecraft", "mannequin");
         player = false;
         mannequinMode = true;
         info(T.tr("msg.player_mannequin", name));
      }

      List<String> commands = new ArrayList<>();
      CompoundTag report;
      String summonPrefix = "/summon " + typeId + " " + entityPos(target, opts) + " ";
      switch (mode) {
         case BASIC -> {
            report = mannequinMode ? nbt : NbtTools.buildBasic(nbt);
            opts.applyFlags(report, full);
            commands.add(summonPrefix + report);
         }
         case EXTENDED -> {
            report = nbt;
            opts.applyFlags(report, full);
            commands.add(summonPrefix + report);
         }
         case TRADE -> {
            NbtTools.applyTradeFlags(nbt, target);
            NbtTools.applyAvlData(nbt);
            String plain = customName == null ? "" : customName.getString().toLowerCase(Locale.ROOT);
            if (!AVL_DISABLING_NAMES.contains(plain) && opts.state(Flag.PLUGINS) != Flag.State.OFF) {
               error(T.tr("warn.avl_name", plain, String.join(", ", AVL_DISABLING_NAMES)));
            }
            report = nbt;
            opts.applyFlags(report, full);
            commands.add(summonPrefix + report);
         }
         case MOB_CHEST -> {
            report = nbt.copy();
            opts.applyFlags(report, full);
            IntFunction<String> chestPos = i -> blockPos(target.blockPosition(), opts, i);
            String towerSummon = "/summon " + typeId + " ~ ~1 ~ " + report;
            report.putString("id", typeId.toString());
            commands.addAll(NbtTools.chestCommands(report, player, chestPos, towerSummon));
         }
         case GIVE -> {
            report = nbt.copy();
            opts.applyFlags(report, full);
            for (CompoundTag item : NbtTools.collectItems(report, player)) {
               commands.add(NbtTools.giveCommand(item));
            }
         }
         case EGG -> {
            report = nbt.copy();
            opts.applyFlags(report, full);
            report.putString("id", typeId.toString());
            commands.add(NbtTools.giveCommand(NbtTools.eggItem(typeId, report)));
            if (NbtTools.countPassengers(report) > 0) {
               // яйцо в ванилле не призывает пассажиров — добавляем командный блок, который призовёт всю башню
               CompoundTag noId = report.copy();
               noId.remove("id");
               commands.add(NbtTools.giveCommand(NbtTools.commandBlockItem("/summon " + typeId + " ~ ~1 ~ " + noId,
                  T.tr("chest.tower_block", NbtTools.countPassengers(report) + 1))));
               error(T.tr("warn.egg_passengers"));
            }
         }
         case SPAWNER -> {
            report = nbt.copy();
            opts.applyFlags(report, full);
            report.putString("id", typeId.toString());
            try {
               opts.spawner.validate();
            } catch (IllegalArgumentException e) {
               error(e.getMessage());
               return;
            }
            commands.add(NbtTools.spawnerCommand(blockPos(target.blockPosition(), opts, 0), report, opts.spawner));
         }
         case CITIZENS -> {
            report = nbt;
            opts.applyFlags(report, full);
            commands.addAll(Citizens.commands(target, report, opts));
         }
         default -> throw new IllegalStateException("Unexpected mode " + mode);
      }

      int passengers = NbtTools.countPassengers(report);
      String label = mode.label + opts.describe() + (mode == Mode.SPAWNER ? opts.spawner.describe() : "") + (passengers > 0 ? ", " + T.tr("msg.passengers", passengers) : "");
      Output.writeCommands(commands, opts, name + " (" + typeId + ")", label, Output.txtName(name),
         Output.functionName(typeId.getPath(), customName == null ? null : customName.getString()));
      if (commands.stream().anyMatch(c -> c.length() > NbtTools.COMMAND_BLOCK_LIMIT) && opts.format.txt) {
         error(T.tr("warn.largest_keys", NbtTools.largestKeys(report)));
      }
   }

   // ---------------------------------------------------------------- область

   private static int startArea(int radius, Options opts) {
      Minecraft client = Minecraft.getInstance();
      if (!ready()) {
         return 0;
      }
      LocalPlayer player = client.player;
      Vec3 origin = player.position();
      double r2 = (double) radius * radius;
      List<Entity> targets = client.level.getEntities(player, player.getBoundingBox().inflate(radius),
         e -> !(e instanceof Player) && !e.isPassenger() && e.distanceToSqr(origin) <= r2);
      if (targets.isEmpty()) {
         error(T.tr("error.area_empty", radius));
         return 0;
      }
      info(T.tr("msg.area_found", targets.size(), radius));
      DataFetcher.fetchEntities(targets, Mode.EXTENDED, (nbts, warnings) -> {
         for (String warning : warnings) {
            error(warning);
         }
         List<String> commands = new ArrayList<>();
         int passengers = 0;
         for (int i = 0; i < targets.size(); i++) {
            CompoundTag nbt = nbts.get(i);
            if (nbt == null) {
               continue;
            }
            Entity e = targets.get(i);
            try {
               NbtTools.prepareForSummon(nbt);
               NbtTools.compact(nbt);
               nbt.remove("id");
               CompoundTag full = nbt.copy();
               opts.applyFlags(nbt, full);
               passengers += NbtTools.countPassengers(nbt);
               String pos = opts.pos == PosMode.ABSOLUTE
                  ? num(e.getX()) + " " + num(e.getY()) + " " + num(e.getZ())
                  : rel(e.getX() - origin.x) + " " + rel(e.getY() - origin.y) + " " + rel(e.getZ() - origin.z);
               commands.add("/summon " + BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()) + " " + pos + " " + nbt);
            } catch (RuntimeException ex) {
               LOGGER.error("Area entry failed", ex);
            }
         }
         String label = "/nbt2summon area " + radius + opts.describe() + (passengers > 0 ? ", " + T.tr("msg.passengers", passengers) : "");
         Output.writeCommands(commands, opts, T.tr("msg.area_title", commands.size(), radius), label, "area_" + radius, "area_" + radius);
      });
      return 1;
   }

   // ---------------------------------------------------------------- блок

   private static int startBlock(Options opts) {
      Minecraft client = Minecraft.getInstance();
      if (!ready()) {
         return 0;
      }
      HitResult hit = client.player.pick(DEFAULT_REACH, 1.0F, false);
      if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
         error(T.tr("error.no_block"));
         return 0;
      }
      BlockPos pos = blockHit.getBlockPos();
      BlockState state = client.level.getBlockState(pos);
      String stateString = BlockStateParser.serialize(state);
      Identifier blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock());
      String name = state.getBlock().getName().getString();
      DataFetcher.fetchBlock(pos, (nbt, warnings) -> {
         for (String warning : warnings) {
            error(warning);
         }
         String data = "";
         if (nbt != null) {
            CompoundTag clean = NbtTools.stripBlockPosition(nbt);
            if (!clean.keySet().isEmpty()) {
               data = clean.toString();
            }
         }
         List<String> commands = List.of("/setblock " + blockPos(pos, opts, 0) + " " + stateString + data);
         Output.writeCommands(commands, opts, name + " (" + blockId + ")", "/nbt2summon block" + (data.isEmpty() ? "" : " +nbt"),
            Output.txtName(name), Output.functionName(blockId.getPath(), null));
      });
      return 1;
   }

   // ---------------------------------------------------------------- поиск цели

   static Entity findEntity(Player player, double maxReach) {
      Vec3 start = player.getEyePosition(1.0F);
      Vec3 direction = player.getViewVector(1.0F);
      Vec3 end = start.add(direction.scale(maxReach));
      HitResult blockResult = player.level()
         .clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
      double maxDistanceSq = maxReach * maxReach;
      if (blockResult.getType() == HitResult.Type.BLOCK) {
         maxDistanceSq = Math.min(maxDistanceSq, start.distanceToSqr(blockResult.getLocation()));
      }
      AABB searchBox = player.getBoundingBox().expandTowards(direction.scale(maxReach)).inflate(1.0);
      EntityHitResult entityResult = ProjectileUtil.getEntityHitResult(player, start, end, searchBox, entity -> entity != player && entity.isPickable() && entity.isAlive(), maxDistanceSq);
      return entityResult == null ? null : entityResult.getEntity();
   }
}
