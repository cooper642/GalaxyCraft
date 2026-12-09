# GalaxyCraft

A Paper/Spigot plugin for a galaxy-exploration Minecraft server: warp between planets, open loot crates,
collect custom gear (including **one-of-a-kind** items that only one player can own), trade safely, and
fight other players for their gear.

**Server:** Paper 26.3 (tested) or newer, Java 25 on the server. The plugin itself builds with Java 21.

---

## 1. Build the plugin (.jar)

You need **Java 21 (JDK)** and **Maven**.

```bash
cd GalaxyCraft
mvn package
```

The plugin appears at `target/GalaxyCraft-0.8.2.jar`.

**No Java/Maven on your computer?** Push this folder to a GitHub repository. The included workflow
(`.github/workflows/build.yml`) builds it automatically. Open the **Actions** tab, click the latest run,
and download **GalaxyCraft-plugin** at the bottom.

IntelliJ IDEA (free Community edition) also works: *Open* the folder, then run *Maven → Lifecycle → package*.

## 2. Install

1. Put `GalaxyCraft-0.8.2.jar` in your server's `plugins/` folder.
2. Start the server once. It creates `plugins/GalaxyCraft/` with `config.yml`, `items.yml` and `crates.yml`.
3. Edit those files however you like, then run `/galaxy reload` (or restart).

When you install a new version, it automatically adds new planets, bosses, items, crates, quests and settings into
your existing files, so you never have to copy `.yml` files by hand. Your own changes are kept.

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
| Aquaria | Coral-reef water world | Everyone breathes underwater; boss: **Abyssal Leviathan** |
| Crystallis | Ice-spike crystal world | **No air**; boss: **Frost Sovereign** |
| Verdantia | Jungle world | Boss: **Jungle Behemoth** (can drop Supernova Cores) |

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

### Mythic Relics: `/mythics`
A menu showing every one-of-a-kind item: whether it has been found yet, who found it first, and who was
**last seen holding it**. The server checks online players' inventories and ender chests every 10 seconds.

### Auction House: `/ah`
- Hold an item and type `/ah sell <price>` to list it for that many Star Fragments.
- `/ah` opens the market. Click an item to buy it (with a confirm screen), or click your own to take it back.
- When something sells, the seller gets paid instantly if they're online; otherwise the money waits in their
  **Collection Box** (`/ah collect`, or the ender chest button in the menu).
- Unsold items come back after 48 hours. Max 5 listings each, 5% sales tax. (All in `config.yml` under `auction:`)
- Legendary and one-of-a-kind listings get announced to the server.

### Villager Recruiter: `/recruit`
Pick a job (Librarian, Farmer, Armorer, ...) and pay Star Fragments, and a villager with that job appears where you
stand. Its job is locked so it keeps its trades. Default 32 fragments, Librarian 64, Cleric 48 (`villagers:` in config).

### Galaxy Station: `/station`
A hub floating in space, built automatically the first time the server starts. It has a **launch pad for every planet**:
step on one to warp there. New players start at the station, and players respawn there when they die (unless they
have a bed). It's a safe zone that nobody can break, and if you fall off you're put back in the middle.
If you add planets later, run `/galaxy station rebuild` to rebuild the pads.

### Planet bosses: `bosses.yml`
Every few minutes, a boss spawns near players on its planet, with a boss health bar and special attacks:
- **Magma Titan** (Ember-9): fireballs, ground slams, magma cube minions
- **Lunar Colossus** (Lunara): crushing leaps, ground slams, minions
- **Void Wraith** (Void Expanse): lightning storms, void pull, endermite minions

Bosses drop lots of Star Fragments and crates. The player who dealt the most damage has a chance to win an
unclaimed **ONE OF A KIND** relic. Admins can use `/galaxy boss spawn <boss>` to test them.

### Daily rewards: `/daily`
One reward per day. Coming back on days in a row builds a streak with more fragments each day (5 → 25), and every
7-day streak gives a free Nebula Cache.

### Bounties: `/bounty <player> <amount>`
Pay Star Fragments to put a bounty on someone. Whoever defeats them collects all of it. `/bounty` lists the most wanted.

### Leaderboards: `/top`
Top explorers, richest players, mythic hoarders, boss slayers, bounty hunters and best daily streaks.

### Star Fragment economy
By default **Star Fragments come from quests and from selling items** (`/sell`, up to 150 a day) (`economy.fragments-only-from-quests: true` in config.yml).
Mobs, bosses and crates don't drop them, and `/daily` gives a Supply Pod instead. Players can still trade them,
sell for them on `/ah`, and collect bounties. Set the option to `false` to turn the other sources back on.

### Quests: `/quests`
Every day each player gets 3 random quests from `quests.yml`: kill mobs on a planet, beat a boss, mine diamonds,
open crates, trade, win PvP fights and more. Each quest pays Star Fragments (some give crates too), and finishing all
three gives a bonus Nebula Cache. New quests every day at midnight (server time).

### Weekly quests
Alongside the 3 daily quests, every Monday each player gets 3 **weekly quests** from `weekly-quests.yml`: bigger goals
like "help defeat 5 bosses" or "complete 12 daily quests", with big fragment rewards. Finishing all three gives
150 fragments and an Ancient Relic Vault. They show in the bottom row of `/quests`.

### Ship upgrades: `/upgrades`
Permanent upgrades bought with Star Fragments:
- **Warp Drive** (3 levels): warp cooldown -25% / -50% / -75%
- **Deflector Shields** (3 levels): +1 / +2 / +3 defense at all times
- **Oxygen Recycler** (2 levels): half damage without air, then no helmet needed at all
- **Cargo Hold** (3 levels): +2 / +4 / +6 Auction House listings
- **Quest Computer** (1 level): +1 daily quest every day

### Item upgrading: `/enhance`
Hold a custom weapon or armor piece and type `/enhance` to see the cost, then `/enhance confirm`. Each level (up to +5)
gives weapons +1 damage and +2% ability chance, and armor +0.5 defense. Normal items cost a second copy of the same
item plus 15 fragments per level. One-of-a-kind items cost 100 fragments per level instead (there's no second copy).

### Planet events
Every 40 minutes something happens:
- **Meteor Shower:** glowing crates crash down near players on a planet for 4 minutes
- **Double Quests:** all quest progress counts twice for 30 minutes
- **Boss Rush:** a planet boss appears right away
- **Gravity Storm:** super jumps and floaty falls on a planet for 4 minutes

Admins can start one with `/galaxy event start <type>`.

### Ranks: `/rank`
Complete quests to get promoted: **Cadet → Ensign (10) → Lieutenant (30) → Commander (60) → Captain (100) →
Commodore (160) → Admiral (250) → Galactic Legend (400)**. Every promotion gives fragments and a crate, and your rank
shows in chat and the tab list. Ranks are set in `config.yml` under `ranks:`.

### Mounts
Mount items come from crates. Right-click one to summon your mount and ride it; get off (or right-click again)
and it disappears. Mounts can't be hurt, stolen, bred or have their saddle taken.
- **Star Steed**, **Nebula Stallion** (fast horses), **Meteor Runner** (zombie horse), **Void Steed** (skeleton horse, fastest)
- **Dune Crawler** (camel, two seats)
- **Star Cruiser** (flying happy ghast, four seats) and the mythic **Comet Leviathan** (fastest flyer)

Mount stats are in `mounts.yml`.

### Safe zones
No PvP on Terra Prime (your main world) or the Galaxy Station. Change which worlds are safe under `safe-zones:` in
config.yml. After a PvP hit you can't warp away for 10 seconds, so nobody can escape mid-fight.

---

### Bank: `/bank`
Keep Star Fragments safe: banked fragments can't be dropped or lost. Whenever something costs fragments (forging,
upgrades, the Auction House, bounties, villagers, /enhance) they come from your inventory first, then your bank.
Use the menu buttons or `/bank deposit <amount|all>`, `/bank withdraw <amount|all>`, `/bank balance`.

### Selling: `/sell`
Sell **any** item to the server for Star Fragments, paid straight into your bank.
- `/sell` opens a chest: put items in and press **SELL**. Anything that can't be sold is given back.
- `/sell hand` sells what you're holding; `/sell all` sells every plain item in your inventory (never custom gear,
  crates, tools, weapons or armor). `/worth` shows what the held item sells for.
- Prices are low on purpose (about 64 cobblestone or 1 diamond = 1 fragment). Part-fragments are saved until they add
  up to a whole one. Custom gear sells by rarity; Mythics and Star Fragments can't be sold.
- Each player can earn at most **150 fragments a day** from selling (`sell: daily-limit` in config.yml).
- Prices are in `sell-prices.yml` (wildcards like `"*_LOG"` work).

### Homes & teleport requests
- `/sethome [name]` saves where you're standing (up to 3 homes; not on the station). `/home [name]` takes you back,
  `/homes` lists them with clickable [GO] buttons, `/delhome <name>` deletes one.
- `/tpa <player>` asks to teleport to someone; `/tpahere <player>` asks them to come to you. They click
  [ACCEPT] or [DENY] (or type `/tpaccept` / `/tpdeny`). Requests expire after 60 seconds.
- Every teleport has a 3-second warm-up. Moving or getting hurt cancels it, and you can't teleport during PvP combat.
- You can't teleport to a home or player on a closed planet. Settings: `homes:` and `teleport:` in config.yml.

## Admin panel: `/galaxy admin`
A click menu for ops. Green = on, red = off; changes work instantly and are saved in `toggles.yml`.
- **Planets:** close a planet (players can't warp there, its boss stops spawning, events skip it)
- **Crates:** stop a crate from being opened or forged (players keep the crate items)
- **Player commands:** turn off any of /planet, /station, /quests, /daily, /forge, /trade, /ah, /bounty, /upgrades,
  /enhance, /recruit, /mythics, /top, /rank, /home (with /sethome, /homes, /delhome), /tpa (with /tpahere, /tpaccept, /tpdeny), /bank and /sell (with /worth)
- **Features:** Keep Inventory (works on every planet at once), planet bosses, galaxy events, PvP gear drops, mounts

Ops can still use anything that's switched off, so they can test it.

## Commands

| Command | Who | What |
|---|---|---|
| `/planet` | everyone | Star Map menu |
| `/planet list` / `/planet <id>` | everyone | List / warp by name |
| `/trade <player>` | everyone | Send a trade request |
| `/trade accept\|deny <player>` | everyone | Answer a request |
| `/forge [crate]` | everyone | Forge crates from Star Fragments |
| `/ah`, `/ah sell <price>`, `/ah mine`, `/ah collect` | everyone | Auction House |
| `/mythics` | everyone | Who has each one-of-a-kind relic |
| `/recruit` | everyone | Buy a villager with a chosen job |
| `/station` | everyone | Back to the Galaxy Station |
| `/daily` | everyone | Daily reward |
| `/bounty`, `/bounty <player> <amount>` | everyone | Wanted list / place a bounty |
| `/top` | everyone | Leaderboards |
| `/quests` | everyone | Daily and weekly quests |
| `/bank`, `/bank deposit/withdraw <amount|all>` | everyone | Bank |
| `/sell`, `/sell hand`, `/sell all`, `/worth` | everyone | Sell items for Star Fragments |
| `/sethome`, `/home`, `/homes`, `/delhome` | everyone | Homes |
| `/tpa`, `/tpahere`, `/tpaccept`, `/tpdeny` | everyone | Teleport requests |
| `/upgrades` | everyone | Ship upgrades |
| `/enhance`, `/enhance confirm` | everyone | Upgrade held weapon/armor |
| `/rank` | everyone | Your rank and the ladder |
| `/galaxy event start <type> [planet]` / `stop` | op | Start or stop an event |
| `/galaxy boss spawn <boss>` / `killall` | op | Test or clear bosses |
| `/galaxy station rebuild` | op | Rebuild the station's launch pads |
| `/galaxy admin` | op | Switch planets, crates, commands and features on/off |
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
- `auctions.yml`: Auction House listings and Collection Boxes
- `bank.yml`: bank balances; `sell-prices.yml`: what items sell for (you can edit this)
- `bosses.yml`, `quests.yml`, `mounts.yml`: boss, quest and mount settings (you can edit these)
- `station.yml`, `stats.yml`, `daily.yml`, `bounties.yml`: saved data
