package sparbot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import sparbot.mixin.ServerAccess;

/** The endless flat world. It is made when first needed, never saved, and gone when you leave the game. */
final class Arena {
    private Arena() { }

    static final ResourceKey<Level> KEY = ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath("sparbot", "arena"));
    static final BlockPos START = new BlockPos(0, 0, 0);

    static ServerLevel get(MinecraftServer server) {
        ServerLevel level = server.getLevel(KEY);
        if (level != null) return level;
        ServerAccess s = (ServerAccess) server;
        wipe(s);
        var biomes = server.registryAccess().lookupOrThrow(Registries.BIOME);
        FlatLevelGeneratorSettings flat = new FlatLevelGeneratorSettings(Optional.empty(), biomes.getOrThrow(Biomes.THE_VOID), List.of())
            .withBiomeAndLayers(List.of(new FlatLayerInfo(1, Blocks.BEDROCK), new FlatLayerInfo(60, Blocks.STONE), new FlatLayerInfo(2, Blocks.DIRT), new FlatLayerInfo(1, Blocks.GRASS_BLOCK)),
                Optional.empty(), biomes.getOrThrow(Biomes.THE_VOID)); // no mobs in this biome
        LevelStem stem = new LevelStem(server.registryAccess().lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD), new FlatLevelSource(flat));
        level = new Throwaway(server, s, KEY, stem);
        s.sparbot$levels().put(KEY, level);
        Ver.loaded(level);
        return level;
    }

    /** Removes what an earlier session may have left on disk. Only this mod's own folder. */
    static void wipe(ServerAccess s) {
        Path dir = s.sparbot$storage().getDimensionPath(KEY);
        if (!dir.endsWith(Path.of("sparbot", "arena")) || !Files.isDirectory(dir)) return;
        try (Stream<Path> all = Files.walk(dir)) {
            for (Path p : all.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        } catch (IOException e) { SparMod.LOG.warn("SparBot could not clear its arena folder", e); }
    }
}
