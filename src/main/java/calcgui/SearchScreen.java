package calcgui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** A small window with a search bar and item pictures. */
class SearchScreen extends Screen {
    record Entry(String id, Item icon) {
        String name() {
            return id.replace('_', ' ');
        }
    }

    private static final int COLS = 9, ROWS = 6;
    private final Screen parent;
    private final List<Entry> entries;
    private final Consumer<String> picked;
    private List<Entry> shown;
    private String query = "";
    private int left, top, scroll;

    SearchScreen(Screen parent, List<Entry> entries, Consumer<String> picked) {
        super(Component.literal("Search"));
        this.parent = parent;
        this.entries = entries;
        this.picked = picked;
        this.shown = entries;
    }

    @Override
    protected void init() {
        left = width / 2 - 89;
        top = height / 2 - 70;
        EditBox field = new EditBox(font, left + 8, top + 8, 162, 16, Component.literal("Search"));
        field.setValue(query);
        field.setResponder(text -> {
            query = text.toLowerCase(Locale.ROOT).trim();
            shown = entries.stream().filter(e -> e.name().contains(query.replace('_', ' '))).toList();
            scroll = 0;
        });
        addRenderableWidget(field);
        setInitialFocus(field);
    }

    private Entry at(double x, double y) {
        if (x < left + 8 || y < top + 28) return null;
        int col = (int) (x - left - 8) / 18, row = (int) (y - top - 28) / 18;
        if (col >= COLS || row >= ROWS) return null;
        int index = (row + scroll) * COLS + col;
        return index < shown.size() ? shown.get(index) : null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        Entry entry = click.button() == InputConstants.MOUSE_BUTTON_LEFT ? at(click.x(), click.y()) : null;
        if (entry == null) return super.mouseClicked(click, doubled);
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK));
        picked.accept(entry.name());
        onClose();
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        int last = Math.max(0, (shown.size() + COLS - 1) / COLS - ROWS);
        scroll = Math.max(0, Math.min(last, scroll - (int) Math.signum(vertical)));
        return true;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor context) {
        super.extractBackground(context);
        CalcScreen.drawWindow(context, left, top, 178, 144);
        context.fill(left + 7, top + 27, left + 7 + COLS * 18 + 1, top + 28 + ROWS * 18, 0xFF8B8B8B);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        super.extractRenderState(context);
        int mouseX = context.mouseX(), mouseY = context.mouseY();
        for (int i = scroll * COLS; i < shown.size() && i < (scroll + ROWS) * COLS; i++) {
            int x = left + 9 + (i % COLS) * 18, y = top + 29 + (i / COLS - scroll) * 18;
            context.item(new ItemStack(shown.get(i).icon()), x, y);
        }
        Entry hovered = at(mouseX, mouseY);
        if (hovered != null) context.setTooltipForNextFrame(font, Component.literal(hovered.name()), mouseX, mouseY);
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
