package io.github.stackskize;

import ch.njol.skript.Skript;
import ch.njol.skript.expressions.base.PropertyExpression;
import org.bukkit.plugin.java.JavaPlugin;
import org.skriptlang.skript.registration.DefaultSyntaxInfos;
import org.skriptlang.skript.registration.SyntaxInfo;
import org.skriptlang.skript.registration.SyntaxRegistry;

public final class StackSKize extends JavaPlugin {

    private static StackManager manager;
    private boolean clientSafe;

    /** Only valid while the plugin is enabled; the Skript syntax classes use it. */
    public static StackManager manager() {
        return manager;
    }

    @Override
    public void onLoad() {
        // Must happen before any world loads: big stacks already on disk are read through this limit.
        try {
            CodecPatcher.raiseLimit();
            ClientLimit.patchNetwork();
            clientSafe = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            getLogger().severe("Could not raise the server's 99 item limit: " + e);
        }
    }

    @Override
    public void onEnable() {
        int limit = StackManager.HARD_LIMIT;
        if (!clientSafe || !CodecPatcher.canSaveBigStacks()) {
            limit = CodecPatcher.VANILLA_LIMIT;
            getLogger().severe("This server version can't handle stacks above 99, so StackSKize is capping stack "
                    + "sizes at 99 to keep items safe. Please report this with your server version.");
        }

        manager = new StackManager(this, limit);
        getServer().getPluginManager().registerEvents(manager, this);
        getServer().getScheduler().runTaskTimer(this, manager::tick, 1L, 1L);
        getServer().getOnlinePlayers().forEach(manager::load);

        SyntaxRegistry syntaxes = Skript.instance().registerAddon(StackSKize.class, getName()).syntaxRegistry();
        syntaxes.register(SyntaxRegistry.EFFECT,
                SyntaxInfo.simple(EffStackSize.class, EffStackSize::new, EffStackSize.PATTERNS));
        syntaxes.register(SyntaxRegistry.EFFECT,
                SyntaxInfo.simple(EffStackItems.class, EffStackItems::new, EffStackItems.PATTERNS));
        syntaxes.register(SyntaxRegistry.EXPRESSION,
                DefaultSyntaxInfos.Expression.builder(ExprStackAmount.class, Long.class)
                        .supplier(ExprStackAmount::new).addPatterns(ExprStackAmount.PATTERNS).build());
        syntaxes.register(SyntaxRegistry.EXPRESSION,
                PropertyExpression.infoBuilder(ExprStackSize.class, Long.class, "stack[ ]size", "players", false)
                        .supplier(ExprStackSize::new).build());
    }

    @Override
    public void onDisable() {
        // Plugins are disabled before players are saved on shutdown.
        if (manager != null)
            getServer().getOnlinePlayers().forEach(manager::unload);
    }
}
