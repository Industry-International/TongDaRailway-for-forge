package com.xkmxz.tongdarailway_for_forge.railway.planner;

import com.xkmxz.tongdarailway_for_forge.Tongdarailway_for_forge;
import com.xkmxz.tongdarailway_for_forge.railway.RailwayBuilder;
import com.xkmxz.tongdarailway_for_forge.railway.RegionPos;
import com.xkmxz.tongdarailway_for_forge.structure.TrackPutInfo;
import com.xkmxz.tongdarailway_for_forge.util.*;

import net.createmod.catnip.math.AngleHelper;
import net.createmod.catnip.math.VecHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.stream.Collectors;

import com.xkmxz.tongdarailway_for_forge.Config;
import static com.xkmxz.tongdarailway_for_forge.railway.RailwayMap.samplingNum;



// Pathfinding and railway route planning
public class RoutePlanner {
    private final RegionPos regionPos;

    public RoutePlanner(RegionPos regionPos) {
        this.regionPos = regionPos;
    }

    public int[][] getConnectionHeights(RailwayBuilder builder, RegionPos endRegion) {
        int[][] startHeights = builder.getHeightMap(regionPos);
        int[][] endHeights = builder.getHeightMap(endRegion);
        int size = startHeights.length;
        if (regionPos.x() != endRegion.x()) {
            int[][] heights = new int[size * 2][];
            System.arraycopy(startHeights, 0, heights, 0, size);
            System.arraycopy(endHeights, 0, heights, size, size);
            return heights;
        }
        int[][] heights = new int[size][size * 2];
        for (int x = 0; x < size; x++) {
            System.arraycopy(startHeights[x], 0, heights[x], 0, size);
            System.arraycopy(endHeights[x], 0, heights[x], size, size);
        }
        return heights;
    }

    public int[] worldToGrid(Vec3 worldPos) {
        int gridStep = 16 / samplingNum;
        return new int[]{
                Mth.floor(worldPos.x / gridStep) - regionPos.x() * Config.chunkGroupSize * samplingNum,
                Mth.floor(worldPos.z / gridStep) - regionPos.z() * Config.chunkGroupSize * samplingNum
        };
    }

    public CellCost[][] getCostMapWithObstacles(WorldGenRegion level, ServerLevel serverLevel) {
        int size = Config.chunkGroupSize * samplingNum * 3;
        CellCost[][] costMap = new CellCost[size][size];

        return costMap;
    }

    private CellCost computeCellCost(ServerLevel level, int worldX, int worldZ, int surfaceHeight) {

        int railY = surfaceHeight + 1;
        boolean blocked = false;
        double cost = 0.0;

        BlockPos pos = new BlockPos(worldX, railY, worldZ);
        BlockState state = level.getBlockState(pos);

        if (!state.isAir() && state.isSolid()) {
            blocked = true;
            cost = Double.POSITIVE_INFINITY;
        } else if (state.getBlock() == Blocks.WATER) {
            cost += 15.0;
        } else if (state.getBlock() instanceof LeavesBlock) {
            cost += 2.0;
        }

        return new CellCost(surfaceHeight, cost, blocked);
    }

    private double[][] buildObstacleCostMap(ServerLevel level, int[][] heightMap) {
        int size = heightMap.length;
        double[][] costMap = new double[size][size];

        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                int worldX = (int) ((x - Config.chunkGroupSize * samplingNum) * (16.0 / samplingNum)
                        + regionPos.x() * Config.chunkGroupSize * 16);
                int worldZ = (int) ((z - Config.chunkGroupSize * samplingNum) * (16.0 / samplingNum)
                        + regionPos.z() * Config.chunkGroupSize * 16);
                int surfaceY = heightMap[x][z];

                int railY = surfaceY + 1;
                BlockPos pos = new BlockPos(worldX, railY, worldZ);
                BlockState state = level.getBlockState(pos);

                double cost = 0.0;
                if (!state.isAir() && state.isSolid()) {
                    cost = Double.POSITIVE_INFINITY;
                } else if (state.getBlock() == Blocks.WATER || state.is(BlockTags.GEODE_INVALID_BLOCKS)) {
                    cost = 15.0;
                } else if (state.getBlock() instanceof LeavesBlock) {
                    cost = 2.0;
                } else if (state.is(BlockTags.BEDS)) {
                    cost = 100.0;
                }
                costMap[x][z] = cost;
            }
        }
        return costMap;
    }


    public List<int[]> findPathAvoidObstacles(int[][] heightMap, int[] start, int[] end, ServerLevel level) {
        double[][] obstacleCost = buildObstacleCostMap(level, heightMap);

        return AStarPathfinder.findPath(heightMap, start, end, (x, z) -> obstacleCost[x][z]);
    }

    public static int[][] sampleHeights(ServerLevel serverLevel, RegionPos regionPos) {
        // Height adaptive sampling height map
        ChunkGenerator gen = serverLevel.getChunkSource().getGenerator();
        RandomState cfg = serverLevel.getChunkSource().randomState();

        // Create adaptive height sampler
        AdaptiveHeightSampler sampler = new AdaptiveHeightSampler(10, 3, 4, (x, z) -> {
            int wx = (int) (x * (16.0 / samplingNum) + regionPos.x() * Config.chunkGroupSize * 16);
            int wz = (int) (z * (16.0 / samplingNum) + regionPos.z() * Config.chunkGroupSize * 16);
            return gen.getBaseHeight(wx, wz, Heightmap.Types.WORLD_SURFACE_WG, serverLevel, cfg);
        });

        int size = Config.chunkGroupSize * samplingNum;
        sampler.buildQuadTree(size);
        return sampler.generateImage(size, size);
    }

    /**
     * Plan route
     * @param way route map
     */
    public ResultWay getWay(List<int[]> way, int[][] costMap, StationPlanner.ConnectionGenInfo connectionGenInfo, ServerLevel level) {
        int minSteps = Mth.ceil(Math.abs(connectionGenInfo.end().y - connectionGenInfo.start().y) / TrackPutInfo.MAX_HEIGHT_OFFSET);
        int requiredPoints = Math.max(2, minSteps - 1);
        List<Vec3> points;
        if (way.size() < requiredPoints) {
            // A very short link may have too few grid cells to distribute the elevation change.
            points = new ArrayList<>(requiredPoints);
            for (int i = 1; i <= requiredPoints; i++) {
                Vec3 point = connectionGenInfo.startApproach().lerp(connectionGenInfo.endApproach(), i / (requiredPoints + 1.0));
                points.add(new Vec3(Math.round(point.x), Math.round(point.y), Math.round(point.z)));
            }
        } else {
            List<int[]> path = handleHeight(way, level, costMap, connectionGenInfo);
            int trim = Math.min(2, (path.size() - requiredPoints) / 2);
            points = toWorldPath(path.subList(trim, path.size() - trim), connectionGenInfo);
        }
        return connectTracks(points, connectionGenInfo);
    }

    /**
     * Handle height smoothing
     * @param path direct path (picture coordinates)
     * @param level server level
     */
    public List<int[]> handleHeight(List<int[]> path, ServerLevel level, int[][] heightMap, StationPlanner.ConnectionGenInfo con) {
        List<double[]> adPath = new ArrayList<>(path.size());
        int seaLevel = level.getSeaLevel();

        // Initial pass
        for (int[] p : path) {
            int h = heightMap[p[0]][p[1]];
            // Limit height range
            h = Math.max(h, seaLevel + 5);
            h = Math.min(h, seaLevel + Config.heightMaxIncrement);
            adPath.add(new double[]{p[0], p[1], h});
        }

        adPath.get(0)[2] = con.start().y;
        adPath.get(adPath.size() - 1)[2] = con.end().y;

        // Height adjustment
        adPath = adjustmentHeight(adPath);

        // Smoothing (excluding endpoints)
        int max = adPath.stream().mapToInt(p -> (int) p[2]).max().orElse(0);
        int min = adPath.stream().mapToInt(p -> (int) p[2]).min().orElse(0);
        int framed2 = ((max - min) / 2) + 1;

        if (adPath.size() > framed2 * 2 && framed2 * 2 >= 3) {
            // Smooth middle
            List<double[]> adPath1 = new ArrayList<>();
            adPath1.add(adPath.get(0));
            for (int i = 1; i < adPath.size() - 1; i++) {
                double mean = 0;
                int sum = 0;
                for (int j = i - framed2; j <= i + framed2; j++) {
                    if (j >= 0 && j < adPath.size()) {
                        mean += adPath.get(j)[2];
                        sum++;
                    } else if (j < 0) {
                        mean += adPath.get(0)[2];
                        sum++;
                    } else {
                        mean += adPath.get(adPath.size() - 1)[2];
                        sum++;
                    }
                }
                mean /= sum;
                adPath1.add(new double[]{adPath.get(i)[0], adPath.get(i)[1], mean});
            }
            adPath1.add(adPath.get(adPath.size() - 1));
            adPath = adPath1;

            // Smooth endpoints
            double fh = con.start().y;
            double lh = con.end().y;
            if (adPath.size() > framed2 * 2 + 20) {
                for (int i = 1; i < framed2 + 10; i++) {
                    double t = (double) i / (framed2 + 10);
                    double sh = adPath.get(i)[2];
                    double eh = adPath.get(adPath.size() - 1 - i)[2];

                    adPath.get(i)[2] = fh * (1 - t) + sh * t;
                    adPath.get(adPath.size() - 1 - i)[2] = lh * (1 - t) + eh * t;
                }
            }
        }

        return adPath.stream()
                .map(arr -> Arrays.stream(arr)
                        .mapToInt(d -> (int) Math.round(d))
                        .toArray()
                )
                .collect(Collectors.toList());
    }

    private List<Vec3> toWorldPath(List<int[]> path, StationPlanner.ConnectionGenInfo con) {
        List<Vec3> points = new ArrayList<>(path.size());
        // Reserve enough climb for the remaining steps, including the final station approach.
        double previousY = con.start().y;
        for (int i = 0; i < path.size(); i++) {
            int[] point = path.get(i);
            int remainingRise = (path.size() - i) * TrackPutInfo.MAX_HEIGHT_OFFSET;
            double minY = Math.max(previousY - TrackPutInfo.MAX_HEIGHT_OFFSET, con.end().y - remainingRise);
            double maxY = Math.min(previousY + TrackPutInfo.MAX_HEIGHT_OFFSET, con.end().y + remainingRise);
            double y = Mth.clamp(point[2], minY, maxY);
            points.add(MyMth.inRegionPos2WorldPos(
                    regionPos,
                    new Vec3(point[0], y, point[1])
                            .multiply(16.0 / samplingNum, 1, 16.0 / samplingNum)
            ));
            previousY = y;
        }
        return points;
    }

    private static List<double[]> adjustmentHeight(List<double[]> path) {
        List<double[]> adjustedPath = new ArrayList<>();
        if (path.size() < 2)
            return new LinkedList<>();
        double hStart = path.get(0)[2];
        double hEnd = path.get(path.size() - 1)[2];
        double pNum = path.size() - 1;

        // Calculate relative height
        List<double[]> heightList0 = new ArrayList<>(path.size());
        Map<Integer, Integer> previousHeightIndex = new HashMap<>();
        int[] nextHeightIndex = new int[path.size()];
        Arrays.fill(nextHeightIndex, -1);
        double distance = 0;
        for (int i = 0; i < path.size(); i++) {
            double[] point = path.get(i);
            double h = point[2] - hStart * ((pNum - i) / pNum) - hEnd * (i / pNum);
            if (i > 0) {
                double h0 = point[2];
                double h1 = path.get(i - 1)[2];
                distance += 1 + Math.abs(h0 - h1);
            }
            double[] p = {point[0], point[1], h, i, distance};
            heightList0.add(p);
            Integer previousIndex = previousHeightIndex.put((int) h, i);
            if (previousIndex != null) {
                nextHeightIndex[previousIndex] = i;
            }
        }
        double sec = Math.sqrt(Math.pow(heightList0.size(), 2) + Math.pow(Math.abs(hStart - hEnd), 2)) / (heightList0.size());

        // Main loop
        for (int j = 0; j < heightList0.size(); j++) {
            double[] thisPoint = heightList0.get(j);
            adjustedPath.add(new double[]{thisPoint[0], thisPoint[1], thisPoint[2]});
            int hd = 0;
            if (j < heightList0.size() - 1) {
                hd = (int) heightList0.get(j + 1)[2] - (int) thisPoint[2];
            }
            if (hd == 0)
                continue;
            int nextPointIndex = nextHeightIndex[j];
            if (nextPointIndex >= 0) {
                double[] nextSameHeightPoint = heightList0.get(nextPointIndex);
                double dA = thisPoint[4], dB = nextSameHeightPoint[4];
                double iA = thisPoint[3], iB = nextSameHeightPoint[3];
                boolean conditionBridge = hd < 0 && (iB - iA) * 4 * sec < dB - dA;
                boolean conditionTunnel = hd > 0 && (iB - iA) * 3 * sec < dB - dA;
                if (conditionBridge || conditionTunnel) {
                    for (int k = j; k < nextPointIndex; k++) {
                        double[] np1 = heightList0.get(k + 1);
                        adjustedPath.add(new double[]{np1[0], np1[1], thisPoint[2]});
                    }
                    j = nextPointIndex;
                }
            }
        }
        // Add back base height
        for (int i = 0; i < adjustedPath.size(); i++) {
            double[] p = adjustedPath.get(i);
            p[2] += hStart * ((pNum - i) / pNum) + hEnd * (i / pNum);
        }

        return adjustedPath;
    }

    // ==================== 从 1.21.1 迁移的核心算法 ====================
    private record ConnectInfo(Vec3 startPos, Vec3 startAxis, Vec3 endPos, Vec3 endAxis, int startExtent, int endExtent) {}

    private static ConnectInfo getConnect(BlockPos pos1, BlockPos pos2, Vec3 axis1, Vec3 axis2, boolean maximiseTurn) {
        Vec3 normedAxis1 = axis1.normalize();
        Vec3 normedAxis2 = axis2.normalize();

        Vec3 end1 = MyMth.getCurveStart(pos1, axis1);
        Vec3 end2 = MyMth.getCurveStart(pos2, axis2);

        double[] intersect = VecHelper.intersect(end1, end2, normedAxis1, normedAxis2, Direction.Axis.Y);
        boolean parallel = intersect == null;
        boolean skipCurve = false;

        Vec3 cross2 = normedAxis2.cross(new Vec3(0, 1, 0));

        double a1 = Mth.atan2(normedAxis2.z, normedAxis2.x);
        double a2 = Mth.atan2(normedAxis1.z, normedAxis1.x);
        double angle = a1 - a2;
        double ascend = end2.subtract(end1).y;
        double absAscend = Math.abs(ascend);

        int end1Extent = 0;
        int end2Extent = 0;

        if (parallel) {
            double[] sTest = VecHelper.intersect(end1, end2, normedAxis1, cross2, Direction.Axis.Y);
            if (sTest != null) {
                double t = Math.abs(sTest[0]);
                double u = Math.abs(sTest[1]);

                skipCurve = Mth.equal(u, 0);

                if (!skipCurve && sTest[0] < 0)
                    return new ConnectInfo(
                            new Vec3(pos1.getX(), pos1.getY(), pos1.getZ()),
                            axis1,
                            new Vec3(pos2.getX(), pos2.getY(), pos2.getZ()),
                            axis2,
                            end1Extent,
                            end2Extent
                    );

                if (skipCurve) {
                    double dist = VecHelper.getCenterOf(pos1).distanceTo(VecHelper.getCenterOf(pos2));
                    end1Extent = (int) Math.round((dist + 1) / axis1.length());
                } else {
                    if (!Mth.equal(ascend, 0) || normedAxis1.y != 0)
                        return null;

                    double targetT = u <= 1 ? 3 : u * 2;
                    if (t < targetT) return null;
                    if (t > targetT) {
                        int correction = (int) ((t - targetT) / axis1.length());
                        end1Extent = maximiseTurn ? 0 : correction / 2 + (correction % 2);
                        end2Extent = maximiseTurn ? 0 : correction / 2;
                    }
                }
            }
        }

        if (skipCurve && !Mth.equal(ascend, 0)) {
            int hDistance = end1Extent;
            if (axis1.y == 0 || !Mth.equal(absAscend + 1, hDistance)) {
                if (axis1.y != 0 && axis1.y == -axis2.y)
                    return null;

                end1Extent = 0;
                double minHDistance = Math.max(absAscend < 4 ? absAscend * 4 : absAscend * 3, 6) / axis1.length();
                if (hDistance < minHDistance) return null;
                if (hDistance > minHDistance) {
                    int correction = (int) (hDistance - minHDistance);
                    end1Extent = maximiseTurn ? 0 : correction / 2 + (correction % 2);
                    end2Extent = maximiseTurn ? 0 : correction / 2;
                }
                skipCurve = false;
            }
        }

        if (!parallel) {
            float absAngle = Math.abs(AngleHelper.deg(angle));
            if (absAngle < 60 || absAngle > 300) return null;

            intersect = VecHelper.intersect(end1, end2, normedAxis1, normedAxis2, Direction.Axis.Y);
            double dist1 = Math.abs(intersect[0]);
            double dist2 = Math.abs(intersect[1]);
            float ex1 = 0, ex2 = 0;

            if (dist1 > dist2) ex1 = (float) ((dist1 - dist2) / axis1.length());
            if (dist2 > dist1) ex2 = (float) ((dist2 - dist1) / axis2.length());

            double turnSize = Math.min(dist1, dist2) - .1d;
            boolean ninety = (absAngle + .25f) % 90 < 1;

            if (intersect[0] < 0 || intersect[1] < 0) return null;

            double minTurnSize = ninety ? 7 : 3.25;
            double turnSizeToFitAscend = minTurnSize + (ninety ? Math.max(0, absAscend - 3) * 2 : Math.max(0, absAscend - 1.5) * 1.5);

            if (turnSize < minTurnSize) return null;
            if (turnSize < turnSizeToFitAscend) return null;

            if (!maximiseTurn) {
                ex1 += (float) ((turnSize - turnSizeToFitAscend) / axis1.length());
                ex2 += (float) ((turnSize - turnSizeToFitAscend) / axis2.length());
            }
            end1Extent = Mth.floor(ex1);
            end2Extent = Mth.floor(ex2);
        }

        Vec3 offset1 = axis1.scale(end1Extent);
        Vec3 offset2 = axis2.scale(end2Extent);
        BlockPos startPos = pos1.offset((int) offset1.x, (int) offset1.y, (int) offset1.z);
        BlockPos endPos = pos2.offset((int) offset2.x, (int) offset2.y, (int) offset2.z);

        return new ConnectInfo(
                new Vec3(startPos.getX(), startPos.getY(), startPos.getZ()),
                axis1,
                new Vec3(endPos.getX(), endPos.getY(), endPos.getZ()),
                axis2,
                end1Extent,
                end2Extent
        );
    }

    private ResultWay connectTracks(List<Vec3> path, StationPlanner.ConnectionGenInfo con) {
        Vec3 pA = con.startApproach();
        Vec3 pB = con.endApproach();
        List<Vec3> waypoints = new ArrayList<>();
        waypoints.add(pA);
        // Keep the six-cell spacing where possible, retaining enough points for steep sections.
        int index = 0;
        while (index < path.size()) {
            Vec3 point = path.get(index);
            waypoints.add(point);
            if (index == path.size() - 1) break;

            int next = Math.min(index + 6, path.size() - 1);
            while (next > index + 1 && Math.abs(path.get(next).y - point.y) > TrackPutInfo.MAX_HEIGHT_OFFSET) {
                next--;
            }
            index = next;
        }
        waypoints.add(pB);

        ResultWay result = new ResultWay(new CurveRoute.CompositeCurve(), new ArrayList<>());
        result.addBezier(con.start(), con.startDir(), pA.subtract(con.start()), con.exitDir().reverse());
        Vec3 startDir = con.exitDir();
        Vec3 endDir;
        for (int i = 0; i < waypoints.size() - 1; i++) {
            Vec3 start = waypoints.get(i);
            Vec3 end = waypoints.get(i + 1);
            endDir = MyMth.get8Dir(end.subtract(start)).reverse();
            if (i == waypoints.size() - 2) endDir = con.exitDir().reverse();

            if (RoutePlanner.getConnect(BlockPos.containing(start.multiply(1,0,1)), BlockPos.containing(end.multiply(1,0,1)), startDir, endDir, false) != null) {
                Vec3 dir = end.subtract(start).multiply(1, 0, 1).normalize();
                if (Mth.equal(startDir.dot(dir), 1) && Mth.equal(startDir.dot(endDir.reverse()), 1))
                    result.addBezier(start, startDir, end.subtract(start), endDir);
                else
                    result.connectWay(start, end, startDir, endDir, start.y == end.y);
            } else {
                int len = (int) (start.distanceTo(end) / 2) - 2;
                Vec3 aPos = start.add(startDir.scale(len)).add(end.add(endDir.scale(len))).scale(0.5);
                aPos = new Vec3((int) aPos.x(), (int) aPos.y(), (int) aPos.z());
                Vec3 aDir;
                Vec3 d = aPos.subtract(start).multiply(1, 0, 1).normalize();
                double dot = startDir.dot(d);
                double cross = startDir.x * d.z - startDir.z * d.x;
                boolean maximiseTurn = start.y == end.y;

                if (Mth.equal(dot, 1)) {
                    aDir = startDir;
                    result.addBezier(start, startDir, aPos.subtract(start), aDir.reverse());
                    result.addBezier(aPos, aDir, end.subtract(aPos), endDir);
                } else {
                    aDir = dot > 0.78 ? MyMth.rotateAroundY(startDir, cross, 45) : MyMth.rotateAroundY(startDir, cross, 90);
                    result.connectWay(start, aPos, startDir, aDir.reverse(), maximiseTurn);
                    result.connectWay(aPos, end, aDir, endDir, maximiseTurn);
                }
            }
            startDir = endDir.reverse();
        }
        result.addBezier(pB, con.exitDir(), con.end().subtract(pB), con.endDir());
        return result;
    }

    // ==================== ResultWay 记录 ====================
    public record ResultWay(CurveRoute.CompositeCurve way, List<TrackPutInfo> trackPutInfos) {

        public void connectWay(Vec3 start, Vec3 end, Vec3 startDir, Vec3 endDir, boolean maximiseTurn) {
            int h = (int) ((start.y + end.y) / 2);
            Vec3 s = new Vec3(start.x, h, start.z);
            Vec3 e = new Vec3(end.x, h, end.z);
            var connect = RoutePlanner.getConnect(BlockPos.containing(s), BlockPos.containing(e), startDir, endDir, maximiseTurn);
            if (connect != null) {
                if (connect.startExtent < 4 || connect.endExtent < 4) {
                    h = connect.startExtent < connect.endExtent ? (int) start.y : (int) end.y;
                }
                // With no horizontal extension the curve itself must meet the original endpoint.
                Vec3 conStart = connect.startPos.equals(s) ? start : new Vec3(connect.startPos.x, h, connect.startPos.z);
                Vec3 conEnd = connect.endPos.equals(e) ? end : new Vec3(connect.endPos.x, h, connect.endPos.z);
                if (conStart.x == conEnd.x && conStart.z == conEnd.z && conStart.y != conEnd.y) {
                    addBezier(start, startDir, end.subtract(start), endDir);
                    return;
                }
                addBezier(start, startDir, conStart.subtract(start), startDir.reverse());
                addBezier(conStart, startDir, conEnd.subtract(conStart), endDir);
                addBezier(conEnd, endDir.reverse(), end.subtract(conEnd), endDir);
            } else {
                addBezier(start, startDir, end.subtract(start), endDir);
                Tongdarailway_for_forge.LOGGER.warn("The road position cannot be determined, and the line has been forced to connect. {} {}", start, end);
            }
        }

        public void addLine(Vec3 start, Vec3 end) {
            way.addSegment(new CurveRoute.LineSegment(start, end));
            BlockPos startPos = BlockPos.containing(start);
            BlockPos endPos = BlockPos.containing(end);
            int dx = endPos.getX() - startPos.getX();
            int dz = endPos.getZ() - startPos.getZ();
            int steps = Math.max(Math.abs(dx), Math.abs(dz));
            for (int i = 0; i <= steps; i++) {
                double t = i / (double) steps;
                int x = (int) Math.round(startPos.getX() + dx * t);
                int z = (int) Math.round(startPos.getZ() + dz * t);
                int y = (int) Math.round(start.y + (end.y - start.y) * t);
                trackPutInfos.add(TrackPutInfo.getByDir(new BlockPos(x, y, z), end.subtract(start), null));
            }
        }

        public void addBezier(Vec3 start, Vec3 startDir, Vec3 endOffset, Vec3 endDir) {
            if (endOffset.lengthSqr() == 0) return;
            if (Math.abs(startDir.dot(endDir)) > 0.9999 && startDir.dot(endOffset.normalize()) > 0.9999 && Math.abs(endOffset.y) < 0.1) {
                // 直线段：调用 addLine 生成整条铁轨
                addLine(start, start.add(endOffset));
            } else {
                // 曲线段
                way.addSegment(CurveRoute.CubicBezier.getCubicBezier(start, startDir, endOffset, endDir));
                trackPutInfos.add(TrackPutInfo.getByDir(
                        new BlockPos((int) start.x, (int) start.y, (int) start.z),
                        startDir,
                        new TrackPutInfo.BezierInfo(start, startDir, endOffset, endDir)
                ));
            }
        }
    }
}
