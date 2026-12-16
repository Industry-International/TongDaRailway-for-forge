package com.xkmxz.tongdarailway_for_forge.railway;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.xkmxz.tongdarailway_for_forge.railway.planner.RoutePlanner;
import com.xkmxz.tongdarailway_for_forge.util.ModSaveData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import static com.xkmxz.tongdarailway_for_forge.Tongdarailway_for_forge.MODID;

@Mod.EventBusSubscriber(modid = MODID)
public class RailwayBuilder {
    private static final Map<ServerLevel, RailwayBuilder> BUILDERS = new ConcurrentHashMap<>();

    private final Map<RegionPos, CompletableFuture<Void>> regionPlans = new ConcurrentHashMap<>();
    private final LoadingCache<RegionPos, int[][]> heightMaps;
    private final ServerLevel level;
    private final ModSaveData data;

    private RailwayBuilder(ServerLevel level) {
        this.level = level;
        data = ModSaveData.get(level);
        heightMaps = CacheBuilder.newBuilder()
                .maximumWeight(32L * 1024 * 1024)
                .weigher((RegionPos region, int[][] heights) -> heights.length * heights[0].length * Integer.BYTES)
                .build(CacheLoader.from(region -> RoutePlanner.sampleHeights(level, region)));
    }

    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level
                && BuiltinDimensionTypes.OVERWORLD_EFFECTS.equals(level.dimensionType().effectsLocation())) {
            BUILDERS.computeIfAbsent(level, RailwayBuilder::new);
        }
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            BUILDERS.remove(level);
        }
    }

    public static RailwayBuilder getInstance(ServerLevel level) {
        return BUILDERS.get(level);
    }

    public RailwayMap getRailwayMap(RegionPos regionPos) {
        return data.getRailwayMap(regionPos);
    }

    public int[][] getHeightMap(RegionPos regionPos) {
        return heightMaps.getUnchecked(regionPos);
    }

    public void generateRailway(RegionPos regionPos) {
        if (getRailwayMap(regionPos) != null) {
            return;
        }

        CompletableFuture<Void> plan = new CompletableFuture<>();
        CompletableFuture<Void> runningPlan = regionPlans.putIfAbsent(regionPos, plan);
        if (runningPlan != null) {
            runningPlan.join();
            return;
        }

        try {
            // Another caller may have finished between the initial lookup and putIfAbsent.
            if (getRailwayMap(regionPos) == null) {
                RailwayMap railwayMap = new RailwayMap(regionPos);
                railwayMap.startPlanningRoutes(level, this);
                data.putRailwayMap(regionPos, railwayMap);
            }
            plan.complete(null);
        } catch (RuntimeException | Error exception) {
            plan.completeExceptionally(exception);
            throw exception;
        } finally {
            regionPlans.remove(regionPos, plan);
        }
    }
}
