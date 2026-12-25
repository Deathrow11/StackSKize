package io.github.stackskize;

import ch.njol.skript.classes.Changer.ChangeMode;
import ch.njol.skript.doc.Description;
import ch.njol.skript.doc.Examples;
import ch.njol.skript.doc.Name;
import ch.njol.skript.doc.Since;
import ch.njol.skript.expressions.base.SimplePropertyExpression;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;

@Name("Player Stack Size")
@Description({"How many of each stackable item a player can hold in one slot.",
        "Not set for players who use the normal stack sizes. Resetting goes back to normal."})
@Examples({"set stack size of player to 1000",
        "add 100 to stack size of player",
        "reset stack size of player"})
@Since("1.0.0")
public final class ExprStackSize extends SimplePropertyExpression<Player, Long> {

    private static final int DEFAULT_SIZE = 64;

    @Override
    public Long convert(Player player) {
        Integer size = StackSKize.manager().getSize(player);
        return size == null ? null : size.longValue();
    }

    @Override
    public Class<?>[] acceptChange(ChangeMode mode) {
        return switch (mode) {
            case SET, ADD, REMOVE, RESET, DELETE -> new Class<?>[]{Number.class};
            default -> null;
        };
    }

    @Override
    public void change(Event event, Object[] delta, ChangeMode mode) {
        StackManager manager = StackSKize.manager();
        long value = delta == null ? 0 : ((Number) delta[0]).longValue();
        for (Player player : getExpr().getArray(event)) {
            Integer current = manager.getSize(player);
            long base = current == null ? DEFAULT_SIZE : current;
            switch (mode) {
                case SET -> manager.setSize(player, value);
                case ADD -> manager.setSize(player, base + value);
                case REMOVE -> manager.setSize(player, base - value);
                default -> manager.resetSize(player);
            }
        }
    }

    @Override
    public Class<? extends Long> getReturnType() {
        return Long.class;
    }

    @Override
    protected String getPropertyName() {
        return "stack size";
    }
}
