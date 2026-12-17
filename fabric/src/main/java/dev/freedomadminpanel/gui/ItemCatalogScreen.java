package dev.freedomadminpanel.gui;

import dev.freedomadminpanel.catalog.CatalogPacket;
import dev.freedomadminpanel.net.PanelNet;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Util;

public final class ItemCatalogScreen extends BaseMenuScreen {
    private static final long CATALOG_IDLE_TIMEOUT_MS = 5_000L;
    private static int nextRequest;
    private final int request = ++nextRequest;
    private List<List<ItemCatalog.Entry>> parts;
    private boolean partial;
    private long deadline;
    private String catalogStatus = "Загрузка ItemsAdder…";
    private static final int ROW = 36;
    private List<ItemCatalog.Entry> entries;
    private List<ItemCatalog.Entry> results;
    private ItemCatalog.Category category = ItemCatalog.Category.ALL;
    private String query = "";
    private int page;
    private int rows;
    private FlatButton previous;
    private FlatButton next;
    private long copiedUntil;
    private String copied;

    ItemCatalogScreen(Screen parent) {
        super(Text.literal("Справочник"), parent);
    }

    @Override
    protected void init() {
        if (entries == null) {
            entries = ItemCatalog.load(client.getResourceManager());
            deadline = Util.getMeasuringTimeMs() + CATALOG_IDLE_TIMEOUT_MS;
            PanelNet.requestCatalog(request);
        }
        rows = Math.clamp((height - 16 - 108) / ROW, 1, 10);
        layoutPanel(460, 108 + rows * ROW);
        int x = px + 10;
        int w = pw - 20;
        TextFieldWidget search = new TextFieldWidget(textRenderer, x + 1, py + 26, w - 2, 18, Text.literal("Поиск"));
        search.setMaxLength(128);
        search.setPlaceholder(Text.literal("Название на русском, английском или ID"));
        search.setText(query);
        search.setChangedListener(value -> {
            query = value;
            filter();
        });
        addDrawableChild(search);
        setInitialFocus(search);

        ItemCatalog.Category[] categories = ItemCatalog.Category.values();
        int buttonWidth = (w - 4 * (categories.length - 1)) / categories.length;
        FlatButton[] buttons = new FlatButton[categories.length];
        for (int i = 0; i < categories.length; i++) {
            ItemCatalog.Category option = categories[i];
            buttons[i] = addDrawableChild(new FlatButton(x + i * (buttonWidth + 4), py + 50, buttonWidth, 18,
                Text.literal(option.label), Theme.TEAL, selected -> {
                    category = option;
                    for (FlatButton button : buttons) button.setSelected(button == selected);
                    filter();
                    setFocused(search);
                }).setSelected(option == category));
        }

        int bottom = py + ph - 26;
        previous = addDrawableChild(new FlatButton(x, bottom, 38, 18, Text.literal("←"), accent(), b -> goTo(page - 1)));
        next = addDrawableChild(new FlatButton(x + w - 38, bottom, 38, 18, Text.literal("→"), accent(), b -> goTo(page + 1)));
        int savedPage = page;
        filter();
        goTo(savedPage);
    }

    @Override
    public void tick() {
        if (deadline != 0 && Util.getMeasuringTimeMs() >= deadline) {
            finishLoading("ItemsAdder недоступен на этом сервере");
        }
    }

    private void finishLoading(String status) {
        deadline = 0;
        parts = null;
        catalogStatus = status;
    }

    public void receive(DataInputStream in) throws IOException {
        if (deadline == 0 || in.readInt() != request) return;
        int index = in.readUnsignedShort();
        int header = in.readUnsignedShort();
        int total = header & ~CatalogPacket.PARTIAL;
        if (total == 0) {
            finishLoading("Повтори запрос, открыв справочник снова");
            return;
        }
        if (total > CatalogPacket.MAX_PARTS || index >= total) return;
        if (parts == null) parts = new ArrayList<>(Collections.nCopies(total, null));
        if (parts.size() != total || parts.get(index) != null) return;
        parts.set(index, CatalogPacket.readRows(in).stream().map(ItemCatalog::custom).toList());
        partial |= (header & CatalogPacket.PARTIAL) != 0;
        if (parts.contains(null)) {
            deadline = Util.getMeasuringTimeMs() + CATALOG_IDLE_TIMEOUT_MS;
            return;
        }

        int savedPage = page;
        parts.stream().flatMap(List::stream).sorted(java.util.Comparator.comparing(ItemCatalog.Entry::id))
            .forEach(entries::add);
        finishLoading(partial ? "Список ItemsAdder неполный" : "");
        filter();
        goTo(savedPage);
    }

    private String visibleCatalogStatus() {
        return switch (category) {
            case ALL, CUSTOM -> catalogStatus;
            default -> "";
        };
    }

    private void filter() {
        String term = ItemCatalog.normalize(query);
        results = entries.stream()
            .filter(entry -> category == ItemCatalog.Category.ALL || entry.category() == category)
            .filter(entry -> entry.searchText().contains(term))
            .toList();
        goTo(0);
    }

    private int lastPage() {
        return Math.max(0, (results.size() - 1) / rows);
    }

    private void goTo(int target) {
        page = Math.clamp(target, 0, lastPage());
        previous.active = page > 0;
        next.active = page < lastPage();
        copiedUntil = 0;
    }

    private int rowAt(double x, double y) {
        if (!isInside(x, y, px + 10, py + 74, pw - 20, rows * ROW)) return -1;
        int index = page * rows + (int) (y - py - 74) / ROW;
        return index < results.size() ? index : -1;
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        int index = rowAt(click.x(), click.y());
        if (click.button() == 0 && index >= 0) {
            copied = results.get(index).id();
            client.keyboard.setClipboard(copied);
            copiedUntil = Util.getMeasuringTimeMs() + 1600;
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical != 0 && isInside(x, y, px, py, pw, ph)) {
            goTo(page + (vertical > 0 ? -1 : 1));
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int x = px + 10;
        int w = pw - 20;
        String title = "Справочник · " + results.size();
        ctx.drawTextWithShadow(textRenderer, title, x, py + 10, Theme.TEXT);
        String statusText = visibleCatalogStatus();
        boolean showStatus = !results.isEmpty() && !statusText.isEmpty();
        String hint = results.isEmpty() ? "" : "ЛКМ — копировать ID";
        if (showStatus) hint = statusText;
        hint = Theme.ellipsize(textRenderer, hint, w - textRenderer.getWidth(title) - 8);
        int statusColor = deadline == 0 ? Theme.ORANGE : Theme.MUTED;
        ctx.drawText(textRenderer, hint, x + w - textRenderer.getWidth(hint), py + 10, showStatus ? statusColor : Theme.MUTED, false);
        int hovered = rowAt(mouseX, mouseY);
        int start = page * rows;
        for (int i = start; i < Math.min(start + rows, results.size()); i++) {
            ItemCatalog.Entry entry = results.get(i);
            int y = py + 74 + (i - start) * ROW;
            Theme.roundRect(ctx, x, y, w, ROW - 1, i == hovered ? Theme.ROW_HOVER : Theme.LIST_BG);
            if (entry.icon().isEmpty()) {
                ctx.drawCenteredTextWithShadow(textRenderer, "?", x + 15, y + 13, Theme.MUTED);
            } else {
                ctx.drawItem(entry.icon(), x + 7, y + 9);
            }
            line(ctx, entry.russian(), y + 3, Theme.TEXT);
            line(ctx, entry.english(), y + 14, Theme.MUTED);
            line(ctx, entry.id(), y + 24, Theme.ACCENT);
        }
        if (results.isEmpty()) {
            String empty = statusText.isEmpty() ? "Ничего не найдено" : statusText;
            ctx.drawCenteredTextWithShadow(textRenderer, empty, width / 2, py + 86,
                statusText.isEmpty() ? Theme.MUTED : statusColor);
        }
        boolean feedback = Util.getMeasuringTimeMs() < copiedUntil;
        String status = feedback ? "Скопировано " + copied : "Страница " + (page + 1) + " из " + (lastPage() + 1);
        ctx.drawCenteredTextWithShadow(textRenderer, Theme.ellipsize(textRenderer, status, w - 84),
            width / 2, py + ph - 21, feedback ? Theme.GREEN : Theme.TEXT);
    }

    private void line(DrawContext ctx, String value, int y, int color) {
        ctx.drawText(textRenderer, Theme.ellipsize(textRenderer, value, pw - 56), px + 40, y, color, false);
    }
}
