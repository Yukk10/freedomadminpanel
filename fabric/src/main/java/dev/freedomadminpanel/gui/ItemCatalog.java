package dev.freedomadminpanel.gui;

import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.freedomadminpanel.catalog.CatalogPacket;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.CustomModelDataComponent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.client.resource.language.TranslationStorage;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.resource.ResourceManager;
import net.minecraft.text.Text;
import net.minecraft.text.TextCodecs;
import net.minecraft.util.Identifier;

final class ItemCatalog {
    enum Category {
        ALL("Все"), BLOCKS("Блоки"), ITEMS("Предметы"), EGGS("Яйца"), CUSTOM("Кастомные");

        final String label;

        Category(String label) {
            this.label = label;
        }
    }

    record Entry(String id, String russian, String english, ItemStack icon, Category category, String searchText) {}

    private ItemCatalog() {}

    static List<Entry> load(ResourceManager resources) {
        TranslationStorage en = TranslationStorage.load(resources, List.of("en_us"), false);
        TranslationStorage ru = TranslationStorage.load(resources, List.of("ru_ru"), false);
        List<Entry> entries = new ArrayList<>();
        Set<Identifier> addedItemIds = new HashSet<>();
        for (Item item : Registries.ITEM) {
            Identifier id = Registries.ITEM.getId(item);
            if (!id.getNamespace().equals("minecraft") || item == Items.AIR) continue;

            Category category = Category.ITEMS;
            if (Registries.BLOCK.containsId(id)) {
                category = Category.BLOCKS;
            } else if (id.getPath().endsWith("_spawn_egg")) {
                category = Category.EGGS;
            }
            entries.add(entry(id, item.getTranslationKey(), item, category, ru, en));
            addedItemIds.add(id);
        }

        // Логи могут содержать отдельные ID настенных вариантов, жидкостей и других блоков без предмета.
        for (Block block : Registries.BLOCK) {
            Identifier id = Registries.BLOCK.getId(block);
            if (!id.getNamespace().equals("minecraft") || addedItemIds.contains(id)) continue;
            entries.add(entry(id, block.getTranslationKey(), block.asItem(), Category.BLOCKS, ru, en));
        }
        entries.sort(Comparator.comparing(Entry::russian, String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::id));
        return entries;
    }

    private static Entry entry(Identifier id, String key, Item item, Category category,
                               TranslationStorage ru, TranslationStorage en) {
        String fallback = id.getPath().replace('_', ' ');
        String english = en.get(key, fallback);
        String russian = ru.get(key, english);
        String searchText = normalize(id + " " + russian + " " + english);
        return new Entry(id.toString(), russian, english, item.getDefaultStack(), category, searchText);
    }

    static Entry custom(CatalogPacket.Row row) {
        Identifier material = Identifier.tryParse(row.material());
        ItemStack icon = material == null ? ItemStack.EMPTY : Registries.ITEM.get(material).getDefaultStack();
        if (!icon.isEmpty()) {
            Identifier model = Identifier.tryParse(row.model());
            if (!row.model().isEmpty() && model != null) icon.set(DataComponentTypes.ITEM_MODEL, model);
            if (!row.floats().isEmpty() || !row.flags().isEmpty() || !row.strings().isEmpty() || !row.colors().isEmpty()) {
                icon.set(DataComponentTypes.CUSTOM_MODEL_DATA,
                    new CustomModelDataComponent(row.floats(), row.flags(), row.strings(), row.colors()));
            }
        }
        String name = localizedName(row);
        return new Entry(row.id(), name, "ItemsAdder", icon, Category.CUSTOM, normalize(row.id() + " " + name));
    }

    private static String localizedName(CatalogPacket.Row row) {
        if (row.nameJson().isEmpty()) return row.id();
        try {
            // getString применяет язык клиента и переводы активного ресурспака, включая аргументы.
            return TextCodecs.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(row.nameJson()))
                .result().map(Text::getString).filter(name -> !name.isBlank()).orElse(row.id());
        } catch (JsonParseException e) {
            return row.id();
        }
    }

    static String normalize(String value) {
        return value.strip().toLowerCase(Locale.ROOT).replace('ё', 'е').replace('_', ' ');
    }
}
