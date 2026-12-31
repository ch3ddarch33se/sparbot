package sparbot;

import java.io.File;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fml.common.FMLLog;
import net.minecraftforge.fml.common.Loader;

/** The kit you make yourself. Kept in the config folder, so it is the same in every world. */
final class CustomKit {
    private CustomKit() { }

    static final int SIZE = 40; // hotbar 0 to 8, inventory 9 to 35, boots to helmet 36 to 39
    private static volatile ItemStack[] items = new ItemStack[SIZE]; // replaced as a whole, never changed

    private static File file() { return new File(Loader.instance().getConfigDir(), "sparbot-kit.dat"); }

    static ItemStack[] copy() { return copy(items); }

    private static ItemStack[] copy(ItemStack[] from) {
        ItemStack[] to = new ItemStack[SIZE];
        for (int i = 0; i < SIZE; i++) to[i] = ItemStack.copyItemStack(from[i]);
        return to;
    }

    static ItemStack[] copy(InventoryPlayer inv) {
        ItemStack[] to = new ItemStack[SIZE];
        for (int i = 0; i < SIZE; i++) to[i] = ItemStack.copyItemStack(inv.getStackInSlot(i));
        return to;
    }

    static boolean empty() {
        for (ItemStack s : items) if (s != null) return false;
        return true;
    }

    static void give(IInventory inv) {
        ItemStack[] now = copy();
        for (int i = 0; i < SIZE; i++) inv.setInventorySlotContents(i, now[i]);
    }

    static void save(ItemStack[] kit) {
        items = copy(kit);
        NBTTagList list = new NBTTagList();
        for (int i = 0; i < SIZE; i++) if (kit[i] != null) {
            NBTTagCompound t = new NBTTagCompound();
            kit[i].writeToNBT(t);
            t.setByte("Slot", (byte) i);
            list.appendTag(t);
        }
        NBTTagCompound all = new NBTTagCompound();
        all.setTag("Items", list);
        try { CompressedStreamTools.safeWrite(all, file()); }
        catch (Exception e) { FMLLog.warning("SparBot could not save your kit: %s", e); }
    }

    static void load() {
        try {
            NBTTagCompound all = CompressedStreamTools.read(file());
            if (all == null) return;
            ItemStack[] kit = new ItemStack[SIZE];
            NBTTagList list = all.getTagList("Items", 10);
            for (int i = 0; i < list.tagCount(); i++) {
                int slot = list.getCompoundTagAt(i).getByte("Slot");
                if (slot >= 0 && slot < SIZE) kit[slot] = ItemStack.loadItemStackFromNBT(list.getCompoundTagAt(i)); // null if its mod is gone
            }
            items = kit;
        } catch (Exception e) { FMLLog.warning("SparBot could not read your kit: %s", e); }
    }
}
