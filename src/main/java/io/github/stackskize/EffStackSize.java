package io.github.stackskize;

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

@Name("Make Stack Size")
@Description("Sets how many of each stackable item a player can hold in one slot.")
@Examples("make stack size for player to 1000")
@Since("1.0.0")
public final class EffStackSize extends Effect {

    static final String[] PATTERNS = {
            "(make|set|add) [the] stack[ ]size (for|of) %players% to %number%"
    };

    private Expression<Player> players;
    private Expression<Number> size;

    @Override
    @SuppressWarnings("unchecked")
    public boolean init(Expression<?>[] expressions, int pattern, Kleenean delayed, ParseResult result) {
        players = (Expression<Player>) expressions[0];
        size = (Expression<Number>) expressions[1];
        return true;
    }

    @Override
    protected void execute(Event event) {
        Number value = size.getSingle(event);
        if (value == null)
            return;
        for (Player player : players.getArray(event))
            StackSKize.manager().setSize(player, value.longValue());
    }

    @Override
    public String toString(Event event, boolean debug) {
        return "make stack size for " + players.toString(event, debug) + " to " + size.toString(event, debug);
    }
}
