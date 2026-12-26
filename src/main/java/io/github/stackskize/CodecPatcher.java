package io.github.stackskize;

import com.mojang.serialization.DataResult;
import io.papermc.paper.datacomponent.DataComponentTypes;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Minecraft refuses to save an item whose count or max_stack_size is outside 1-99, and an item that
 * can't be saved is lost. Both limits are a range check held in a field of the item codec, so this
 * finds those checks and replaces them with a wider one. Everything that stores items (players,
 * chests, dropped items) shares the same codec objects.
 */
final class CodecPatcher {

    static final int VANILLA_LIMIT = 99;
    private static final int MAX_VISITED = 200_000;

    private CodecPatcher() {}

    static void raiseLimit() throws ReflectiveOperationException {
        Deque<Object> queue = new ArrayDeque<>();
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());

        addItemCodecs(queue, seen, Class.forName("net.minecraft.world.item.ItemStack"));
        try {
            // Since 26.1, some stored items (such as those in chat text) use this instead, with its own limit.
            addItemCodecs(queue, seen, Class.forName("net.minecraft.world.item.ItemStackTemplate"));
        } catch (ClassNotFoundException e) {
            // older versions use ItemStack everywhere
        }
        Class<?> components = Class.forName("net.minecraft.core.component.DataComponents");
        add(queue, seen, read(components.getDeclaredField("MAX_STACK_SIZE"), null));

        while (!queue.isEmpty() && seen.size() < MAX_VISITED) {
            Object owner = queue.poll();
            for (Class<?> type = owner.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive())
                        continue;
                    Object value = read(field, owner);
                    // Recursive codecs are only built when first used, so build them now to have something to patch.
                    if (value instanceof Supplier<?> lazy && type.getName().startsWith("com.mojang.serialization.")
                            && type.getSimpleName().startsWith("Recursive"))
                        add(queue, seen, lazy.get());
                    // Fields of lambdas can't be written; the check is held by a normal class.
                    if (!type.isHidden() && isVanillaLimit(value))
                        field.set(owner, (Function<Integer, DataResult<Integer>>) CodecPatcher::check);
                    else
                        add(queue, seen, value);
                }
            }
        }
    }

    private static void addItemCodecs(Deque<Object> queue, Set<Object> seen, Class<?> type) throws IllegalAccessException {
        for (Field field : type.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType().getName().startsWith("com.mojang.serialization."))
                add(queue, seen, read(field, null));
        }
    }

    private static DataResult<Integer> check(Integer value) {
        return value >= 1 ? DataResult.success(value) : DataResult.error(() -> "Value must be positive: " + value);
    }

    private static Object read(Field field, Object owner) throws IllegalAccessException {
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void add(Deque<Object> queue, Set<Object> seen, Object value) {
        if (value != null && isCodecPart(value.getClass()) && seen.add(value))
            queue.add(value);
    }

    /** Keeps the search inside the codecs, so it doesn't wander into registries and worlds. */
    private static boolean isCodecPart(Class<?> type) {
        String name = type.getName();
        return name.startsWith("com.mojang.serialization.")
                || name.startsWith("com.mojang.datafixers.")
                || name.startsWith("com.google.common.base.Suppliers")
                || name.startsWith("net.minecraft.core.component.DataComponentType")
                || (name.startsWith("net.minecraft.") && type.isHidden());
    }

    /** Recognises the 1-99 check by what it accepts, so other range checks are left alone. */
    @SuppressWarnings("unchecked")
    private static boolean isVanillaLimit(Object value) {
        if (!(value instanceof Function<?, ?> function) || !value.getClass().getName().startsWith("net.minecraft.util.ExtraCodecs$$Lambda"))
            return false;
        try {
            Function<Object, Object> check = (Function<Object, Object>) function;
            return accepts(check, 1) && accepts(check, VANILLA_LIMIT)
                    && !accepts(check, 0) && !accepts(check, VANILLA_LIMIT + 1);
        } catch (RuntimeException e) {
            return false; // a check for some other type
        }
    }

    private static boolean accepts(Function<Object, Object> check, int value) {
        return check.apply(value) instanceof DataResult<?> result && result.result().isPresent();
    }

    /** Saves and reloads a big stack for real, rather than trusting that the patch worked. */
    static boolean canSaveBigStacks() {
        try {
            ItemStack item = ItemStack.of(Material.COBBLESTONE);
            item.setData(DataComponentTypes.MAX_STACK_SIZE, StackManager.HARD_LIMIT);
            item.setAmount(StackManager.HARD_LIMIT);
            ItemStack loaded = ItemStack.deserializeBytes(item.serializeAsBytes());
            return loaded.getAmount() == StackManager.HARD_LIMIT && loaded.isSimilar(item);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }
}
