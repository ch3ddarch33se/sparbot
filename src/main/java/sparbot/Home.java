package sparbot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;

/** Where you were and what you had before the match. Also kept on disk, so a crash in the middle costs you nothing. */
final class Home {
    final ItemStack[] items;
    private final CompoundTag tag;

    Home(ServerPlayer p) {
        items = new ItemStack[41];
        for (int i = 0; i < items.length; i++) items[i] = p.getInventory().getItem(i).copy();
        tag = new CompoundTag();
        var ops = p.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        ListTag list = new ListTag();
        for (ItemStack s : items) list.add(ItemStack.OPTIONAL_CODEC.encodeStart(ops, s).getOrThrow());
        tag.put("Items", list);
        tag.putString("Level", p.level().dimension().identifier().toString());
        tag.putDouble("X", p.getX()); tag.putDouble("Y", p.getY()); tag.putDouble("Z", p.getZ());
        tag.putFloat("Yaw", p.getYRot()); tag.putFloat("Pitch", p.getXRot());
        tag.putString("Mode", p.gameMode().getName());
        tag.putFloat("Health", p.getHealth());
        tag.putInt("Food", p.getFoodData().getFoodLevel());
        try { NbtIo.writeCompressed(tag, file(p)); } catch (IOException e) { SparMod.LOG.warn("SparBot could not write its backup of your items", e); }
    }

    private static Path file(ServerPlayer p) { return p.level().getServer().getWorldPath(LevelResource.ROOT).resolve("sparbot-backup.dat"); }

    void restore(ServerPlayer p) {
        restore(p, tag);
        try { Files.deleteIfExists(file(p)); } catch (IOException e) { SparMod.LOG.warn("SparBot could not remove its backup", e); }
    }

    /** After a crash: puts back what the last match took. */
    static void recover(ServerPlayer p) {
        if (!Files.exists(file(p))) return;
        try {
            restore(p, NbtIo.readCompressed(file(p), NbtAccounter.unlimitedHeap()));
            Files.deleteIfExists(file(p));
            SparMod.LOG.info("SparBot put your items back after a match that was cut off");
        } catch (IOException | RuntimeException e) { SparMod.LOG.warn("SparBot could not read its backup of your items", e); }
    }

    private static void restore(ServerPlayer p, CompoundTag tag) {
        var ops = p.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        ListTag list = tag.getListOrEmpty("Items");
        p.getInventory().clearContent();
        for (int i = 0; i < list.size() && i < 41; i++) { Tag t = list.get(i); p.getInventory().setItem(i, ItemStack.OPTIONAL_CODEC.parse(ops, t).getOrThrow()); }
        p.removeAllEffects();
        p.clearFire();
        p.fallDistance = 0;
        p.setGameMode(GameType.byName(tag.getStringOr("Mode", "survival"), GameType.SURVIVAL));
        p.setAbsorptionAmount(0);
        p.setHealth(Math.max(1, tag.getFloatOr("Health", 20)));
        p.getFoodData().setFoodLevel(tag.getIntOr("Food", 20));
        ServerLevel level = p.level().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(tag.getStringOr("Level", "minecraft:overworld"))));
        if (level == null) level = p.level().getServer().overworld();
        p.teleportTo(level, tag.getDoubleOr("X", 0), tag.getDoubleOr("Y", 80), tag.getDoubleOr("Z", 0), Set.of(), tag.getFloatOr("Yaw", 0), tag.getFloatOr("Pitch", 0), true);
        p.inventoryMenu.broadcastChanges();
    }
}
