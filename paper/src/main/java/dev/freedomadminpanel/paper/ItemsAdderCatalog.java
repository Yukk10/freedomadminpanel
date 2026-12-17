package dev.freedomadminpanel.paper;

import dev.freedomadminpanel.catalog.CatalogPacket;
import dev.lone.itemsadder.api.CustomStack;
import dev.lone.itemsadder.api.Events.ItemsAdderLoadDataEvent;
import dev.lone.itemsadder.api.ItemsAdder;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Color;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.messaging.PluginMessageListener;

final class ItemsAdderCatalog implements Listener, PluginMessageListener {
    private final FreedomAdminPanelPaper plugin;
    private List<byte[]> parts = List.of();
    private boolean partial;
    private int generation;

    ItemsAdderCatalog(FreedomAdminPanelPaper plugin) {
        this.plugin = plugin;
    }

    void register() {
        var server = plugin.getServer();
        server.getPluginManager().registerEvents(this, plugin);
        server.getMessenger().registerIncomingPluginChannel(plugin, CatalogPacket.CHANNEL, this);
        server.getMessenger().registerOutgoingPluginChannel(plugin, CatalogPacket.CHANNEL);
        if (ItemsAdder.areItemsLoaded()) rebuild();
    }

    @EventHandler
    public void onLoad(ItemsAdderLoadDataEvent event) {
        plugin.getServer().getScheduler().runTask(plugin, this::rebuild);
    }

    // API ItemsAdder читаем на серверном потоке, распределяя работу по тикам.
    private void rebuild() {
        int revision = ++generation;
        parts = List.of();
        partial = false;
        Iterator<String> ids = new ArrayList<>(CustomStack.getNamespacedIdsInRegistry()).iterator();
        CatalogPacket.Builder builder = new CatalogPacket.Builder();
        plugin.getServer().getScheduler().runTaskTimer(plugin, task -> {
            if (revision != generation || !ItemsAdder.areItemsLoaded()) {
                task.cancel();
                return;
            }
            for (int i = 0; i < 50 && ids.hasNext(); i++) {
                String id = ids.next();
                try {
                    CustomStack custom = CustomStack.getInstance(id);
                    if (custom == null) {
                        partial = true;
                        continue;
                    }
                    builder.add(row(id, custom.getItemStack()));
                } catch (CatalogPacket.CatalogFullException e) {
                    partial = true;
                    parts = builder.finish();
                    task.cancel();
                    plugin.getLogger().warning(e.getMessage() + ". Клиенты получат неполный каталог.");
                    return;
                } catch (IOException | RuntimeException e) {
                    partial = true;
                    plugin.getLogger().warning("Пропущен предмет " + id + ": " + e.getMessage());
                }
            }
            if (!ids.hasNext()) {
                parts = builder.finish();
                task.cancel();
            }
        }, 1L, 1L);
    }

    private static CatalogPacket.Row row(String id, ItemStack stack) {
        ItemMeta meta = stack.getItemMeta();
        Component title = meta.hasDisplayName() ? meta.displayName() : meta.itemName();
        String name = title == null ? id : PlainTextComponentSerializer.plainText().serialize(title);
        String model = meta.hasItemModel() ? meta.getItemModel().toString() : "";
        var data = meta.getCustomModelDataComponent();
        return new CatalogPacket.Row(id, name, stack.getType().getKey().toString(), model,
            data.getFloats(), data.getFlags(), data.getStrings(), data.getColors().stream().map(Color::asRGB).toList());
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (message.length != Integer.BYTES) return;
        int request = ByteBuffer.wrap(message).getInt();
        List<byte[]> snapshot = parts;
        if (snapshot.isEmpty() || !ItemsAdder.areItemsLoaded()) {
            player.sendPluginMessage(plugin, channel, CatalogPacket.response(request, 0, 0, new byte[0]));
            return;
        }
        int total = partial ? snapshot.size() | CatalogPacket.PARTIAL : snapshot.size();
        for (int i = 0; i < snapshot.size(); i++) {
            player.sendPluginMessage(plugin, channel, CatalogPacket.response(request, i, total, snapshot.get(i)));
        }
    }
}
