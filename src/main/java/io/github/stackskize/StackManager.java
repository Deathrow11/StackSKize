package io.github.stackskize;

import ch.njol.skript.aliases.ItemType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerAttemptPickupItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps the items a player holds in line with that player's stack size.
 *
 * <p>The limit is a component on the item itself, so items are marked when they enter an inventory and
 * restored when they leave it. The mark remembers the item's original limit.
 */
public final class StackManager implements Listener {

    /** Two full stacks still add up to less than the largest int. */
    public static final int HARD_LIMIT = 1_000_000_000;
    private static final int NO_OVERRIDE = -1;
    private static final int STORAGE_SLOTS = 36;

    private final NamespacedKey sizeKey;
    private final NamespacedKey markKey;
    private final int limit;
    private final Plugin plugin;
    /** Also read from network threads. */
    private final Map<UUID, Integer> sizes = new ConcurrentHashMap<>();

    StackManager(Plugin plugin, int limit) {
        this.sizeKey = new NamespacedKey(plugin, "size");
        this.markKey = new NamespacedKey(plugin, "original_max");
        this.limit = limit;
        this.plugin = plugin;
    }

    // ---- player settings ----

    /** The player's stack size, or null if they use the normal ones. */
    public Integer getSize(Player player) {
        return sizes.get(player.getUniqueId());
    }

    public void setSize(Player player, long size) {
        int value = (int) Math.clamp(size, 1, limit);
        player.getPersistentDataContainer().set(sizeKey, PersistentDataType.INTEGER, value);
        sizes.put(player.getUniqueId(), value);
        update(player, true);
    }

    public void resetSize(Player player) {
        player.getPersistentDataContainer().remove(sizeKey);
        sizes.remove(player.getUniqueId());
        update(player, true);
    }

    void load(Player player) {
        Integer size = player.getPersistentDataContainer().get(sizeKey, PersistentDataType.INTEGER);
        if (size != null)
            sizes.put(player.getUniqueId(), Math.min(size, limit));
        try {
            ClientLimit.watchCreative(player, this);
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().warning("Big stacks may not move properly in creative mode for " + player.getName() + ": " + e);
        }
        update(player, false); // don't merge stacks the player had split on purpose
    }

    /** Leaves only values vanilla can read on stacks of up to 99, so those survive removing the plugin. */
    void unload(Player player) {
        try {
            ClientLimit.unwatch(player);
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().warning("Could not stop watching " + player.getName() + "'s connection: " + e);
        }
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (isEmpty(item) || !isMarked(item))
                continue;
            if (item.getAmount() <= CodecPatcher.VANILLA_LIMIT && item.getMaxStackSize() > CodecPatcher.VANILLA_LIMIT)
                item.setData(DataComponentTypes.MAX_STACK_SIZE, CodecPatcher.VANILLA_LIMIT);
        }
        sizes.remove(player.getUniqueId());
    }

    // ---- items ----

    void tick() {
        for (Player player : org.bukkit.Bukkit.getOnlinePlayers())
            update(player, true);
    }

    private void update(Player player, boolean merge) {
        Integer size = getSize(player);
        PlayerInventory inventory = player.getInventory();
        // Respawning creates a new inventory, so this can't be set just once.
        int inventoryMax = Math.max(CodecPatcher.VANILLA_LIMIT, size == null ? 0 : size);
        if (inventory.getMaxStackSize() != inventoryMax)
            inventory.setMaxStackSize(inventoryMax);

        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (isEmpty(item))
                continue;
            boolean changed = apply(item, size);
            if (slot >= STORAGE_SLOTS)
                continue;
            if (changed && merge && size != null)
                mergeInto(inventory, slot, item);
            else if (item.getAmount() > item.getMaxStackSize() && isMarked(item))
                splitOverflow(inventory, STORAGE_SLOTS, item, size);
        }

        ItemStack cursor = player.getItemOnCursor();
        if (!isEmpty(cursor))
            apply(cursor, size);
    }

    /**
     * Gives an item the limit for this stack size (null for the normal one).
     *
     * @return whether the item's limit changed
     */
    private boolean apply(ItemStack item, Integer size) {
        Integer original = item.getPersistentDataContainer().get(markKey, PersistentDataType.INTEGER);
        if (size == null && original == null)
            return false;

        int normal;
        if (original == null)
            normal = item.getMaxStackSize();
        else
            normal = original == NO_OVERRIDE ? item.getType().getMaxStackSize() : original;
        if (normal <= 1)
            return false; // swords, armor, potions and so on stay unstackable

        int wanted = size == null ? normal : size;
        if (wanted == normal && item.getAmount() <= normal) {
            if (original == null)
                return false;
            restore(item, original);
            return true;
        }
        if (original != null && item.getMaxStackSize() == wanted)
            return false;

        if (original == null) {
            int mark = item.isDataOverridden(DataComponentTypes.MAX_STACK_SIZE) ? normal : NO_OVERRIDE;
            item.editPersistentDataContainer(data -> data.set(markKey, PersistentDataType.INTEGER, mark));
        }
        item.setData(DataComponentTypes.MAX_STACK_SIZE, wanted);
        return true;
    }

    /** Restores the limit of a marked item that came back from the client. */
    void reapply(Player player, ItemStack item) {
        Integer size = getSize(player);
        if (size != null && !isEmpty(item) && isMarked(item))
            apply(item, size);
    }

    private void restore(ItemStack item, int original) {
        item.editPersistentDataContainer(data -> data.remove(markKey));
        if (original == NO_OVERRIDE)
            item.resetData(DataComponentTypes.MAX_STACK_SIZE);
        else
            item.setData(DataComponentTypes.MAX_STACK_SIZE, original);
    }

    private boolean isMarked(ItemStack item) {
        return item.getPersistentDataContainer().has(markKey, PersistentDataType.INTEGER);
    }

    private static boolean isEmpty(ItemStack item) {
        return item == null || item.isEmpty();
    }

    /** Moves a newly arrived item onto matching stacks. */
    private static void mergeInto(Inventory inventory, int from, ItemStack item) {
        int max = item.getMaxStackSize();
        int left = item.getAmount();
        for (int slot = 0; slot < STORAGE_SLOTS && left > 0; slot++) {
            ItemStack target = inventory.getItem(slot);
            if (slot == from || isEmpty(target) || target.getAmount() >= max || !target.isSimilar(item))
                continue;
            int moved = Math.min(left, max - target.getAmount());
            target.setAmount(target.getAmount() + moved);
            left -= moved;
        }
        if (left == 0)
            inventory.setItem(from, null);
        else if (left != item.getAmount())
            item.setAmount(left);
    }

    /**
     * Gives an item, topping up the player's existing stacks first even when they have no empty slot.
     *
     * @param drop whether to drop what doesn't fit; otherwise it isn't given, like Skript's own give effect
     */
    public void give(Player player, ItemStack given, boolean drop) {
        if (isEmpty(given))
            return;
        PlayerInventory inventory = player.getInventory();
        ItemStack item = given.clone();
        apply(item, getSize(player));
        int max = item.getMaxStackSize();
        int left = item.getAmount();
        for (int slot = 0; slot < STORAGE_SLOTS && left > 0; slot++) {
            ItemStack target = inventory.getItem(slot);
            if (isEmpty(target) || target.getAmount() >= max || !target.isSimilar(item))
                continue;
            int moved = Math.min(left, max - target.getAmount());
            target.setAmount(target.getAmount() + moved);
            left -= moved;
        }
        for (int slot = 0; slot < STORAGE_SLOTS && left > 0; slot++) {
            if (!isEmpty(inventory.getItem(slot)))
                continue;
            ItemStack part = item.clone();
            part.setAmount(Math.min(left, max));
            left -= part.getAmount();
            inventory.setItem(slot, part);
        }
        if (drop && left > 0) {
            item.setAmount(left);
            player.getWorld().dropItem(player.getLocation(), item);
        }
    }

    /** Takes up to the type's amount from the player, matching items the way Skript does. */
    public void take(Player player, ItemType taken) {
        PlayerInventory inventory = player.getInventory();
        int left = taken.getAmount();
        for (int slot = 0; slot < inventory.getSize() && left > 0; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (isEmpty(item) || !matches(item, taken))
                continue;
            int removed = Math.min(left, item.getAmount());
            left -= removed;
            if (removed == item.getAmount())
                inventory.setItem(slot, null);
            else
                item.setAmount(item.getAmount() - removed);
        }
    }

    /** Counts the player's matching items, whether or not they are marked. */
    public long count(Player player, ItemType type) {
        long total = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (!isEmpty(item) && matches(item, type))
                total += item.getAmount();
        }
        return total;
    }
    /** The same check, in the same direction, as Skript's 'amount of' expression. */
    private boolean matches(ItemStack item, ItemType type) {
        return new ItemType(unmarked(item)).isSimilar(type);
    }

    private ItemStack unmarked(ItemStack item) {
        ItemStack copy = item.clone();
        Integer original = copy.getPersistentDataContainer().get(markKey, PersistentDataType.INTEGER);
        if (original != null)
            restore(copy, original);
        return copy;
    }
    /** Splits a stack that is too big into empty slots. What doesn't fit stays put, so nothing is lost. */
    private void splitOverflow(Inventory inventory, int slots, ItemStack item, Integer size) {
        int max = item.getMaxStackSize();
        for (int slot = 0; slot < slots && item.getAmount() > max; slot++) {
            if (!isEmpty(inventory.getItem(slot)))
                continue;
            ItemStack part = item.clone();
            part.setAmount(Math.min(max, item.getAmount() - max));
            item.setAmount(item.getAmount() - part.getAmount());
            apply(part, size);
            inventory.setItem(slot, part);
        }
        apply(item, size);
    }

    // ---- events ----

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        load(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        unload(event.getPlayer());
    }

    /** With no empty slot, a plain item can't join a marked stack, so mark it first and retry next tick. */
    @EventHandler(ignoreCancelled = true)
    public void onPickup(PlayerAttemptPickupItemEvent event) {
        Integer size = getSize(event.getPlayer());
        PlayerInventory inventory = event.getPlayer().getInventory();
        if (size == null || inventory.firstEmpty() != -1)
            return;
        ItemStack item = event.getItem().getItemStack().clone();
        if (!apply(item, size))
            return;
        for (int slot = 0; slot < STORAGE_SLOTS; slot++) {
            ItemStack target = inventory.getItem(slot);
            if (!isEmpty(target) && target.getAmount() < target.getMaxStackSize() && target.isSimilar(item)) {
                event.getItem().setItemStack(item);
                event.setCancelled(true);
                return;
            }
        }
    }

    /** Lets items shift-clicked out of a container join the player's marked stacks directly. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        if (event.getAction() != InventoryAction.MOVE_TO_OTHER_INVENTORY
                || !(event.getWhoClicked() instanceof Player player)
                || event.getClickedInventory() != event.getView().getTopInventory()
                || event.getSlotType() == InventoryType.SlotType.RESULT)
            return;
        Integer size = getSize(player);
        ItemStack item = event.getCurrentItem();
        if (size != null && !isEmpty(item))
            apply(item, size);
    }

    /** A bundle's contents are part of the bundle item, so stacks above 99 in one would break clicking it. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBundle(InventoryClickEvent event) {
        if (!event.getAction().name().endsWith("INTO_BUNDLE"))
            return;
        for (ItemStack item : new ItemStack[]{event.getCurrentItem(), event.getWhoClicked().getItemOnCursor()}) {
            if (!isEmpty(item) && isMarked(item))
                apply(item, null);
        }
    }

    /** Restores items left in containers, so they work with hoppers, sorters and other players. */
    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        Inventory inventory = event.getInventory();
        switch (inventory.getType()) {
            case CHEST, ENDER_CHEST, BARREL, SHULKER_BOX, HOPPER, DISPENSER, DROPPER -> {
                for (int slot = 0; slot < inventory.getSize(); slot++) {
                    ItemStack item = inventory.getItem(slot);
                    if (isEmpty(item) || !isMarked(item))
                        continue;
                    apply(item, null);
                    if (item.getAmount() > item.getMaxStackSize())
                        splitOverflow(inventory, inventory.getSize(), item, null);
                }
            }
            default -> { }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        ItemStack item = event.getEntity().getItemStack();
        // Bigger stacks stay marked, so they drop and get picked up as one stack.
        if (isMarked(item) && item.getAmount() <= item.getType().getMaxStackSize() && apply(item, null))
            event.getEntity().setItemStack(item);
    }
}
