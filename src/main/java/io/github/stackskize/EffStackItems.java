package io.github.stackskize;

import ch.njol.skript.aliases.ItemType;
import ch.njol.skript.doc.Description;
import ch.njol.skript.doc.Examples;
import ch.njol.skript.doc.Name;
import ch.njol.skript.doc.Since;
import ch.njol.skript.lang.Effect;
import ch.njol.skript.lang.Expression;
import ch.njol.skript.lang.SkriptParser.ParseResult;
import ch.njol.util.Kleenean;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.inventory.ItemStack;

@Name("Stack Give / Take")
@Description({"Gives items to or takes items from players, treating items in big stacks the same as normal ones.",
        "What doesn't fit isn't given, unless you add 'or drop'.",
        "Use these when the amount comes from a variable, or when a player's inventory may be full."})
@Examples({"stack give {_amount} of oak log to player",
        "stack take {_amount} of oak log from player"})
@Since("1.1.0")
public final class EffStackItems extends Effect {

    static final String[] PATTERNS = {
            "stack give %itemstacks% to %players% [drop:or drop]",
            "stack take %itemtypes% from %players%"
    };

    private Expression<?> items;
    private Expression<Player> players;
    private boolean give;
    private boolean drop;

    @Override
    @SuppressWarnings("unchecked")
    public boolean init(Expression<?>[] expressions, int pattern, Kleenean delayed, ParseResult result) {
        items = expressions[0];
        players = (Expression<Player>) expressions[1];
        give = pattern == 0;
        drop = result.hasTag("drop");
        return true;
    }

    @Override
    protected void execute(Event event) {
        Object[] values = items.getArray(event);
        for (Player player : players.getArray(event)) {
            for (Object value : values) {
                if (give)
                    StackSKize.manager().give(player, (ItemStack) value, drop);
                else
                    StackSKize.manager().take(player, (ItemType) value);
            }
        }
    }

    @Override
    public String toString(Event event, boolean debug) {
        return "stack " + (give ? "give " : "take ") + items.toString(event, debug)
                + (give ? " to " : " from ") + players.toString(event, debug) + (drop ? " or drop" : "");
    }
}