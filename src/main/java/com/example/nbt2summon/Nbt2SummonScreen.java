package com.example.nbt2summon;

import java.util.EnumMap;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;

/** Окно NBT2Summon: выбор режима, формата файла, координат и флагов. */
public class Nbt2SummonScreen extends Screen {
   private static final int MAX_COLUMNS = 5;
   private static final int GAP = 4;
   private static final int BUTTON_H = 20;
   private static final int ROW_H = BUTTON_H + 2;
   private static final int TOP_Y = 30;

   private final Screen parent;
   private final Entity target;
   private final boolean settingsOnly;

   private Mode mode;
   private OutputFormat format;
   private PosMode pos;
   private boolean copy;
   private final EnumMap<Flag, Flag.State> states = new EnumMap<>(Flag.class);
   /** Текст полей настроек спавнера: id -> значение (пусто — по умолчанию). */
   private final Map<String, String> spawnerText = new LinkedHashMap<>();
   private final List<int[]> spawnerLabels = new ArrayList<>();
   private static final int SPAWNER_COLUMNS = 5;
   private int spawnerHeaderY;
   private String spawnerError;

   private int contentLeft;
   private int contentWidth;
   private int gridLeft;
   private int flagsHeaderY;
   private int previewY;
   /** Прокрутка: на маленьком экране (854x480, крупный GUI) окно спавнера не помещается по высоте. */
   private int scroll;
   private int maxScroll;
   private int bottomY;
   private final List<net.minecraft.client.gui.components.AbstractWidget> scrolled = new ArrayList<>();

   /** target == null и parent != null — открыто из Mod Menu как окно настроек. */
   public Nbt2SummonScreen(Screen parent, Entity target) {
      super(Component.literal("NBT2Summon"));
      this.parent = parent;
      this.target = target;
      this.settingsOnly = parent != null && target == null;
      Config config = Config.get();
      try {
         this.mode = Mode.valueOf(config.guiMode);
      } catch (IllegalArgumentException | NullPointerException e) {
         this.mode = Mode.BASIC;
      }
      this.format = config.outputFormat();
      this.pos = config.posMode();
      this.copy = config.copyToClipboard;
      for (Flag flag : Flag.values()) {
         String saved = config.guiFlags.get(flag.id);
         Flag.State state = Flag.State.DEFAULT;
         if (saved != null) {
            try {
               state = Flag.State.valueOf(saved);
            } catch (IllegalArgumentException ignored) {
            }
         }
         this.states.put(flag, state);
      }
      this.spawnerText.putAll(config.spawner);
   }

   /** Ширина кнопки флага = ширина самой длинной надписи «Название: —» + отступы. */
   private int flagButtonWidth() {
      int max = 0;
      for (Flag flag : Flag.values()) {
         max = Math.max(max, this.font.width(flag.label() + ": —"));
      }
      return max + 16;
   }

   @Override
   protected void init() {
      int buttonW = Math.min(this.flagButtonWidth(), this.width - 20);
      int columns = Math.max(1, Math.min(MAX_COLUMNS, (this.width - 20 + GAP) / (buttonW + GAP)));
      int gridWidth = columns * buttonW + (columns - 1) * GAP;
      this.contentWidth = Math.min(this.width - 20, Math.max(gridWidth, 420));
      this.contentLeft = (this.width - this.contentWidth) / 2;
      this.gridLeft = (this.width - gridWidth) / 2;

      this.scrolled.clear();
      int dy = -this.scroll;
      // верхний ряд: режим, файл, координаты, буфер
      int topW = (this.contentWidth - GAP * 3) / 4;
      int x = this.contentLeft;
      this.addScrolled(
         CycleButton.<Mode>builder(Mode::displayName, this.mode)
            .withValues(Mode.values())
            .withTooltip(m -> Tooltip.create(m.description()))
            .create(x, TOP_Y + dy, topW, BUTTON_H, T.text("gui.mode"), (button, value) -> {
               boolean relayout = value == Mode.SPAWNER || this.mode == Mode.SPAWNER;
               this.mode = value;
               if (relayout) {
                  this.rebuildWidgets();
               }
            })
      );
      x += topW + GAP;
      this.addScrolled(
         CycleButton.<OutputFormat>builder(OutputFormat::text, this.format)
            .withValues(OutputFormat.values())
            .withTooltip(f -> Tooltip.create(T.text("gui.format.tooltip")))
            .create(x, TOP_Y + dy, topW, BUTTON_H, T.text("gui.format"), (button, value) -> this.format = value)
      );
      x += topW + GAP;
      this.addScrolled(
         CycleButton.<PosMode>builder(PosMode::text, this.pos)
            .withValues(PosMode.values())
            .withTooltip(p -> Tooltip.create(T.text("gui.pos.tooltip")))
            .create(x, TOP_Y + dy, topW, BUTTON_H, T.text("gui.pos"), (button, value) -> this.pos = value)
      );
      x += topW + GAP;
      this.addScrolled(
         CycleButton.onOffBuilder(this.copy)
            .withTooltip(v -> Tooltip.create(T.text("gui.copy.tooltip")))
            .create(x, TOP_Y + dy, this.contentLeft + this.contentWidth - x, BUTTON_H, T.text("gui.copy"), (button, value) -> this.copy = value)
      );

      // флаги — все кнопки одного размера
      this.flagsHeaderY = TOP_Y + dy + BUTTON_H + 6;
      int gridY = this.flagsHeaderY + 12;
      Flag[] flags = Flag.values();
      for (int i = 0; i < flags.length; i++) {
         Flag flag = flags[i];
         int col = i % columns;
         int row = i / columns;
         Component hint = Component.literal(flag.description());
         this.addScrolled(
            CycleButton.<Flag.State>builder(Flag.State::text, this.states.get(flag))
               .withValues(Flag.State.values())
               .withTooltip(s -> Tooltip.create(hint))
               .create(this.gridLeft + col * (buttonW + GAP), gridY + row * ROW_H, buttonW, BUTTON_H, Component.literal(flag.label()),
                  (button, value) -> this.states.put(flag, value))
         );
      }
      int rows = (flags.length + columns - 1) / columns;
      this.previewY = gridY + rows * ROW_H + 3;

      // настройки спавнера — только в режиме spawner
      this.spawnerLabels.clear();
      if (this.mode == Mode.SPAWNER) {
         this.spawnerHeaderY = this.previewY + 2;
         int fieldsY = this.spawnerHeaderY + 12;
         int fieldW = (this.contentWidth - GAP * (SPAWNER_COLUMNS - 1)) / SPAWNER_COLUMNS;
         SpawnerSettings.Key[] keys = SpawnerSettings.Key.values();
         for (int i = 0; i < keys.length; i++) {
            SpawnerSettings.Key key = keys[i];
            int fx = this.contentLeft + (i % SPAWNER_COLUMNS) * (fieldW + GAP);
            int fy = fieldsY + (i / SPAWNER_COLUMNS) * (BUTTON_H + 14) + 10;
            this.spawnerLabels.add(new int[]{i, fx, fy - 10});
            EditBox field = new EditBox(this.font, fx, fy, fieldW, BUTTON_H - 2, Component.literal(key.label()));
            field.setMaxLength(7);
            field.setValue(this.spawnerText.getOrDefault(key.id, ""));
            field.setHint(Component.literal(key.defText()).withStyle(ChatFormatting.DARK_GRAY));
            field.setTooltip(Tooltip.create(Component.literal(key.label() + " (" + key.nbtKey + ")\n").append(T.text("spawner." + key.id + ".desc"))));
            field.setResponder(text -> {
               this.spawnerText.put(key.id, text);
               this.spawnerError = null;
            });
            this.addScrolled(field);
         }
         int spawnerRows = (keys.length + SPAWNER_COLUMNS - 1) / SPAWNER_COLUMNS;
         this.previewY = fieldsY + spawnerRows * (BUTTON_H + 14) + 2;
      }

      // нижний ряд
      // всё, что ниже превью (строка ошибки спавнера), плюс нижний ряд кнопок
      int contentBottom = this.previewY - dy + (this.mode == Mode.SPAWNER ? 24 : 13);
      int fixedBottom = this.height - 26;
      this.maxScroll = Math.max(0, contentBottom - fixedBottom);
      if (this.scroll > this.maxScroll) {
         this.scroll = this.maxScroll;
         this.rebuildWidgets();
         return;
      }
      int bottomY = this.maxScroll > 0 ? fixedBottom : Math.max(contentBottom + dy, fixedBottom);
      this.bottomY = bottomY;
      for (net.minecraft.client.gui.components.AbstractWidget w : this.scrolled) {
         w.visible = w.getY() >= 0 && w.getBottom() <= bottomY - 2;
      }
      int bottomW = (this.contentWidth - GAP * 3) / 4;
      x = this.contentLeft;
      Button save = Button.builder(T.text(this.settingsOnly ? "gui.save_settings" : "gui.save").withStyle(ChatFormatting.GREEN), b -> this.submit())
         .bounds(x, bottomY, bottomW, BUTTON_H)
         .build();
      if (!this.settingsOnly && this.target == null) {
         save.active = false;
         save.setTooltip(Tooltip.create(T.text("gui.no_target.tooltip")));
      }
      this.addRenderableWidget(save);
      x += bottomW + GAP;
      this.addRenderableWidget(Button.builder(T.text("gui.reset"), b -> {
         this.states.replaceAll((flag, state) -> Flag.State.DEFAULT);
         this.rebuildWidgets();
      }).bounds(x, bottomY, bottomW, BUTTON_H).build());
      x += bottomW + GAP;
      this.addRenderableWidget(Button.builder(T.text("gui.history"), b -> {
         this.saveToConfig();
         this.onClose();
         Output.showHistory(10);
      }).bounds(x, bottomY, bottomW, BUTTON_H).tooltip(Tooltip.create(T.text("gui.history.tooltip"))).build());
      x += bottomW + GAP;
      this.addRenderableWidget(Button.builder(T.text("gui.cancel"), b -> this.onClose())
         .bounds(x, bottomY, this.contentLeft + this.contentWidth - x, BUTTON_H).build());
   }

   private <W extends net.minecraft.client.gui.components.AbstractWidget> W addScrolled(W widget) {
      this.scrolled.add(widget);
      return this.addRenderableWidget(widget);
   }

   @Override
   public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (this.maxScroll > 0 && scrollY != 0) {
         int next = Math.max(0, Math.min(this.maxScroll, this.scroll - (int) Math.signum(scrollY) * ROW_H));
         if (next != this.scroll) {
            this.scroll = next;
            this.rebuildWidgets();
         }
         return true;
      }
      return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
   }

   /** Строка текста видна, если не залезает на нижний ряд кнопок и не ушла вверх. */
   private boolean shown(int y) {
      return y >= 0 && y + 9 <= this.bottomY - 2;
   }

   private Options buildOptions() {
      Options opts = new Options(this.format, this.copy, this.pos);
      this.states.forEach((flag, state) -> {
         if (state != Flag.State.DEFAULT) {
            opts.flags.put(flag, state);
         }
      });
      opts.spawner = this.spawnerSettings(null);
      return opts;
   }

   /** Разбор полей спавнера; неверные значения пропускаются и складываются в errors. */
   private SpawnerSettings spawnerSettings(List<String> errors) {
      SpawnerSettings settings = new SpawnerSettings();
      for (SpawnerSettings.Key key : SpawnerSettings.Key.values()) {
         try {
            settings.set(key, this.spawnerText.getOrDefault(key.id, ""));
         } catch (IllegalArgumentException e) {
            if (errors != null) {
               errors.add(e.getMessage());
            }
         }
      }
      return settings;
   }

   private void saveToConfig() {
      Config config = Config.get();
      config.guiMode = this.mode.name();
      config.format = this.format.id;
      config.pos = this.pos.id;
      config.copyToClipboard = this.copy;
      this.spawnerSettings(null).toMap(config.spawner);
      config.guiFlags.clear();
      this.states.forEach((flag, state) -> {
         if (state != Flag.State.DEFAULT) {
            config.guiFlags.put(flag.id, state.name());
         }
      });
      Config.save();
   }

   private void submit() {
      Options opts = this.buildOptions();
      if (this.mode == Mode.SPAWNER) {
         List<String> errors = new ArrayList<>();
         this.spawnerSettings(errors);
         try {
            opts.spawner.validate();
         } catch (IllegalArgumentException e) {
            errors.add(e.getMessage());
         }
         if (!errors.isEmpty()) {
            this.spawnerError = String.join("; ", errors);
            if (this.maxScroll > 0 && this.scroll != this.maxScroll) {
               this.scroll = this.maxScroll; // показать строку с ошибкой
               this.rebuildWidgets();
            }
            return;
         }
      }
      this.saveToConfig();
      this.onClose();
      if (!this.settingsOnly && this.target != null) {
         Nbt2SummonMod.start(this.mode, opts, this.target);
      }
   }

   @Override
   public void onClose() {
      if (this.minecraft != null) {
         this.minecraft.gui.setScreen(this.parent);
      }
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   @Override
   public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
      super.extractRenderState(context, mouseX, mouseY, delta);
      int dy = -this.scroll;
      if (this.shown(6 + dy)) {
         context.centeredText(this.font, this.title, this.width / 2, 6 + dy, 0xFFFFD700);
      }
      Component targetLine;
      if (this.settingsOnly) {
         targetLine = T.text("gui.settings_hint").withStyle(ChatFormatting.GRAY);
      } else if (this.target == null) {
         targetLine = T.text("gui.no_target").withStyle(ChatFormatting.RED);
      } else {
         String extra = Citizens.isNpc(this.target) ? T.tr("gui.target.citizens")
            : this.target instanceof Player ? T.tr("gui.target.player")
            : this.target instanceof AbstractVillager ? T.tr("gui.target.merchant") : "";
         int above = (int) this.target.getPassengersAndSelf().count() - 1;
         if (this.target.isPassenger()) {
            extra += T.tr("gui.target.rider", above);
         } else if (above > 0) {
            extra += T.tr("gui.target.passengers", above);
         }
         targetLine = T.text("gui.target").withStyle(ChatFormatting.GRAY)
            .append(this.target.getName().copy().withStyle(ChatFormatting.WHITE))
            .append(Component.literal(" (" + BuiltInRegistries.ENTITY_TYPE.getKey(this.target.getType()) + ")" + extra).withStyle(ChatFormatting.GRAY));
      }
      if (this.shown(17 + dy)) {
         context.centeredText(this.font, targetLine, this.width / 2, 17 + dy, 0xFFFFFFFF);
      }
      Component header = T.text("gui.flags").append("  ")
         .append(Component.literal("+ ").withStyle(ChatFormatting.GREEN)).append(T.text("gui.legend.on")).append("   ")
         .append(Component.literal("− ").withStyle(ChatFormatting.RED)).append(T.text("gui.legend.off")).append("   ")
         .append(Component.literal("— ").withStyle(ChatFormatting.GRAY)).append(T.text("gui.legend.default"));
      if (this.shown(this.flagsHeaderY)) {
         context.centeredText(this.font, header, this.width / 2, this.flagsHeaderY, 0xFFFFFFFF);
      }
      if (this.mode == Mode.SPAWNER) {
         if (this.shown(this.spawnerHeaderY)) {
            context.centeredText(this.font, T.text("gui.spawner"), this.width / 2, this.spawnerHeaderY, 0xFFFFFFFF);
         }
         SpawnerSettings.Key[] keys = SpawnerSettings.Key.values();
         for (int[] label : this.spawnerLabels) {
            if (this.shown(label[2])) {
               context.text(this.font, Component.literal(keys[label[0]].label()).withStyle(ChatFormatting.GRAY), label[1], label[2], 0xFFFFFFFF);
            }
         }
         if (this.spawnerError != null && this.shown(this.previewY + 11)) {
            String err = this.font.plainSubstrByWidth(this.spawnerError, this.contentWidth);
            context.centeredText(this.font, Component.literal(err).withStyle(ChatFormatting.RED), this.width / 2, this.previewY + 11, 0xFFFFFFFF);
         }
      }
      String command = this.buildOptions().toCommand(this.mode);
      String preview = this.font.plainSubstrByWidth(command, this.contentWidth);
      if (this.shown(this.previewY)) {
         context.centeredText(this.font, Component.literal(preview).withStyle(ChatFormatting.AQUA), this.width / 2, this.previewY, 0xFFFFFFFF);
      }
      if (this.maxScroll > 0) {
         // полоса прокрутки справа
         int trackTop = 2;
         int trackH = this.bottomY - 4 - trackTop;
         int thumbH = Math.max(12, trackH * trackH / (trackH + this.maxScroll));
         int thumbY = trackTop + (trackH - thumbH) * this.scroll / this.maxScroll;
         context.fill(this.width - 5, trackTop, this.width - 2, trackTop + trackH, 0x40FFFFFF);
         context.fill(this.width - 5, thumbY, this.width - 2, thumbY + thumbH, 0xC0FFFFFF);
      }
   }
}
