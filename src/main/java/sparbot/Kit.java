package sparbot;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

enum Kit {
    SWORD("Sword", "diamond armor and a sword"),
    AXE("Axe and shield", "sword, axe, shield, crossbow and bow"),
    SMP("SMP", "netherite, shield, golden apples, pearls and a totem"),
    CRYSTAL("Crystals", "netherite, end crystals, obsidian, totems and pearls"),
    ANCHOR("Anchors", "netherite, respawn anchors, glowstone, totems and pearls"),
    MACE("Mace", "netherite, mace, wind charges, sword, axe and shield"),
    SPEAR("Spear", "netherite, spears, sword and golden apples"),
    ELYTRA("Elytra", "elytra, rockets, mace, spear and wind charges"),
    CART("TNT minecarts", "netherite, rails, TNT minecarts, a Flame bow and totems"),
    POTS("Potions", "netherite, sword, splash healing, strength and speed"),
    UHC("UHC", "sword, axe, bow, shield, lava, water, webs and golden apples"),
    EVERYTHING("Everything", "swords, crystals, anchors, mace, spear and more at once"),
    MINE("My items", "the bot copies whatever you are carrying");

    public final String text, info;
    Kit(String text, String info) { this.text = text; this.info = info; }

    /** What this kit is for. The bot leans towards it, so you get to practise against it. */
    Brain.Move own() {
        return switch (this) {
            case CRYSTAL -> Brain.Move.CRYSTAL;
            case ANCHOR -> Brain.Move.ANCHOR;
            case MACE, ELYTRA -> Brain.Move.SMASH;
            case SPEAR -> Brain.Move.SPEAR;
            case CART -> Brain.Move.BLAST;
            default -> null;
        };
    }

    /** Fills this player's inventory. For MINE, with a copy of what you had. */
    void give(ServerPlayer p, ItemStack[] mine) {
        Inventory inv = p.getInventory();
        inv.clearContent();
        if (this == MINE) for (int i = 0; i < mine.length; i++) inv.setItem(i, mine[i].copy());
        else new Packer(p, inv).pack(this);
        inv.setSelectedSlot(0);
        p.containerMenu.setCarried(ItemStack.EMPTY);
        p.inventoryMenu.broadcastChanges();
    }

    private record Packer(ServerPlayer p, Inventory inv) {
        void pack(Kit kit) {
            ItemStack sword = sword(Items.NETHERITE_SWORD), axe = with(Items.NETHERITE_AXE, Enchantments.SHARPNESS, 5, Enchantments.UNBREAKING, 3);
            switch (kit) {
                case SWORD -> { armor(false, 3); hotbar(with(Items.DIAMOND_SWORD)); }
                case AXE -> {
                    armor(false, 0);
                    hotbar(with(Items.DIAMOND_SWORD), with(Items.DIAMOND_AXE), of(Items.CROSSBOW), of(Items.BOW));
                    inv.setItem(9, of(Items.ARROW, 6));
                    off(of(Items.SHIELD));
                }
                case SMP -> {
                    armor(true, 4);
                    hotbar(sword, axe, of(Items.ENDER_PEARL, 16), of(Items.GOLDEN_APPLE, 32), pot(Items.SPLASH_POTION, Potions.STRONG_STRENGTH), pot(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS), of(Items.COBWEB, 16), of(Items.WATER_BUCKET), of(Items.COOKED_BEEF, 32));
                    rest(of(Items.TOTEM_OF_UNDYING));
                    off(of(Items.SHIELD));
                }
                case CRYSTAL -> {
                    armor(true, 4, true);
                    hotbar(sword, of(Items.END_CRYSTAL, 64), of(Items.OBSIDIAN, 64), of(Items.ENDER_PEARL, 16), of(Items.GOLDEN_APPLE, 64), of(Items.TOTEM_OF_UNDYING), pick());
                    rest(of(Items.END_CRYSTAL, 64), of(Items.END_CRYSTAL, 64), of(Items.OBSIDIAN, 64), of(Items.ENDER_PEARL, 16));
                    totems(8);
                }
                case ANCHOR -> {
                    armor(true, 4, true);
                    hotbar(sword, of(Items.RESPAWN_ANCHOR, 64), of(Items.GLOWSTONE, 64), of(Items.ENDER_PEARL, 16), of(Items.GOLDEN_APPLE, 64), of(Items.TOTEM_OF_UNDYING), of(Items.OBSIDIAN, 64), pick());
                    rest(of(Items.RESPAWN_ANCHOR, 64), of(Items.GLOWSTONE, 64));
                    totems(8);
                }
                case MACE -> {
                    armor(true, 4);
                    hotbar(sword, mace(), of(Items.WIND_CHARGE, 64), axe, of(Items.ENDER_PEARL, 16), of(Items.GOLDEN_APPLE, 32), of(Items.TOTEM_OF_UNDYING), of(Items.WATER_BUCKET));
                    rest(of(Items.WIND_CHARGE, 64), of(Items.TOTEM_OF_UNDYING), of(Items.TOTEM_OF_UNDYING));
                    off(of(Items.SHIELD));
                }
                case SPEAR -> { armor(true, 4); hotbar(spear(), sword, axe, of(Items.GOLDEN_APPLE, 16), of(Items.ENDER_PEARL, 8)); off(of(Items.SHIELD)); }
                case ELYTRA -> {
                    armor(true, 4);
                    ItemStack chest = inv.getItem(38);
                    inv.setItem(38, with(Items.ELYTRA, Enchantments.UNBREAKING, 3));
                    hotbar(sword, mace(), of(Items.FIREWORK_ROCKET, 64), chest, spear(), of(Items.WIND_CHARGE, 64), of(Items.GOLDEN_APPLE, 32), of(Items.WATER_BUCKET));
                    totems(4);
                }
                case CART -> {
                    armor(true, 4, true);
                    hotbar(sword, of(Items.RAIL, 64), of(Items.TNT_MINECART), with(Items.BOW, Enchantments.FLAME, 1, Enchantments.POWER, 5, Enchantments.UNBREAKING, 3), of(Items.ENDER_PEARL, 16), of(Items.GOLDEN_APPLE, 64), of(Items.TOTEM_OF_UNDYING), of(Items.WATER_BUCKET), of(Items.TNT_MINECART));
                    rest(of(Items.ARROW, 64), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT_MINECART));
                    totems(8);
                }
                case POTS -> {
                    armor(true, 4);
                    hotbar(sword, pot(Items.SPLASH_POTION, Potions.STRONG_STRENGTH), pot(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS), of(Items.ENDER_PEARL, 8));
                    for (int i = 4; i < 36; i++) if (i != 8) inv.setItem(i, pot(Items.SPLASH_POTION, i % 9 == 7 ? (i % 2 == 0 ? Potions.STRONG_STRENGTH : Potions.STRONG_SWIFTNESS) : Potions.STRONG_HEALING));
                    inv.setItem(8, of(Items.GOLDEN_CARROT, 64));
                }
                case UHC -> {
                    armor(false, 2);
                    hotbar(with(Items.DIAMOND_SWORD, Enchantments.SHARPNESS, 3), with(Items.DIAMOND_AXE, Enchantments.SHARPNESS, 1), with(Items.BOW, Enchantments.POWER, 1), of(Items.LAVA_BUCKET), of(Items.WATER_BUCKET), of(Items.COBWEB, 8), of(Items.GOLDEN_APPLE, 8), of(Items.COBBLESTONE, 64), of(Items.COOKED_BEEF, 32));
                    inv.setItem(9, of(Items.ARROW, 24));
                    off(of(Items.SHIELD));
                }
                case EVERYTHING -> {
                    armor(true, 4);
                    hotbar(sword, axe, of(Items.END_CRYSTAL, 64), of(Items.OBSIDIAN, 64), of(Items.RESPAWN_ANCHOR, 64), of(Items.GLOWSTONE, 64), mace(), of(Items.WIND_CHARGE, 64), of(Items.GOLDEN_APPLE, 64));
                    rest(spear(), of(Items.ENDER_PEARL, 16), pot(Items.SPLASH_POTION, Potions.STRONG_STRENGTH), pot(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS), of(Items.COBWEB, 16), with(Items.BOW, Enchantments.FLAME, 1), of(Items.ARROW, 32), pick(), of(Items.LAVA_BUCKET), of(Items.SHIELD), of(Items.WATER_BUCKET),
                        of(Items.RAIL, 16), of(Items.TNT_MINECART), of(Items.TNT_MINECART), of(Items.TNT, 16), of(Items.FLINT_AND_STEEL), of(Items.FISHING_ROD), pot(Items.LINGERING_POTION, Potions.STRONG_HARMING), pot(Items.SPLASH_POTION, Potions.STRONG_HARMING));
                    totems(5);
                }
                default -> { }
            }
        }

        private Holder<Enchantment> ench(ResourceKey<Enchantment> key) { return p.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key); }

        private static ItemStack of(Item i) { return new ItemStack(i); }
        private static ItemStack of(Item i, int n) { return new ItemStack(i, n); }
        private static ItemStack pot(Item i, Holder<Potion> what) { return PotionContents.createItemStack(i, what); }

        @SuppressWarnings("unchecked")
        private ItemStack with(Item i, Object... enchants) {
            ItemStack s = new ItemStack(i);
            for (int n = 0; n < enchants.length; n += 2) s.enchant(ench((ResourceKey<Enchantment>) enchants[n]), (Integer) enchants[n + 1]);
            return s;
        }

        private ItemStack sword(Item i) { return with(i, Enchantments.SHARPNESS, 5, Enchantments.SWEEPING_EDGE, 3, Enchantments.UNBREAKING, 3); }
        private ItemStack mace() { return with(Items.MACE, Enchantments.DENSITY, 5, Enchantments.WIND_BURST, 1, Enchantments.UNBREAKING, 3); }
        private ItemStack spear() { return with(Items.NETHERITE_SPEAR, Enchantments.SHARPNESS, 5, Enchantments.LUNGE, 3, Enchantments.UNBREAKING, 3); }
        private ItemStack pick() { return with(Items.NETHERITE_PICKAXE, Enchantments.EFFICIENCY, 5, Enchantments.UNBREAKING, 3); }

        private void armor(boolean netherite, int prot) { armor(netherite, prot, false); }

        private void armor(boolean netherite, int prot, boolean blast) {
            Item[] a = netherite ? new Item[]{Items.NETHERITE_BOOTS, Items.NETHERITE_LEGGINGS, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_HELMET}
                : new Item[]{Items.DIAMOND_BOOTS, Items.DIAMOND_LEGGINGS, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_HELMET};
            for (int i = 0; i < 4; i++) {
                ItemStack s = prot == 0 ? with(a[i]) : with(a[i], netherite && i == 1 && blast ? Enchantments.BLAST_PROTECTION : Enchantments.PROTECTION, prot, Enchantments.UNBREAKING, 3);
                if (i == 0 && netherite) s.enchant(ench(Enchantments.FEATHER_FALLING), 4);
                inv.setItem(36 + i, s);
            }
        }

        private void hotbar(ItemStack... s) { for (int i = 0; i < s.length; i++) inv.setItem(i, s[i]); }
        private void rest(ItemStack... s) { for (int i = 0; i < s.length; i++) inv.setItem(9 + i, s[i]); }
        private void off(ItemStack s) { inv.setItem(Inventory.SLOT_OFFHAND, s); }

        private void totems(int more) {
            off(of(Items.TOTEM_OF_UNDYING));
            for (int i = 35; i >= 9 && more > 0; i--, more--) inv.setItem(i, of(Items.TOTEM_OF_UNDYING));
        }
    }
}
