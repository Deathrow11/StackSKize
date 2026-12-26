package io.github.stackskize;

import com.mojang.serialization.MapEncoder;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.papermc.paper.datacomponent.DataComponentTypes;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.function.Function;

/**
 * Hides limits above 99 from the client. Before sending a click, the client hashes the data of the items
 * involved, and that fails for a max_stack_size above 99, so the click never reaches the server. The
 * client is told 99 instead. It then predicts some clicks wrongly, and the server corrects them.
 */
final class ClientLimit {

    private static final String HANDLER = "stackskize";
    private static final String CREATIVE_PACKET = "net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket";

    private ClientLimit() {}

    static void patchNetwork() throws ReflectiveOperationException {
        patchItems();
        patchChat();
    }

    /** Caps max_stack_size wherever an item is written to a packet. */
    private static void patchItems() throws ReflectiveOperationException {
        Object type = Class.forName("net.minecraft.core.component.DataComponents").getField("MAX_STACK_SIZE").get(null);
        Field field = type.getClass().getDeclaredField("streamCodec");
        field.setAccessible(true);
        Object vanilla = field.get(type);
        InvocationHandler capped = (proxy, method, args) -> {
            if (method.isDefault())
                return InvocationHandler.invokeDefault(proxy, method, args);
            if (method.getName().equals("encode") && args[1] instanceof Integer max)
                args[1] = Math.min(max, CodecPatcher.VANILLA_LIMIT);
            return method.invoke(vanilla, args);
        };
        Class<?> streamCodec = Class.forName("net.minecraft.network.codec.StreamCodec");
        field.set(type, Proxy.newProxyInstance(streamCodec.getClassLoader(), new Class<?>[]{streamCodec}, capped));
    }

    /**
     * Items shown when hovering over chat text are written differently, and a client that gets one with a
     * count or limit above 99 disconnects.
     */
    @SuppressWarnings("unchecked")
    private static void patchChat() throws ReflectiveOperationException {
        Class<?> showItem = Class.forName("net.minecraft.network.chat.HoverEvent$ShowItem");
        Method itemOf = showItem.getMethod("item");
        Class<?> hoverItem = itemOf.getReturnType(); // ItemStack, or ItemStackTemplate since 26.1
        Method toBukkit = converter(hoverItem, "asBukkitCopy");
        Method toNms = converter(ItemStack.class, hoverItem.getSimpleName().equals("ItemStack") ? "asNMSCopy" : "asTemplate");
        Constructor<?> create = showItem.getConstructor(hoverItem);
        Function<Object, Object> capped = hover -> {
            try {
                ItemStack item = (ItemStack) toBukkit.invoke(null, itemOf.invoke(hover));
                if (item.getAmount() <= CodecPatcher.VANILLA_LIMIT && item.getMaxStackSize() <= CodecPatcher.VANILLA_LIMIT)
                    return hover;
                item.setAmount(Math.min(item.getAmount(), CodecPatcher.VANILLA_LIMIT));
                if (item.getMaxStackSize() > CodecPatcher.VANILLA_LIMIT)
                    item.setData(DataComponentTypes.MAX_STACK_SIZE, CodecPatcher.VANILLA_LIMIT);
                return create.newInstance(toNms.invoke(null, item));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        };

        // Paper's own chat codec wraps this object, so change it in place instead of replacing it.
        Object codec = showItem.getField("CODEC").get(null);
        for (Field field : codec.getClass().getDeclaredFields()) {
            if (field.getType() != MapEncoder.class)
                continue;
            field.setAccessible(true);
            field.set(codec, ((MapEncoder<Object>) field.get(codec)).comap(capped));
            return;
        }
        throw new NoSuchFieldException("encoder of the chat item codec");
    }

    /**
     * In creative mode the client sends whole items, which now carry the capped limit. The server would
     * reject the bigger stacks, so give them their real limit back first.
     */
    static void watchCreative(Player player, StackManager manager) throws ReflectiveOperationException {
        Channel channel = channel(player);
        Method itemOf = Class.forName(CREATIVE_PACKET).getMethod("itemStack");
        Method mirror = converter(itemOf.getReturnType(), "asBukkitMirror", "asCraftMirror"); // renamed in 26.3
        unwatch(channel);
        channel.pipeline().addBefore("packet_handler", HANDLER, new ChannelInboundHandlerAdapter() {
            @Override
            public void channelRead(ChannelHandlerContext context, Object packet) throws Exception {
                if (itemOf.getDeclaringClass().isInstance(packet))
                    manager.reapply(player, (ItemStack) mirror.invoke(null, itemOf.invoke(packet)));
                super.channelRead(context, packet);
            }
        });
    }

    /** Finds the server's method for converting this kind of item. Its name and parameter vary by version. */
    private static Method converter(Class<?> from, String... names) throws ReflectiveOperationException {
        Class<?> craftItem = Class.forName("org.bukkit.craftbukkit.inventory.CraftItemStack");
        for (String name : names) {
            for (Method method : craftItem.getMethods()) {
                if (method.getName().equals(name) && Modifier.isStatic(method.getModifiers())
                        && method.getParameterCount() == 1 && method.getParameterTypes()[0].isAssignableFrom(from))
                    return method;
            }
        }
        throw new NoSuchMethodException(String.join("/", names) + " for " + from.getName());
    }

    static void unwatch(Player player)throws ReflectiveOperationException {
        unwatch(channel(player));
    }

    private static void unwatch(Channel channel) {
        if (channel.pipeline().get(HANDLER) != null)
            channel.pipeline().remove(HANDLER);
    }

    private static Channel channel(Player player) throws ReflectiveOperationException {
        Object handle = player.getClass().getMethod("getHandle").invoke(player);
        Object listener = handle.getClass().getField("connection").get(handle);
        Object connection = listener.getClass().getField("connection").get(listener);
        return (Channel) connection.getClass().getField("channel").get(connection);
    }
}