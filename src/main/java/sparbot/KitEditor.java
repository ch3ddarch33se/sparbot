package sparbot;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** Every item on the left, your kit on the right. */
class KitEditor extends GuiScreen {
    static final int COLS = 8, ROWS = 9;
    private final ItemStack[] kit = CustomKit.copy();
    private final List<ItemStack> all = new ArrayList<ItemStack>(), shown = new ArrayList<ItemStack>();
    private GuiTextField search;
    private int left, top, right, scroll;
    private ItemStack held;

    @Override public void initGui() {
        Keyboard.enableRepeatEvents(true);
        left = width / 2 - 158;
        right = left + COLS * 18 + 10;
        top = Math.max(18, height / 2 - 100);
        if (all.isEmpty()) {
            for (Object o : Item.itemRegistry) {
                Item i = (Item) o;
                if (i != null && i.getCreativeTab() != null && i != Items.enchanted_book) i.getSubItems(i, null, all);
            }
            for (Enchantment e : Enchantment.enchantmentsBookList) if (e != null && e.type != null) Items.enchanted_book.getAll(e, all);
        }
        String text = search == null ? "" : search.getText();
        search = new GuiTextField(0, fontRendererObj, left + 1, top + 1, COLS * 18 - 2, 14);
        search.setFocused(true);
        search.setCanLoseFocus(false); // you can always just type
        search.setText(text);
        filter();
        buttonList.clear();
        buttonList.add(new GuiButton(1, right, top + 118, 107, 20, "Copy my inventory"));
        buttonList.add(new GuiButton(2, right + 111, top + 118, 51, 20, "Clear"));
        buttonList.add(new GuiButton(3, right, top + 162, 162, 20, "Done"));
    }

    private void filter() {
        shown.clear();
        String want = search.getText().toLowerCase().trim();
        for (ItemStack s : all) {
            if (want.isEmpty()) { shown.add(s); continue; }
            try {
                for (String line : s.getTooltip(mc.thePlayer, false)) if (line.toLowerCase().contains(want)) { shown.add(s); break; }
            } catch (RuntimeException e) { /* another mod's item that cannot describe itself */ }
        }
        scroll = 0;
    }

    // ---- where things are ----

    private int slotX(int i) { return i >= 36 ? right + (39 - i) * 18 : right + i % 9 * 18; }
    private int slotY(int i) { return i >= 36 ? top + 10 : i < 9 ? top + 96 : top + 36 + (i / 9 - 1) * 18; }
    private static boolean in(int x, int y, int sx, int sy) { return x >= sx && y >= sy && x < sx + 18 && y < sy + 18; }

    private int slotAt(int x, int y) {
        for (int i = 0; i < CustomKit.SIZE; i++) if (in(x, y, slotX(i), slotY(i))) return i;
        return -1;
    }

    private boolean overItems(int x, int y) { return x >= left && x < left + COLS * 18 && y >= top + 18 && y < top + 18 + ROWS * 18; }

    private ItemStack itemAt(int x, int y) {
        if (!overItems(x, y)) return null;
        int n = (scroll + (y - top - 18) / 18) * COLS + (x - left) / 18;
        return n < shown.size() ? shown.get(n) : null;
    }

    // ---- clicks ----

    boolean shift() { return isShiftKeyDown(); }

    private boolean fits(int slot, ItemStack s) { return slot < 36 || s == null || s.getItem().isValidArmor(s, 39 - slot, mc.thePlayer); }

    private static ItemStack stack(ItemStack of, int size) {
        ItemStack s = of.copy();
        s.stackSize = Math.min(size, s.getMaxStackSize());
        return s;
    }

    @Override protected void mouseClicked(int x, int y, int button) throws IOException {
        super.mouseClicked(x, y, button);
        search.mouseClicked(x, y, button);
        if (button > 1) return;
        int slot = slotAt(x, y);
        if (slot >= 0) { clickSlot(slot, button == 1); return; }
        ItemStack picked = itemAt(x, y);
        if (picked != null && shift()) add(stack(picked, button == 1 ? 1 : 64));
        else if (held != null) { if (overItems(x, y)) held = null; } // putting it back
        else if (picked != null) held = stack(picked, button == 1 ? 1 : 64);
    }

    /** Armor goes on, everything else in the first free slot. */
    private void add(ItemStack s) {
        for (int i = 36; i < 40; i++) if (kit[i] == null && fits(i, s)) { kit[i] = stack(s, 1); return; }
        for (int i = 0; i < 36; i++) if (kit[i] == null) { kit[i] = s; return; }
    }

    private void clickSlot(int slot, boolean one) {
        ItemStack here = kit[slot];
        if (held == null) {
            if (here != null && one && here.stackSize > 1) { // take half
                held = stack(here, (here.stackSize + 1) / 2);
                here.stackSize -= held.stackSize;
            } else {
                held = shift() ? null : here; // shift throws it away
                kit[slot] = null;
            }
            return;
        }
        if (here != null && held.getItem() == Items.enchanted_book && enchant(here, held)) return; // keeps the book in hand for the next item
        if (!fits(slot, held)) return;
        if (here != null && here.isItemEqual(held) && ItemStack.areItemStackTagsEqual(here, held) && here.isStackable()) {
            int n = Math.min(one ? 1 : held.stackSize, here.getMaxStackSize() - here.stackSize);
            here.stackSize += n;
            held.stackSize -= n;
        } else if (here == null) {
            kit[slot] = stack(held, one || slot >= 36 ? 1 : held.stackSize);
            held.stackSize -= kit[slot].stackSize;
        } else if (slot < 36 || held.stackSize == 1) {
            kit[slot] = held;
            held = here;
        }
        if (held != null && held.stackSize <= 0) held = null;
    }

    private static boolean enchant(ItemStack s, ItemStack book) {
        Map<Integer, Integer> now = EnchantmentHelper.getEnchantments(s);
        boolean any = false;
        for (Map.Entry<Integer, Integer> e : EnchantmentHelper.getEnchantments(book).entrySet()) {
            Enchantment add = Enchantment.getEnchantmentById(e.getKey());
            if (add == null || !add.canApply(s)) continue;
            for (Integer id : new ArrayList<Integer>(now.keySet())) { // sharpness replaces smite, as they cannot go together
                Enchantment old = Enchantment.getEnchantmentById(id);
                if (id != add.effectId && old != null && !(old.canApplyTogether(add) && add.canApplyTogether(old))) now.remove(id);
            }
            now.put(add.effectId, e.getValue());
            any = true;
        }
        if (any && s.getItem() != Items.enchanted_book) EnchantmentHelper.setEnchantments(now, s);
        return any && s.getItem() != Items.enchanted_book;
    }

    @Override public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int d = Integer.signum(Mouse.getEventDWheel());
        if (d != 0) wheel(Mouse.getEventX() * width / mc.displayWidth, height - Mouse.getEventY() * height / mc.displayHeight - 1, d);
    }

    void wheel(int x, int y, int d) {
        int slot = slotAt(x, y);
        if (slot >= 0 && kit[slot] != null) kit[slot].stackSize = Math.max(1, Math.min(slot >= 36 ? 1 : kit[slot].getMaxStackSize(), kit[slot].stackSize + d));
        else if (overItems(x, y)) scroll = Math.max(0, Math.min((shown.size() + COLS - 1) / COLS - ROWS, scroll - d));
    }

    @Override protected void keyTyped(char c, int key) throws IOException {
        if (key == Keyboard.KEY_ESCAPE) mc.displayGuiScreen(new Menu());
        else if (search.textboxKeyTyped(c, key)) filter();
    }

    @Override protected void actionPerformed(GuiButton b) {
        if (b.id == 3) { mc.displayGuiScreen(new Menu()); return; }
        ItemStack[] from = b.id == 1 ? CustomKit.copy(mc.thePlayer.inventory) : new ItemStack[CustomKit.SIZE];
        System.arraycopy(from, 0, kit, 0, CustomKit.SIZE);
        held = null;
    }

    @Override public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        CustomKit.save(kit);
    }

    // ---- drawing ----

    private void slot(int x, int y, ItemStack s, int mx, int my) {
        drawRect(x, y, x + 17, y + 17, in(mx, my, x, y) ? 0xC0808080 : 0xC0303030);
        if (s != null) item(s, x + 1, y + 1);
    }

    private void item(ItemStack s, int x, int y) {
        RenderHelper.enableGUIStandardItemLighting();
        GlStateManager.enableRescaleNormal();
        GlStateManager.enableDepth();
        itemRender.renderItemAndEffectIntoGUI(s, x, y);
        itemRender.renderItemOverlays(fontRendererObj, s, x, y);
        RenderHelper.disableStandardItemLighting();
        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
    }

    @Override public void drawScreen(int mx, int my, float partial) {
        drawDefaultBackground();
        GlStateManager.disableDepth();
        drawCenteredString(fontRendererObj, "Custom kit", width / 2, top - 13, 0xFFFFFF);
        search.drawTextBox();
        if (search.getText().isEmpty()) drawString(fontRendererObj, "Search, like sharpness", left + 5, top + 4, 0x707070);
        for (int i = 0; i < COLS * ROWS; i++) {
            int n = scroll * COLS + i;
            slot(left + i % COLS * 18, top + 18 + i / COLS * 18, n < shown.size() ? shown.get(n) : null, mx, my);
        }
        int rows = (shown.size() + COLS - 1) / COLS;
        if (rows > ROWS) {
            int tall = ROWS * 18, bar = Math.max(8, tall * ROWS / rows), y = top + 18 + (tall - bar) * scroll / (rows - ROWS);
            drawRect(right - 8, y, right - 5, y + bar, 0xFFA0A0A0);
        }
        drawString(fontRendererObj, "Armor", right, top, 0xA0A0A0);
        drawString(fontRendererObj, "Inventory", right + 80, top + 26, 0xA0A0A0);
        for (int i = 0; i < CustomKit.SIZE; i++) slot(slotX(i), slotY(i), kit[i], mx, my);
        drawString(fontRendererObj, "Shift-click adds or removes", right, top + 141, 0xA0A0A0);
        drawString(fontRendererObj, "Click items with a book to enchant", right - 6, top + 151, 0xA0A0A0);
        super.drawScreen(mx, my, partial);
        if (held != null) {
            GlStateManager.pushMatrix();
            GlStateManager.translate(0, 0, 200);
            item(held, mx - 8, my - 8);
            GlStateManager.popMatrix();
        } else {
            int slot = slotAt(mx, my);
            ItemStack s = slot >= 0 ? kit[slot] : itemAt(mx, my);
            if (s != null) renderToolTip(s, mx, my);
        }
        GlStateManager.enableDepth();
    }

    @Override public boolean doesGuiPauseGame() { return false; }
}
