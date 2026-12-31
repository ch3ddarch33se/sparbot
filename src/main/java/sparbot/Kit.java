package sparbot;

import net.minecraft.enchantment.Enchantment;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.server.S09PacketHeldItemChange;

public enum Kit {
    MIRROR("the bot copies whatever you are holding and wearing"),
    CLASSIC("iron armor, sword, rod and bow"),
    OP("enchanted diamond gear and golden apples"),
    BOW("bows only"),
    POTS("diamond gear and splash healing"),
    BEDWARS("iron sword, wool, golden apples"),
    SUMO("no damage, knock the other one out of the ring"),
    BOXING("no damage, first to 100 hits"),
    COMBO("very short hit delay, long combos"),
    CUSTOM("your own kit");

    public final String info;
    Kit(String info) { this.info = info; }

    public boolean noDamage() { return this == SUMO || this == BOXING; }

    public void give(EntityPlayer p) {
        if (this == MIRROR) return;
        p.inventory.clear();
        switch (this) {
            case CLASSIC:
                armor(p, Items.iron_helmet, Items.iron_chestplate, Items.iron_leggings, Items.iron_boots, 0);
                items(p, new ItemStack(Items.iron_sword), new ItemStack(Items.fishing_rod), new ItemStack(Items.bow));
                p.inventory.setInventorySlotContents(9, new ItemStack(Items.arrow, 5));
                break;
            case OP:
                armor(p, Items.diamond_helmet, Items.diamond_chestplate, Items.diamond_leggings, Items.diamond_boots, 3);
                items(p, sharp(Items.diamond_sword, 3), new ItemStack(Items.fishing_rod), new ItemStack(Items.bow), new ItemStack(Items.golden_apple, 6));
                p.inventory.setInventorySlotContents(9, new ItemStack(Items.arrow, 20));
                break;
            case BOW:
                armor(p, Items.leather_helmet, Items.leather_chestplate, Items.leather_leggings, Items.leather_boots, 0);
                items(p, new ItemStack(Items.bow));
                p.inventory.setInventorySlotContents(9, new ItemStack(Items.arrow, 64));
                break;
            case POTS:
                armor(p, Items.diamond_helmet, Items.diamond_chestplate, Items.diamond_leggings, Items.diamond_boots, 2);
                items(p, sharp(Items.diamond_sword, 2));
                for (int i = 1; i < 36; i++) p.inventory.setInventorySlotContents(i, new ItemStack(Items.potionitem, 1, 16421));
                break;
            case BEDWARS:
                armor(p, Items.leather_helmet, Items.leather_chestplate, Items.chainmail_leggings, Items.chainmail_boots, 0);
                items(p, new ItemStack(Items.iron_sword), new ItemStack(Blocks.wool, 64), new ItemStack(Blocks.wool, 64), new ItemStack(Items.golden_apple, 2));
                break;
            case BOXING:
                items(p, sharp(Items.diamond_sword, 1));
                break;
            case COMBO:
                armor(p, Items.diamond_helmet, Items.diamond_chestplate, Items.diamond_leggings, Items.diamond_boots, 4);
                items(p, sharp(Items.diamond_sword, 1), new ItemStack(Items.golden_apple, 16));
                break;
            case CUSTOM:
                CustomKit.give(p.inventory);
                break;
            default:
        }
        p.inventory.currentItem = 0;
        p.inventoryContainer.detectAndSendChanges();
        if (p instanceof EntityPlayerMP) ((EntityPlayerMP) p).playerNetServerHandler.sendPacket(new S09PacketHeldItemChange(0));
    }

    private static void items(EntityPlayer p, ItemStack... stacks) {
        for (int i = 0; i < stacks.length; i++) p.inventory.setInventorySlotContents(i, stacks[i]);
    }

    private static ItemStack sharp(Item item, int level) {
        ItemStack s = new ItemStack(item);
        s.addEnchantment(Enchantment.sharpness, level);
        return s;
    }

    private static void armor(EntityPlayer p, Item head, Item chest, Item legs, Item feet, int prot) {
        Item[] order = {feet, legs, chest, head};
        for (int i = 0; i < 4; i++) {
            ItemStack s = new ItemStack(order[i]);
            if (prot > 0) s.addEnchantment(Enchantment.protection, prot);
            p.inventory.armorInventory[i] = s;
        }
    }
}
