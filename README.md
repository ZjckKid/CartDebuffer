# CartDebuffer

Tested on **Purpur 1.21.11**.
Expected to work on **Paper/Purpur 1.21-26.4** with a single JAR

That plugin modifies the damage entities receive
from **TNT Minecart** explosions. It allows you to test
different damage balancing approaches **live** and
choose the best one without restarting the server.

---

## 1. How It Works

The plugin listens for `EntityDamageEvent` events with the cause
`ENTITY_EXPLOSION` or `BLOCK_EXPLOSION`. To ensure that the damage comes
specifically from a **TNT Minecart**, rather than regular TNT or a
Creeper explosion, it checks the damage source through
`event.getDamageSource()`.

The plugin only changes damage for entities that the vanilla explosion
already hit. It cannot extend the blast radius, so an entity that vanilla
would not damage at all is never damaged by any mode.

If you want to disable the plugin completely and restore vanilla
behavior, simply set `entity-damage.enabled: false` in the configuration
or run `/cartdebuff toggle`.

---

## 2. Damage Modes

Switch modes with:

```text
/cartdebuff mode <mode>
```

### `multiplier` - Simple Multiplier

```text
final_damage = input_damage × multiplier × obstruction_factor
```

Scales the damage by `multiplier` and then limits the result to the range
`min-damage`..`max-damage`. What `input_damage` is depends on
[`use-final-damage`](#use-final-damage): the raw damage before armor,
enchantments and effects (`false`), or the damage the player would really
have taken in vanilla (`true`).

**Best for:** situations where you like the vanilla damage behavior
(distance scaling, explosion strength, etc.) but simply want to make it
stronger or weaker proportionally.

---

### `fixed` - Fixed Damage

```text
final_damage = damage × obstruction_factor
```

Every TNT Minecart explosion deals the same `damage`, regardless of
distance, explosion strength or the number of minecarts. Only walls
(see [Obstruction](#obstruction-walls)) can lower it.

**Best for:** highly predictable gameplay, such as PvP arenas where
damage should always remain the same.

---

### `distance-falloff` - Fixed Damage with Distance Falloff

```text
final_damage = max(min-damage, curve(distance) × base-damage × obstruction_factor)
```

`base-damage` is the damage at the explosion center. It decreases with the
distance from the explosion until it reaches `0` at `falloff-radius`.
With `x = distance / falloff-radius` (`0` at the minecart, `1` at the radius),
the `falloff-curve` options are:

| Curve         | Formula                                | Behavior                                                                                  |
|---------------|----------------------------------------|-------------------------------------------------------------------------------------------|
| `linear`      | `1 - x`                                | Constant decrease.                                                                        |
| `quadratic`   | `(1 - x)²`                             | Drops quickly close to the minecart and flattens out towards the radius (default).        |
| `exponential` | `(e^(-3x) - e^(-3)) / (1 - e^(-3))`    | Drops very fast right next to the minecart, then tails off slowly and reaches 0 at the radius. |

`min-damage` is the lowest damage that can be dealt to an entity the
explosion reached.

**Best for:** the most realistic and flexible model. Players behind
walls or farther away receive significantly less damage than those
standing nearby.

---

### `stepped-zones` - Stepped Distance Zones

```text
final_damage = damage_of_first_matching_zone × obstruction_factor
```

Instead of a smooth curve, damage is divided into fixed distance ranges.
Zones are checked from top to bottom and the first zone whose `max-distance`
is greater than or equal to the victim's distance is used, so keep them
sorted by `max-distance`. Entities farther away than every zone take `0`
damage.

```yaml
zones:
  - max-distance: 2.0   # up to 2 blocks
    damage: 12.0
  - max-distance: 4.0   # from 2 to 4 blocks
    damage: 7.0
  - max-distance: 6.0   # from 4 to 6 blocks
    damage: 3.0
  - max-distance: 999.0 # everything beyond
    damage: 0.0
```

**Best for:** simple, predictable balancing without complex calculations.

---

### Obstruction (Walls)

Every mode can take walls into account. A ray is traced from the minecart
to the victim and each opaque block on the way removes a fraction of the
damage:

```text
obstruction_factor = max(0, 1 - blocks × damage-reduction-per-block)
```

The shared values live in `entity-damage.obstruction`:

| Option                       | Description                                                                                                          |
|------------------------------|----------------------------------------------------------------------------------------------------------------------|
| `damage-reduction-per-block` | Fraction of damage removed per opaque block, from `0.0` to `1.0` (`0.15` = 15% per block).                           |
| `max-blocks-checked`         | Maximum number of blocks counted, which keeps the check cheap through thick walls.                                   |

Each mode has its own `use-obstruction` option (`true` by default) to turn
this on or off for that mode.

---

### `use-final-damage`

`entity-damage.use-final-damage` decides what happens to the vanilla damage
reductions (armor, armor toughness, protection enchantments including
Blast Protection, and Resistance). It affects **all** modes.

| Value             | Behavior                                                                                                                                                                                                                                  |
|-------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `false` (default) | The damage calculated by the mode is final. Armor and enchantments are ignored. Resistance is applied separately (20% per level, level 5 is immune). `multiplier` multiplies the raw damage before any reduction.                         |
| `true`            | Vanilla reductions are respected. `multiplier` multiplies the damage the player would really take in vanilla. The other modes treat their number as damage before reductions, so armor, enchantments and Resistance reduce it as in vanilla. |

Absorption (golden hearts) is deducted in both cases. When a player is hit
while blocking with a shield and `use-final-damage` is `true`, the vanilla
reductions cannot be calculated and are skipped for that hit.

---

### Shield Blocking

If the victim is a player actively blocking with a shield (right-click)
and the explosion happens within the configured angle in front of them,
the damage can be fully or partially negated - matching vanilla behavior
for creepers and TNT. The plugin replaces the vanilla shield reduction
with its own, so the settings below fully control the result.

Configured under `settings.shield-block`:

| Option              | Description                                                                                                              |
|---------------------|--------------------------------------------------------------------------------------------------------------------------|
| `enabled`           | Enables/disables shield blocking entirely                                                                                |
| `damage-reduction`  | Fraction of damage removed on a successful block, from `0.0` to `1.0` (`1.0` = fully blocks, vanilla-accurate)           |
| `max-angle-degrees` | Maximum angle between the player's facing direction and the explosion for the block to count (vanilla uses roughly 90°)  |

---

## 3. General Settings (`settings`)

| Setting                 | Description                                                                                                                      |
|-------------------------|----------------------------------------------------------------------------------------------------------------------------------|
| `debug`                 | Logs every damage recalculation to the console, including the original value, new value, mode, distance, and shield-block status |
| `notify-admins-in-chat` | Sends the same information to players with the `cartdebuffer.admin` permission                                                   |
| `only-players`          | `true` - only players are affected; `false` - all living entities (mobs included) are affected. Non-living entities are never affected |
| `disabled-worlds`       | List of worlds where the plugin does not modify damage                                                                           |
| `shield-block`          | See [Shield Blocking](#shield-blocking) section above                                                                            |

All messages, including the admin notification and the `info` output, are
configurable in the `messages` section and support MiniMessage.

---

## 4. Commands

| Command                   | Description                                                                                  |
|---------------------------|----------------------------------------------------------------------------------------------|
| `/cartdebuff reload`      | Reloads `config.yml` from disk without restarting the server                                 |
| `/cartdebuff mode <mode>` | Switches the active damage mode                                                              |
| `/cartdebuff toggle`      | Enables or disables all damage processing (restores vanilla behavior)                        |
| `/cartdebuff info`        | Displays the plugin state, the active mode, `use-final-damage` and all available modes       |

All commands require the `cartdebuffer.admin` permission (by default,
only server operators have it). Tab completion is supported for mode
names.

**Important:** the `mode` and `toggle` commands immediately save the new
value both in memory and in `config.yml` (`plugin.saveConfig()`), so the
change persists across server restarts.

---

## 5. Finding the Best Mode (Practical Guide)

1. Join the server with `op` permissions.
2. Try each mode one by one:

   ```text
   /cartdebuff mode multiplier
   /cartdebuff mode fixed
   /cartdebuff mode distance-falloff
   /cartdebuff mode stepped-zones
   ```

3. After manually changing values in the configuration (`damage`,
   `multiplier`, etc.), run `/cartdebuff reload` to apply the changes
   without switching modes.
4. Enable `settings.debug: true` and run `/cartdebuff reload` to see
   every damage recalculation in the console (old value, new value,
   distance).
5. Once you've found the mode you like, simply leave it as
   `active-mode` in `config.yml` (or use the `mode` command, which saves
   it automatically).

---

## 6. Building

```bash
mvn clean package
```

The compiled JAR will be available at `target/CartDebuffer-<version>.jar`.
Place it into your server's `plugins/` directory.

---

## 7. Changelog

- **1.2.0**
  - Added `entity-damage.use-final-damage`: chooses between ignoring armor/enchantments/Resistance (`false`) and respecting them (`true`) in all modes; `multiplier` uses the raw or the final vanilla damage accordingly.
  - Walls are now supported by every mode: shared `entity-damage.obstruction` settings and a per-mode `use-obstruction` option. Old obstruction keys are migrated automatically.
  - Shields now lose durability on a successful block, as in vanilla.
  - Unknown or incomplete `active-mode` now logs an error and falls back to `distance-falloff` instead of stripping armor and leaving damage unchanged.
  - Fixed the `exponential` falloff curve (it did not reach full damage at the center and did not match its description).
  - Fixed the absorption amount being left stale when the damage was replaced, which could heal the victim.
  - `shield-block.damage-reduction` and `max-angle-degrees` are clamped to valid ranges.
  - `only-players: false` no longer affects non-living entities.
  - All plugin messages (admin notifications, `info`) now use MiniMessage and are configurable.
  - Support for Paper/Purpur up to 26.4 with the same JAR.
- **1.1.1** - Fixed Resistance effect being ignored entirely by the plugin's damage calculation.
- **1.1** - Added shield blocking against TNT Minecart explosions; fixed absorption (golden hearts) not being deducted.
- **1.0** - Initial release.