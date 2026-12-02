# NBT2Summon

**Minecraft 26.3.x · Fabric · клиентский мод** · [English version](README.en.md)

[![CurseForge](https://img.shields.io/badge/CurseForge-NBT2Summon-f16436)](https://www.curseforge.com/minecraft/mc-mods/nbt2summon)
[![Modrinth](https://img.shields.io/badge/Modrinth-NBT2Summon-1bd96a)](https://modrinth.com/mod/nbt2summon)
![Minecraft](https://img.shields.io/badge/Minecraft-26.3-62b47a)
![Loader](https://img.shields.io/badge/Loader-Fabric-e6bd5a)
![License](https://img.shields.io/badge/License-MIT-blue)

<img src="src/main/resources/assets/nbt2summon/icon.png" width="128" alt="NBT2Summon">

Наведитесь на моба, игрока, NPC или блок и введите команду. Мод сохранит готовые команды `/summon`, `/setblock`, `/give` или `/npc` в файл `.txt` или `.mcfunction`. Потом их можно вставить в любой мир одной кнопкой.

Мод ставится только на клиент и работает в одиночной игре и на серверах. С правом на `/data` (OP) вы получаете полный NBT. Без него мод собирает всё, что видит клиент.

## Скачивания
- [GitHub Releases](https://github.com/shishda0011-arch/nbt2summon/releases) — jar для каждой версии.


- [CurseForge](https://www.curseforge.com/minecraft/mc-mods/nbt2summon)
- [Modrinth](https://modrinth.com/mod/nbt2summon)

## Установка

1. Установите [Fabric Loader](https://fabricmc.net/use/) 0.19.0+ и [Fabric API](https://modrinth.com/mod/fabric-api).
2. Положите jar мода в папку `mods`.
3. Нужна Java 25. Mod Menu — по желанию.

Файлы сохраняются в `.minecraft/nbt2summon/`.

## Режимы

| Команда | Что сохраняется |
| --- | --- |
| `/nbt2summon` | **Базовый**: экипировка (со всеми компонентами), сделки жителя, имя и флаги NoAI / PersistenceRequired / Silent / Invulnerable — только если они включены |
| `/nbt2summon extended` | Вся информация о мобе (атрибуты, эффекты, поворот, теги, кастомные данные, сделки, инвентарь животного) без служебного мусора |
| `/nbt2summon trade` | Житель или торговец с защитными флагами и уровнем 99. Поддерживается AntiVillagerLag |
| `/nbt2summon mob_chest` | Сундуки с вещами моба и всех пассажиров, яйцом на каждую сущность башни и командным блоком, который призывает всю башню. Лишние сундуки ставятся в ряд (`~ ~ ~`, `~1 ~ ~`, …) |
| `/nbt2summon give` | `/give` на каждый предмет моба, пассажиров или игрока |
| `/nbt2summon egg` | Яйцо призыва с полным NBT. Для башни добавляется ещё и командный блок, потому что ванильные яйца не призывают пассажиров |
| `/nbt2summon spawner` | Спавнер, который призывает этого моба вместе с пассажирами, со всеми ванильными настройками спавнера |
| `/nbt2summon citizens` | Команды `/npc` для плагина Citizens: имя, тип, скин, экипировка, голограммы, свечение |
| `/nbt2summon block` | Блок под прицелом со всем NBT: сундуки, таблички, кафедры, спавнеры… |
| `/nbt2summon area <радиус>` | Все сущности вокруг в радиусе до 64 блоков, с координатами относительно вас |
| `/nbt2summon paste <файл>` | Выполняет сохранённый файл по одной команде раз в 2 тика, чтобы сервер не кикнул за спам. Нужны читы или OP |
| `/nbt2summon history [кол-во]` | Последние файлы с кнопками **Открыть** и **Вставить** |
| `/nbt2summon gui` или клавиша **N** | Окно со всеми режимами, флагами и настройками. Если оно не помещается на экране (маленькое окно или крупный масштаб GUI), прокрутите его колёсиком мыши |

## Башни пассажиров

- **Наведитесь на нижнего моба** — сохранится вся башня.
- **Наведитесь на моба, который на ком-то сидит** — сохранится только он.
- **Добавьте `+passengers`** — сохранятся и все, кто сидит выше, на любой глубине.

## Игроки и NPC

В режимах basic, extended, egg и spawner игрок превращается в **манекен** (`minecraft:mannequin`) со своим скином, экипировкой и именем. Это работает и для NPC Citizens — и для типа игрока, и для типа MANNEQUIN. Скин мод ищет сначала в профиле NPC, а потом в списке игроков.

**Режим citizens** записывает `/npc create …`, `/npc skin -t …` и `/npc setequipment <слот> hand` для каждого предмета, а также голограммы. NPC Citizens мод узнаёт по UUID версии 2. ⚠️ Пока выполняются эти команды, предмет в вашей главной руке заменяется.

## Настройки спавнера

Допишите после команды любые из этих параметров или заполните поля в окне (они появляются в режиме спавнера):

`delay:20 mindelay:200 maxdelay:800 count:4 maxnearby:6 range:16 spawnrange:4 blocklight:0-15 skylight:0-15`

Всё, что не задано, берётся по умолчанию, как в ванилле.

## Без прав OP

Мод запоминает содержимое всего, что вы открываете:

- сундуки (в том числе двойные), бочки, шалкеры, печи, воронки;
- ваш эндер-сундук;
- вагонетки и лодки с сундуком;
- сделки жителей и инвентари лошадей;
- окна инвентаря игрока или NPC (`/invsee`, `/npc inventory`) — если открывать их, глядя на этого игрока или NPC (на расстоянии до 64 блоков).

Полный инвентарь другого игрока на клиент не приходит, поэтому без такого окна сохраняется только видимая экипировка.

## Флаги

Флаги работают в любом режиме. `+флаг` добавляет или включает, `-флаг` убирает или выключает:

`noai silent invulnerable persistent glowing nogravity namevisible onground name equipment trades villager effects attributes health tags rotation passengers inventory owner plugins`

Другие опции: `format:txt|mcfunction|both`, `pos:rel|abs`, `+copy`.

Пример: `/nbt2summon extended +noai +glowing -trades format:mcfunction pos:abs`

## Поддерживаемые версии

Собрано для: 1.20.1, 1.21.1, 1.21.10, 1.21.11, 26.1, 26.2, 26.3.

Список актуальных файлов — на [CurseForge](https://www.curseforge.com/minecraft/mc-mods/nbt2summon) и [Modrinth](https://modrinth.com/mod/nbt2summon).

## Сборка из исходников

Исходники в репозитории — версия для 26.3. Нужны JDK 25 и Gradle.

```
gradle build
```

Готовый jar: `build/libs/nbt2summon-26.3.x-4.2.0.jar`. Wrapper в архиве не поставляется — используйте установленный Gradle или `gradle wrapper`.

## Как это сделано

Часть кода и текстов написана с помощью ИИ-ассистента. Автор ставил задачи, формулировал поведение, проверял мод в игре и принимал решения. Ошибки и недочёты при этом остаются на авторе — если что-то работает не так, это не «ИИ виноват», а баг, о котором стоит написать в issues.

## Лицензия

MIT — см. [LICENSE](LICENSE).
