# StackSKize

A [Skript](https://github.com/SkriptLang/Skript) addon that sets how many items each player can hold in one slot, past Minecraft's limit of 99.

```
command /stacksize1000:
	trigger:
		make stack size for player to 1000
```

## Requirements

Download the jar for your Minecraft version from the [releases](https://github.com/Deathrow11/StackSKize/releases):

| Paper | Jar | Skript | Java |
| --- | --- | --- | --- |
| 1.21.11 | `mc1.21.11` | 2.17.1 | 21 or newer |
| 26.1.2 | `mc26.1` | 2.17.2 | 25 or newer |
| 26.2 | `mc26.2` | 2.17.2 | 25 or newer |
| 26.3 | `mc26.3` | 2.17.2 | 25 or newer |
| 26.4, 26.4.1 | `mc26.4` | a version that supports 26.4 (2.17.2 does not) | 25 or newer |

These are the versions it has been tested on. The 26.4 jar was tested with a development build of Skript, because no Skript release supports 26.4 yet.

Put the jar in `plugins/` next to Skript and restart the server. When updating, delete the old StackSKize jar first.

## Syntax

| What | Skript |
| --- | --- |
| Set | `make stack size for player to 1000` |
| Set | `set stack size of player to 1000` |
| Increase | `add 100 to stack size of player` |
| Decrease | `remove 100 from stack size of player` |
| Back to normal | `reset stack size of player` |
| Read | `stack size of player` |

- `make`, `set` and `add` all work in `make stack size for %players% to %number%`, and all three set the value.
- Write `player`, not `%player%`. In Skript, percent signs are only for text in quotes.
- The size is saved with the player, and can be from 1 to 1,000,000,000.
- `stack size of player` is not set for players with normal stack sizes. Adding or removing starts from 64.

### Items in scripts

**Use these in shop and sell scripts.** Skript's own `remove {_n} of oak log from player` doesn't remove items from big stacks when the amount is a variable, so players could be paid and keep the items.

| What | Skript |
| --- | --- |
| Take items | `stack take {_n} of oak log from player` |
| Give items, also to a full inventory with room on a stack | `stack give {_n} of oak log to player` |
| Same, but drop what doesn't fit | `stack give {_n} of oak log to player or drop` |
| Count named items | `stack amount of diamond named "&bGem" for player` |
See [examples/stackskize.sk](examples/stackskize.sk) for more commands.

## How it behaves

- Only items that already stack are changed. Swords, armor, potions and other unstackable items stay at 1.
- Large stacks are for the player's inventory. A container slot holds up to 99 while it is open, and is split back into normal stacks when closed if there is room.
- A large stack drops as one item. A player with normal stack sizes gets it as normal stacks.
- After a reset, stacks that are too big are split into empty slots. Anything that doesn't fit stays where it is until there is room.

## Before you remove the plugin

**Without StackSKize, Minecraft can't read stacks above 99 and reduces them to a single item or removes them.** Make sure players have no stacks above 99 first, for example by resetting their stack size with enough free slots. Back up your world before you install or remove it. Stacks of 99 or less in the inventories of players who logged out normally are not affected.

## Limitations

- Items in the inventory of a player with a custom size carry extra data. Plugins that compare items exactly, such as some shops, may not see them as equal to plain items.
- Giving more items than would fit as normal stacks still overflows, because they are only combined after they arrive.
- In creative mode, the client splits stacks at 99 when you move them. No items are lost.
- Clicks on big stacks can show the wrong count for a moment until the server corrects it, because the client only knows about 99.

## Building

```
./gradlew build
```

This needs JDK 25 or newer, and writes one jar per Minecraft version to `build/libs/`.