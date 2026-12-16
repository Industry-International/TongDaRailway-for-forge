package com.xkmxz.tongdarailway_for_forge.railway;

import com.xkmxz.tongdarailway_for_forge.Config;
import com.xkmxz.tongdarailway_for_forge.Tongdarailway_for_forge;
import com.xkmxz.tongdarailway_for_forge.railway.planner.RoutePlanner;
import com.xkmxz.tongdarailway_for_forge.railway.planner.StationPlanner;
import com.xkmxz.tongdarailway_for_forge.structure.TrackPutInfo;
import com.xkmxz.tongdarailway_for_forge.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;


public class RailwayMap {
    public static final int samplingNum = 2; // Sampling number per chunk

    public final RegionPos regionPos;

    // Per-region data
    // Routes
    public final Map<ChunkPos, Set<CurveRoute.CompositeCurve>> routeMap = new ConcurrentHashMap<>();
    // Stations
    public final List<StationPlanner.StationGenInfo> stations = new ArrayList<>();
    // Tracks
    public final Map<ChunkPos, List<TrackPutInfo>> trackMap = new ConcurrentHashMap<>();

    public RailwayMap(RegionPos regionPos) {
        this.regionPos = regionPos;
    }

    // Plan railway routes method
    public void startPlanningRoutes(ServerLevel level, RailwayBuilder builder) {
        StationPlanner stationPlanner = new StationPlanner(regionPos);
        stations.addAll(StationPlanner.generateStation(regionPos, level, level.getSeed()));
        var connections = stationPlanner.generateConnections(level, level.getSeed(), stations);
        int waterHeight = level.getSeaLevel() + 2;
        for (StationPlanner.ConnectionGenInfo connection : connections) {
            RegionPos neighbor = regionPos.equals(connection.startRegion()) ? connection.endRegion() : connection.startRegion();
            if (reuseSavedConnection(builder.getRailwayMap(neighbor), connection)) {
                continue;
            }
            // Both ends use the same origin, bounds and direction for this connection.
            RoutePlanner routePlanner = new RoutePlanner(connection.startRegion());
            int[][] costMap = routePlanner.getConnectionHeights(builder, connection.endRegion());
            int[] picStart = routePlanner.worldToGrid(connection.connectStart());
            int[] picEnd = routePlanner.worldToGrid(connection.connectEnd());
            AStarPathfinder.AdditionalCostFunction corridor = corridorCost(picStart, picEnd);
            List<int[]> way = AStarPathfinder.findPath(costMap, picStart, picEnd,
                    (x, z) -> corridor.cost(x, z) + (costMap[x][z] < waterHeight ? 100 : 0));
            if (way.isEmpty()) {
                Tongdarailway_for_forge.LOGGER.warn("No railway path between {} and {}", connection.start(), connection.end());
                continue;
            }
            var route = routePlanner.getWay(way, costMap, connection, level);
            putChunk(route);
        }
    }

    // Older maps stored the entire connection's tracks, including the part in this region.
    private boolean reuseSavedConnection(RailwayMap neighbor, StationPlanner.ConnectionGenInfo connection) {
        if (neighbor == null) return false;
        Vec3 exit = neighbor.regionPos.equals(connection.startRegion()) ? connection.start() : connection.end();
        ChunkPos exitChunk = new ChunkPos(BlockPos.containing(exit));
        for (var curve : neighbor.routeMap.getOrDefault(exitChunk, Set.of())) {
            var segments = curve.getSegments();
            if (segments.isEmpty()
                    || segments.get(0).evaluate(0).distanceToSqr(new CurveRoute.Point3D(connection.start())) > 0
                    || segments.get(segments.size() - 1).evaluate(1).distanceToSqr(new CurveRoute.Point3D(connection.end())) > 0) {
                continue;
            }
            List<TrackPutInfo> tracks = new ArrayList<>();
            neighbor.trackMap.forEach((chunk, entries) -> {
                if (regionPos.equals(MyMth.regionPosFromChunkPos(chunk))) {
                    tracks.addAll(entries);
                }
            });
            if (!tracks.isEmpty()) {
                putChunk(new RoutePlanner.ResultWay(curve, tracks));
                return true;
            }
        }
        return false;
    }

    /**
     * Put route to chunks
     * @param route route
     */
    private void putChunk(RoutePlanner.ResultWay route) {
        for (CurveRoute.CurveSegment segment : route.way().getSegments()) {
            for (CurveRoute.Point3D p : segment.rasterize(16)) {
                for (int i = -1; i < 2; i++) {
                    for (int j = -1; j < 2; j++) {
                        int cx = (int) Math.floor(p.x) + i;
                        int cz = (int) Math.floor(p.z) + j;
                        if (cx >= regionPos.x() * Config.chunkGroupSize && cx < (regionPos.x() + 1) * Config.chunkGroupSize && cz >= regionPos.z() * Config.chunkGroupSize && cz < (regionPos.z() + 1) * Config.chunkGroupSize) {
                            routeMap.computeIfAbsent(new ChunkPos(cx, cz), k -> new LinkedHashSet<>())
                                    .add(route.way());
                        }
                    }
                }
            }
        }

        for (TrackPutInfo track : route.trackPutInfos()) {
            ChunkPos chunk = new ChunkPos(track.pos());
            if (regionPos.equals(MyMth.regionPosFromChunkPos(chunk))) {
                trackMap.computeIfAbsent(chunk, k -> new ArrayList<>()).add(track);
            }
        }
    }

    private static AStarPathfinder.AdditionalCostFunction corridorCost(int[] start, int[] end) {
        int dx = end[0] - start[0];
        int dz = end[1] - start[1];
        double lengthSquared = (double) dx * dx + (double) dz * dz;
        double length = Math.sqrt(lengthSquared);
        return (x, z) -> {
            int offsetX = x - start[0];
            int offsetZ = z - start[1];
            double projection = (double) offsetX * dx + (double) offsetZ * dz;
            if (projection <= 0 || projection >= lengthSquared) {
                return (x == start[0] && z == start[1]) || (x == end[0] && z == end[1]) ? 0 : 10000;
            }
            double distance = Math.abs((double) offsetZ * dx - (double) offsetX * dz) / length;
            return distance <= 64 * Math.sin(Math.PI * projection / lengthSquared) ? 0 : 10000;
        };
    }

    public CompoundTag toNBT() {
        CompoundTag nbt = new CompoundTag();
        nbt.put("RegionPos", regionPos.toNBT());

        // Save stations
        ListTag stationTag = new ListTag();
        stations.forEach(station -> stationTag.add(station.toNBT()));
        nbt.put("Stations", stationTag);

        // Save routes
        List<CurveRoute.CompositeCurve> palette = new ArrayList<>();
        ListTag routeMapTag = new ListTag();
        routeMap.forEach((pos, routes) -> {
            CompoundTag chunkNbt = new CompoundTag();
            chunkNbt.putInt("ChunkPosX", pos.x);
            chunkNbt.putInt("ChunkPosZ", pos.z);
            ListTag routesTag = new ListTag();
            for (CurveRoute.CompositeCurve route : routes) {
                int index;
                if (palette.contains(route)) {
                    index = palette.indexOf(route);
                } else {
                    palette.add(route);
                    index = palette.size() - 1;
                }
                routesTag.add(IntTag.valueOf(index));
            }
            chunkNbt.put("Routes", routesTag);
            routeMapTag.add(chunkNbt);
        });
        ListTag paletteTag = new ListTag();
        for (CurveRoute.CompositeCurve route : palette) {
            paletteTag.add(route.toNBT());
        }
        nbt.put("RouteMap", routeMapTag);
        nbt.put("RoutePalette", paletteTag);

        // Save tracks
        ListTag trackMapTag = new ListTag();
        trackMap.forEach((pos, tracks) -> {
            CompoundTag chunkNbt = new CompoundTag();
            chunkNbt.putInt("ChunkPosX", pos.x);
            chunkNbt.putInt("ChunkPosZ", pos.z);
            ListTag tracksTag = new ListTag();
            for (TrackPutInfo track : tracks) {
                tracksTag.add(track.toNBT());
            }
            chunkNbt.put("Tracks", tracksTag);
            trackMapTag.add(chunkNbt);
        });
        nbt.put("TrackMap", trackMapTag);

        return nbt;
    }

    public static RailwayMap fromNBT(CompoundTag nbt) {
        RegionPos regionPos = RegionPos.fromNBT((ListTag) nbt.get("RegionPos"));
        RailwayMap railwayMap = new RailwayMap(regionPos);

        // Read stations
        ListTag stationTag = (ListTag) nbt.get("Stations");
        if (stationTag != null) {
            for (Tag tag : stationTag) {
                StationPlanner.StationGenInfo station = StationPlanner.StationGenInfo.fromNBT((CompoundTag) tag);
                railwayMap.stations.add(station);
            }
        }

        // Read routes
        ListTag routeTag = (ListTag) nbt.get("RouteMap");
        ListTag paletteTag = (ListTag) nbt.get("RoutePalette");
        List<CurveRoute.CompositeCurve> palette = new ArrayList<>();
        if (paletteTag != null && routeTag != null) {
            for (Tag tag : paletteTag) {
                palette.add(CurveRoute.CompositeCurve.fromNBT((ListTag) tag));
            }
            for (Tag tag : routeTag) {
                CompoundTag chunkNbt = (CompoundTag) tag;
                ChunkPos chunkPos = new ChunkPos(chunkNbt.getInt("ChunkPosX"), chunkNbt.getInt("ChunkPosZ"));
                if (chunkNbt.contains("Routes")) {
                    Set<CurveRoute.CompositeCurve> routes = new LinkedHashSet<>();
                    for (Tag tag1 : chunkNbt.getList("Routes", Tag.TAG_INT)) {
                        int index = ((IntTag) tag1).getAsInt();
                        CurveRoute.CompositeCurve route = palette.get(index);
                        routes.add(route);
                    }
                    railwayMap.routeMap.put(chunkPos, routes);
                }
            }
        }

        // Read tracks
        ListTag trackTag = (ListTag) nbt.get("TrackMap");
        if (trackTag != null) {
            for (Tag tag : trackTag) {
                CompoundTag chunkNbt = (CompoundTag) tag;
                ChunkPos chunkPos = new ChunkPos(chunkNbt.getInt("ChunkPosX"), chunkNbt.getInt("ChunkPosZ"));
                if (chunkNbt.contains("Tracks")) {
                    List<TrackPutInfo> tracks = new ArrayList<>();
                    for (Tag tag1 : chunkNbt.getList("Tracks", Tag.TAG_COMPOUND)) {
                        TrackPutInfo track = TrackPutInfo.fromNBT((CompoundTag) tag1);
                        tracks.add(track);
                    }
                    railwayMap.trackMap.put(chunkPos, tracks);
                }
            }
        }

        return railwayMap;
    }
}
