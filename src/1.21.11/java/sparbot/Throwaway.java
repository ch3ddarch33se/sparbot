package sparbot;

import java.util.List;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProgressListener;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;
import sparbot.mixin.ServerAccess;

/** A world that is never saved. How one is made differs between game versions, so each has its own copy of this file. */
final class Throwaway extends ServerLevel {
    Throwaway(MinecraftServer server, ServerAccess s, ResourceKey<Level> key, LevelStem stem) {
        super(server, s.sparbot$executor(), s.sparbot$storage(), new DerivedLevelData(server.getWorldData(), (ServerLevelData) server.overworld().getLevelData()),
            key, stem, false, 0, List.of(), false, null);
    }

    @Override public void save(ProgressListener listener, boolean flush, boolean noSave) { }
}
