package io.github.stackskize;

import ch.njol.skript.aliases.ItemType;
import ch.njol.skript.doc.Description;
import ch.njol.skript.doc.Examples;
import ch.njol.skript.doc.Name;
import ch.njol.skript.doc.Since;
import ch.njol.skript.lang.Expression;
import ch.njol.skript.lang.SkriptParser.ParseResult;
import ch.njol.skript.lang.util.SimpleExpression;
import ch.njol.util.Kleenean;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;

@Name("Stack Amount")
@Description({"How many of an item a player has, treating items in big stacks the same as normal ones.",
        "Skript's own 'amount of' misses named items in big stacks."})
@Examples("set {_n} to stack amount of diamond named \"&bGem\" for player")
@Since("1.1.0")
public final class ExprStackAmount extends SimpleExpression<Long> {

    static final String[] PATTERNS = {"stack amount of %itemtypes% for %player%"};

    private Expression<ItemType> types;
    private Expression<Player> player;

    @Override
    @SuppressWarnings("unchecked")
    public boolean init(Expression<?>[] expressions, int pattern, Kleenean delayed, ParseResult result) {
        types = (Expression<ItemType>) expressions[0];
        player = (Expression<Player>) expressions[1];
        return true;
    }

    @Override
    protected Long[] get(Event event) {
        Player owner = player.getSingle(event);
        if (owner == null)
            return new Long[0];
        long total = 0;
        for (ItemType type : types.getArray(event))
            total += StackSKize.manager().count(owner, type);
        return new Long[]{total};
    }

    @Override
    public boolean isSingle() {
        return true;
    }

    @Override
    public Class<? extends Long> getReturnType() {
        return Long.class;
    }

    @Override
    public String toString(Event event, boolean debug) {
        return "stack amount of " + types.toString(event, debug) + " for " + player.toString(event, debug);
    }
}