package sparbot;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.*;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EnumCreatureAttribute;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.monster.IMob;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.*;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;

/** What each item is good for in a fight. Goes by what an item does where it can, so items from other mods mostly work too. */
final class Gear {
    private Gear() { }

    enum Use {
        WEAPON("hits with it"), ROD("knocks you back with it"), BOW("shoots it"), HEAL("heals with it"), APPLE("eats it when hurt or before a fight"),
        BLOCK("bridges, climbs and takes cover with it"), BUFF("takes it for the effect"), PEARL("throws it to get to you"), HARM("throws it at you"),
        THROW("throws it at you"), LAVA("pours it under you"), WEB("traps you in it"), TNT("puts it next to you and lights it"), LIGHTER("sets you on fire, lights TNT"),
        WATER("puts out fire and breaks falls"), FOOD("eats it when hungry"), TOOL("digs with it"), MILK("clears bad effects"), LADDER("climbs with it"),
        COVER("takes cover behind it"), POWER("sets off TNT"), CACTUS("puts it next to you"), BED("blows it up where beds explode"), MOB("spawns it on you"),
        CAKE("puts it down and eats it"), BUCKET("scoops its water back up"), ARMOR("wears it"), AMMO("shoots it with a bow"), NONE("has no use in a fight");
        final String text;
        Use(String text) { this.text = text; }
    }

    private static final Map<Integer, Use> KNOWN = new HashMap<Integer, Use>();

    static Use use(ItemStack s, World w) {
        if (s == null || s.getItem() == null) return Use.NONE;
        if (s.getItem() instanceof ItemPotion) return potion(s); // may carry its own effects
        int key = Item.getIdFromItem(s.getItem()) << 16 | s.getMetadata() & 0xFFFF;
        if (s.isItemStackDamageable()) key &= ~0xFFFF; // that is wear, not a kind
        Use u = KNOWN.get(key);
        if (u == null) KNOWN.put(key, u = find(s, w));
        return u;
    }

    private static Use find(ItemStack s, World w) {
        Item i = s.getItem();
        if (i instanceof ItemSword) return Use.WEAPON;
        if (i instanceof ItemTool || i instanceof ItemShears) return Use.TOOL; // an axe can still be the best weapon, see damage
        if (i instanceof ItemArmor) return Use.ARMOR;
        if (i instanceof ItemBow) return Use.BOW;
        if (i == Items.arrow) return Use.AMMO;
        if (i instanceof ItemFishingRod) return Use.ROD;
        if (i instanceof ItemAppleGold) return Use.APPLE;
        if (i instanceof ItemFood) return Use.FOOD;
        if (i instanceof ItemBucketMilk) return Use.MILK;
        if (i instanceof ItemSnowball || i instanceof ItemEgg) return Use.THROW;
        if (i instanceof ItemEnderPearl) return Use.PEARL;
        if (i instanceof ItemFlintAndSteel || i instanceof ItemFireball) return Use.LIGHTER;
        if (i == Items.lava_bucket) return Use.LAVA;
        if (i == Items.water_bucket) return Use.WATER;
        if (i == Items.bucket) return Use.BUCKET;
        if (i instanceof ItemBed) return Use.BED;
        if (i == Items.cake) return Use.CAKE;
        if (i instanceof ItemDoor || i == Items.cauldron) return Use.COVER;
        if (i instanceof ItemMonsterPlacer) {
            Class<?> c = EntityList.getClassFromID(s.getMetadata());
            return c != null && IMob.class.isAssignableFrom(c) ? Use.MOB : Use.NONE;
        }
        if (i instanceof ItemBlock) return block(((ItemBlock) i).getBlock(), w);
        return damage(s) > 0 ? Use.WEAPON : Use.NONE;
    }

    private static Use block(Block b, World w) {
        if (b == Blocks.web) return Use.WEB;
        if (b instanceof BlockTNT) return Use.TNT;
        if (b instanceof BlockCactus) return Use.CACTUS;
        if (b instanceof BlockLadder || b instanceof BlockVine) return Use.LADDER;
        if (b == Blocks.redstone_block || b == Blocks.redstone_torch || b instanceof BlockLever || b instanceof BlockButton) return Use.POWER;
        if (b instanceof BlockTrapDoor) return Use.NONE; // only hangs on walls
        if (b instanceof BlockFence || b instanceof BlockWall || b instanceof BlockPane || b instanceof BlockHopper) return Use.COVER; // odd shapes, no good to stand on
        AxisAlignedBB box;
        try { box = b.getCollisionBoundingBox(w, new BlockPos(0, 250, 0), b.getDefaultState()); }
        catch (RuntimeException e) { return Use.NONE; }
        if (box == null || !b.getMaterial().blocksMovement() || box.maxY - box.minY < 0.5) return Use.NONE;
        b.setBlockBoundsForItemRender();
        boolean full = b.getBlockBoundsMinX() <= 0 && b.getBlockBoundsMinY() <= 0 && b.getBlockBoundsMinZ() <= 0
            && b.getBlockBoundsMaxX() >= 1 && b.getBlockBoundsMaxY() >= 1 && b.getBlockBoundsMaxZ() >= 1;
        return full && !(b instanceof BlockStairs) && !(b instanceof BlockSlab) && !(b instanceof BlockFenceGate) ? Use.BLOCK : Use.COVER;
    }

    static List<PotionEffect> effects(ItemStack s) {
        List<PotionEffect> all = s.getItem() instanceof ItemPotion ? ((ItemPotion) s.getItem()).getEffects(s) : null;
        return all == null ? java.util.Collections.<PotionEffect>emptyList() : all;
    }

    static boolean splash(ItemStack s) { return s.getItem() instanceof ItemPotion && ItemPotion.isSplash(s.getMetadata()); }

    static boolean bad(PotionEffect e) { return e.getPotionID() == Potion.harm.id || Potion.potionTypes[e.getPotionID()].isBadEffect(); }

    private static Use potion(ItemStack s) {
        boolean good = false, bad = false, heals = false;
        for (PotionEffect e : effects(s)) {
            int id = e.getPotionID();
            if (id < 0 || id >= Potion.potionTypes.length || Potion.potionTypes[id] == null) return Use.NONE;
            if (bad(e)) bad = true;
            else if (id == Potion.heal.id || id == Potion.regeneration.id) heals = true;
            else if (id != Potion.nightVision.id && id != Potion.digSpeed.id) good = true; // a bot sees fine at night
        }
        if (bad) return splash(s) && !heals && !good ? Use.HARM : Use.NONE;
        return heals ? Use.HEAL : good ? Use.BUFF : Use.NONE;
    }

    /** What a hit with it adds, enchantments included. */
    static double damage(ItemStack s) {
        if (s == null) return 0;
        double d = 0;
        for (AttributeModifier m : s.getAttributeModifiers().get("generic.attackDamage")) d += m.getAmount();
        d += EnchantmentHelper.getModifierForCreature(s, EnumCreatureAttribute.UNDEFINED);
        return d + 0.5 * EnchantmentHelper.getEnchantmentLevel(net.minecraft.enchantment.Enchantment.fireAspect.effectId, s)
            + 0.3 * EnchantmentHelper.getEnchantmentLevel(net.minecraft.enchantment.Enchantment.knockback.effectId, s);
    }

    static double armor(ItemStack s) {
        if (s == null || !(s.getItem() instanceof ItemArmor)) return 0;
        return 1 + ((ItemArmor) s.getItem()).damageReduceAmount + 0.8 * EnchantmentHelper.getEnchantmentLevel(net.minecraft.enchantment.Enchantment.protection.effectId, s)
            - (s.getItemDamage() > s.getMaxDamage() * 0.9 ? 1 : 0);
    }

    static boolean falls(ItemStack s) { return s.getItem() instanceof ItemBlock && ((ItemBlock) s.getItem()).getBlock() instanceof BlockFalling; }

    /** Can it change the ground in ways that spread or explode? Then the ground is remembered, to be put back after the round. */
    static boolean messy(ItemStack s, World w) {
        if (s == null) return false;
        if (falls(s) || s.getItem() instanceof ItemSkull || s.getItem() instanceof ItemMinecart) return true;
        switch (use(s, w)) {
            case LAVA: case WATER: case BUCKET: case LIGHTER: case TNT: case BED: case MOB: return true;
            default: return false;
        }
    }
}
