package com.xkmxz.tongdarailway_for_forge.railway.planner;

import com.xkmxz.tongdarailway_for_forge.railway.RegionPos;
import com.xkmxz.tongdarailway_for_forge.structure.StationManager;
import com.xkmxz.tongdarailway_for_forge.structure.StationStructure;
import com.xkmxz.tongdarailway_for_forge.util.MyMth;
import com.xkmxz.tongdarailway_for_forge.util.MyRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.phys.Vec3;

import java.util.*;

import static com.xkmxz.tongdarailway_for_forge.Config.chunkGroupSize;
import static com.xkmxz.tongdarailway_for_forge.Config.heightMaxIncrement;

public class StationPlanner {
    private final RegionPos regionPos;

    public StationPlanner(RegionPos regionPos) {
        this.regionPos = regionPos;
    }

    private static final int MAX_OCEAN_RETRY = 10;

    // 生成车站位置
    public static List<StationGenInfo> generateStation(RegionPos regionPos, ServerLevel level, long seed) {
        ChunkGenerator gen = level.getChunkSource().getGenerator();
        RandomState cfg = level.getChunkSource().randomState();
        BiomeManager biomeManager = level.getBiomeManager().withDifferentSource(level::getUncachedNoiseBiome);

        long regionSeed = seed + regionPos.hashCode();
        List<StationGenInfo> result = new ArrayList<>();

        int x, z, y;
        Holder<Biome> biome;

        for (int attempt = 0; attempt <= MAX_OCEAN_RETRY; attempt++) {
            int[] pos = MyRandom.generatePoints(regionSeed + attempt * 1000, chunkGroupSize);
            ChunkPos chunkPos = new ChunkPos(MyMth.chunkPosXFromRegionPos(regionPos, pos[0]), MyMth.chunkPosZFromRegionPos(regionPos, pos[1]));
            x = chunkPos.getBlockX(0);
            z = chunkPos.getBlockZ(0);
            y = gen.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE, level, cfg);

            biome = biomeManager.getBiome(new BlockPos(x, y, z));
            if (!biome.is(BiomeTags.IS_OCEAN)) {
                int h = Math.max(y, level.getSeaLevel());
                h = Math.min(h, level.getSeaLevel() + heightMaxIncrement);

                StationStructure station;
                int placeH;
                if (h < y - 10) {
                    station = StationManager.getRandomUnderGroundStation(regionSeed);
                    placeH = h;
                } else {
                    station = StationManager.getRandomNormalStation(regionSeed);
                    placeH = h - 10;
                }
                if (station != null) {
                    result.add(new StationGenInfo(station, new BlockPos(x, placeH, z)));
                    return result;
                }
            }
        }
        return result;
    }

    // Route connection generation
    public List<ConnectionGenInfo> generateConnections(ServerLevel level, long seed, List<StationGenInfo> thisStations) {
        List<ConnectionGenInfo> result = new ArrayList<>();

        // Skip if current region has no station (ocean biome)
        if (thisStations.isEmpty()) {
            return result;
        }

        RegionPos northRegion = new RegionPos(regionPos.x(), regionPos.z() - 1);
        RegionPos southRegion = new RegionPos(regionPos.x(), regionPos.z() + 1);
        RegionPos eastRegion = new RegionPos(regionPos.x() + 1, regionPos.z());
        RegionPos westRegion = new RegionPos(regionPos.x() - 1, regionPos.z());
        List<StationGenInfo> north = generateStation(northRegion, level, seed);
        List<StationGenInfo> south = generateStation(southRegion, level, seed);
        List<StationGenInfo> east = generateStation(eastRegion, level, seed);
        List<StationGenInfo> west = generateStation(westRegion, level, seed);

        var thisAssignedExits = assignExits(getExitsPos(thisStations));

        if (!east.isEmpty()) {
            var eastAssignedExits = assignExits(getExitsPos(east));
            result.add(ConnectionGenInfo.getConnectionInfo(regionPos, eastRegion, thisAssignedExits.get(3), eastAssignedExits.get(2), new Vec3(1, 0, 0)));
        }
        if (!west.isEmpty()) {
            var westAssignedExits = assignExits(getExitsPos(west));
            result.add(ConnectionGenInfo.getConnectionInfo(westRegion, regionPos, westAssignedExits.get(3), thisAssignedExits.get(2), new Vec3(1, 0, 0)));
        }
        if (!north.isEmpty()) {
            var northAssignedExits = assignExits(getExitsPos(north));
            result.add(ConnectionGenInfo.getConnectionInfo(northRegion, regionPos, northAssignedExits.get(1), thisAssignedExits.get(0), new Vec3(0, 0, 1)));
        }
        if (!south.isEmpty()) {
            var southAssignedExits = assignExits(getExitsPos(south));
            result.add(ConnectionGenInfo.getConnectionInfo(regionPos, southRegion, thisAssignedExits.get(1), southAssignedExits.get(0), new Vec3(0, 0, 1)));
        }

        return result;
    }

    // 获取所有出口
    private List<StationStructure.Exit> getExitsPos(List<StationGenInfo> stations) {
        List<StationStructure.Exit> exits = new ArrayList<>();
        for (StationGenInfo station : stations) {
            BlockPos placePos = station.placePos;
            for (StationStructure.Exit exit : station.stationStructure().getExits()) {
                BlockPos offset = exit.exitPos();
                exits.add(new StationStructure.Exit(placePos.offset(offset), exit.dir()));
            }
        }
        return exits;
    }

    // 分配东南西北出口
    private List<StationStructure.Exit> assignExits(List<StationStructure.Exit> exits) {
        if (exits.size() < 4) return exits;

        List<StationStructure.Exit> copy = new ArrayList<>(exits);
        List<StationStructure.Exit> result = new ArrayList<>();

        copy.sort(Comparator.comparingDouble(e -> {
            int z = e.exitPos().getZ();
            Random random = new Random(75_1049 + z);
            double off = random.nextDouble() * 2 - 1;
            return z + off;
        }));
        result.add(copy.remove(0));
        result.add(copy.remove(copy.size() - 1));

        copy.sort(Comparator.comparingDouble(e -> {
            int x = e.exitPos().getX();
            Random random = new Random(75_1052 + x);
            double off = random.nextDouble() * 2 - 1;
            return x + off;
        }));
        result.add(copy.remove(0));
        result.add(copy.remove(copy.size() - 1));

        Set<StationStructure.Exit> addedExits = new HashSet<>(result);
        for (StationStructure.Exit exit : exits) {
            if (!addedExits.contains(exit)) result.add(exit);
        }
        return result;
    }

    // Station generation info (world coordinate system)
    public record StationGenInfo(
            int id,
            StationStructure.StationType type,
            BlockPos placePos
    ) {
        public StationGenInfo(StationStructure station, BlockPos placePos) {
            this(station.getId(), station.getType(), placePos);
        }

        // Keep the saved ID even when a data pack supplying the template is missing.
        public StationStructure stationStructure() {
            return switch (type) {
                case NORMAL -> StationManager.normalStation.get(id);
                case UNDER_GROUND -> StationManager.undergroundStation.get(id);
            };
        }

        public CompoundTag toNBT() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("id", id);
            tag.putString("type", type.name());
            tag.putInt("x", placePos.getX());
            tag.putInt("y", placePos.getY());
            tag.putInt("z", placePos.getZ());
            return tag;
        }

        public static StationGenInfo fromNBT(CompoundTag tag) {
            int id = tag.getInt("id");
            int x = tag.getInt("x");
            int y = tag.getInt("y");
            int z = tag.getInt("z");
            StationStructure.StationType type = StationStructure.StationType.valueOf(tag.getString("type"));
            return new StationGenInfo(id, type, new BlockPos(x, y, z));
        }
    }

    /**
     * Route connection info (world coordinate system)
     */
    public record ConnectionGenInfo(
            RegionPos startRegion,
            RegionPos endRegion,
            Vec3 start,
            Vec3 startDir,
            Vec3 end,
            Vec3 endDir,
            Vec3 startApproach,
            Vec3 endApproach,
            Vec3 exitDir
    ) {
        public static ConnectionGenInfo getConnectionInfo(RegionPos startRegion, RegionPos endRegion,
                                                           StationStructure.Exit from, StationStructure.Exit to, Vec3 exitDir) {
            Vec3 start = Vec3.atLowerCornerOf(from.exitPos());
            Vec3 end = Vec3.atLowerCornerOf(to.exitPos());
            // Leave at least half the span for the path, even with two straight station approaches.
            int reach = Math.min(30, (int) end.subtract(start).dot(exitDir) / 8);
            return new ConnectionGenInfo(startRegion, endRegion, start, from.dir(), end, to.dir(),
                    approach(startRegion, start, from.dir(), exitDir, reach),
                    approach(endRegion, end, to.dir(), exitDir.reverse(), reach), exitDir);
        }

        private static Vec3 approach(RegionPos region, Vec3 pos, Vec3 dir, Vec3 forward, int reach) {
            Vec3 point = pos.add(dir.add(forward).scale(reach));
            // Lateral station exits must stay inside the two regions used for pathfinding.
            int size = chunkGroupSize * 16;
            if (forward.x == 0) {
                int minX = region.x() * size;
                return new Vec3(Mth.clamp(point.x, minX, minX + size - 1), point.y, point.z);
            }
            int minZ = region.z() * size;
            return new Vec3(point.x, point.y, Mth.clamp(point.z, minZ, minZ + size - 1));
        }

        public Vec3 connectStart() {
            return startApproach.add(exitDir.scale(10));
        }

        public Vec3 connectEnd() {
            return endApproach.subtract(exitDir.scale(10));
        }
    }
}