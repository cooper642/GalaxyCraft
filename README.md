# GalaxyCraft

A Paper/Spigot plugin for a galaxy-exploration Minecraft server: warp between planets, open loot crates,
collect custom gear (including **one-of-a-kind** items that only one player can own), trade safely, and
fight other players for their gear.

**Server:** Paper (recommended) or Spigot, Minecraft **1.21.4+**, Java 21.

---

## 1. Build the plugin (.jar)

You need **Java 21 (JDK)** and **Maven**.

```bash
cd GalaxyCraft
mvn package
```

The plugin appears at `target/GalaxyCraft-0.1.0.jar`.

**No Java/Maven on your computer?** Push this folder to a GitHub repository. The included workflow
(`.github/workflows/build.yml`) builds it automatically. Open the **Actions** tab, click the latest run,
and download **GalaxyCraft-plugin** at the bottom.

IntelliJ IDEA (free Community edition) also works: *Open* the folder, then run *Maven → Lifecycle → package*.

## 2. Install

1. Put `GalaxyCraft-0.1.0.jar` in your server's `plugins/` folder.
2. Start the server once. It creates `plugins/GalaxyCraft/` with `config.yml`, `items.yml` and `crates.yml`.
3. Edit those files however you like, then run `/galaxy reload` (or restart).

---

## What's in it

### Planets: `/planet`
Opens a **Star Map** menu. Click a planet to warp there (you land at a random spot to explore).

| Planet | Type | Special |
|---|---|---|
| Terra Prime | Your main world | Safe home |
| Lunara | Low-gravity moon | Jump Boost + Slow Falling, **no air** |
| Ember-9 | Nether-like | Mobs drop Nebula Caches |
| The Void Expanse | End-like | **No air**, rare **Relic Vault** drops |

- **First visit** to a planet gives a discovery crate.
- Mobs you kill on planets drop **Star Fragments** (the currency) and sometimes crates.
- **Airless planets** hurt you unless you wear a helmet with `oxygen: true` (Oxygen Mask, Nova Helm, Crown of Andromeda).
- Planet worlds are generated automatically the first time someone visits. That causes a short lag spike;
  set `travel.preload-planets: true` to generate them at startup instead.

### Custom gear: `items.yml`
Rarities: Common → Uncommon → Rare → Epic → Legendary → **Mythic**.
- **Weapons** add bonus damage and roll **on-hit abilities**: Ion Storm (lightning), Solar Flare (fire),
  Cryo Burst (freeze), Siphon (lifesteal), Void Pull, Shockwave, Critical Strike, Nebula Cloud (blind).
- **Armor** adds **defense** (each point = 3% less damage, max 60%) and potion effects while worn.
- **One of a kind** (`unique: true`): only ONE can ever exist on the server. After someone gets it,
  it's removed from all crates. Uniques can't burn, despawn or be destroyed when dropped.
- Custom items can't be used as crafting ingredients.

### Loot crates: right-click to open
Crates open with a spinning-reel animation. Epic+ pulls get announced to the server, and finding a
one-of-a-kind item triggers a server-wide announcement.
- **Supply Pod** (16 fragments), **Nebula Cache** (64), **Ancient Relic Vault** (256, can contain uniques)
- `/forge` lists crates; `/forge <crate>` turns Star Fragments into a crate.

### Trading: `/trade <player>`
The other player gets a clickable **[ACCEPT] [DENY]**. A shared window opens: your items go on your side,
both players click their accept button, and the swap happens. **Any change resets both accepts**, so nobody
can swap something at the last second.

### PvP: fight for gear
When a player kills another player:
- With `keepInventory` **off**: everything drops as normal. If a one-of-a-kind item drops, the server is told.
- With `keepInventory` **on**: one-of-a-kind items **always** drop, and each other Rare+ custom item has a
  25% chance to drop. (All configurable in `config.yml` under `pvp:`.)

---

## Commands

| Command | Who | What |
|---|---|---|
| `/planet` | everyone | Star Map menu |
| `/planet list` / `/planet <id>` | everyone | List / warp by name |
| `/trade <player>` | everyone | Send a trade request |
| `/trade accept\|deny <player>` | everyone | Answer a request |
| `/forge [crate]` | everyone | Forge crates from Star Fragments |
| `/galaxy give <player> <item> [amount]` | op | Give a custom item |
| `/galaxy crate <player> <crate> [amount]` | op | Give crates |
| `/galaxy items` / `crates` / `uniques` | op | List everything |
| `/galaxy unique reset <item>` | op | Let a lost unique be found again |
| `/galaxy reload` | op | Reload configs |

Permissions: `galaxycraft.admin` (op), `galaxycraft.planet`, `galaxycraft.trade`, `galaxycraft.forge`
(everyone), `galaxycraft.travel.bypasscooldown` (op).

## Adding your own items

Add a block in `items.yml`, for example:

```yaml
  comet_hammer:
    name: "Comet Hammer"
    material: MACE
    rarity: LEGENDARY
    damage: 5
    abilities: ["SHOCKWAVE:0.25", "LIGHTNING:0.10"]
    effects: ["strength:0"]
    glow: true
```

Then add it to a crate in `crates.yml` with a weight, and run `/galaxy reload`.

## Data files
- `uniques.yml`: which one-of-a-kind items exist and who first claimed them
- `players.yml`: which planets each player has discovered
