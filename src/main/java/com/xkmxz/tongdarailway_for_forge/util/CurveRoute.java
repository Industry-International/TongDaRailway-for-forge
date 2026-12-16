package com.xkmxz.tongdarailway_for_forge.util;

import net.createmod.catnip.math.VecHelper;
import net.minecraft.core.Direction;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class CurveRoute {
    public static class Point3D {
        public double x, y, z;

        public Point3D(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public Point3D(Vec3 p) {
            this.x = p.x;
            this.y = p.y;
            this.z = p.z;
        }

        public Point3D subtract(Point3D other) {
            return new Point3D(x - other.x, y - other.y, z - other.z);
        }

        public Point3D add(Point3D other) {
            return new Point3D(x + other.x, y + other.y, z + other.z);
        }

        public Point3D multiply(double scalar) {
            return new Point3D(x * scalar, y * scalar, z * scalar);
        }

        public double dot(Point3D other) {
            return x * other.x + y * other.y + z * other.z;
        }

        public Point3D div(double n) {
            return new Point3D(x / n, y / n, z / n);
        }

        public Point3D cross(Point3D other) {
            return new Point3D(
                    y * other.z - z * other.y,
                    z * other.x - x * other.z,
                    x * other.y - y * other.x
            );
        }

        public double length() {
            return Math.sqrt(x * x + y * y + z * z);
        }

        public Point3D normalize() {
            double len = length();
            if (len == 0) return new Point3D(0, 0, 0);
            return new Point3D(x / len, y / len, z / len);
        }

        public double distanceTo(Point3D other) {
            return Math.sqrt(distanceToSqr(other));
        }

        public double distanceToSqr(Point3D other) {
            double dx = x - other.x;
            double dy = y - other.y;
            double dz = z - other.z;
            return dx * dx + dy * dy + dz * dz;
        }

        @Override
        public String toString() {
            return String.format("(%.3f, %.3f, %.3f)", x, y, z);
        }

        public ListTag toNBT() {
            ListTag list = new ListTag();
            list.add(DoubleTag.valueOf(x));
            list.add(DoubleTag.valueOf(y));
            list.add(DoubleTag.valueOf(z));
            return list;
        }

        public static Point3D fromNBT(ListTag list) {
            return new Point3D(
                    list.getDouble(0),
                    list.getDouble(1),
                    list.getDouble(2)
            );
        }
    }

    public static class Frame {
        public Point3D position;
        public Point3D tangent;
        public Point3D normal;
        public Point3D binormal;

        public Frame(Point3D position, Point3D tangent, Point3D normal, Point3D binormal) {
            this.position = position;
            this.tangent = tangent.normalize();
            this.normal = normal.normalize();
            this.binormal = binormal.normalize();
        }

        public Frame rotateToNewTangent(Point3D newTangent, Point3D newPosition) {
            Point3D oldT = this.tangent;
            Point3D newT = newTangent.normalize();

            Point3D rotationAxis = oldT.cross(newT);
            double axisLength = rotationAxis.length();

            if (axisLength < 1e-10) {
                return new Frame(newPosition, newT, this.normal, this.binormal);
            }

            rotationAxis = rotationAxis.normalize();
            double cosAngle = oldT.dot(newT);
            double angle = Math.acos(Math.max(-1, Math.min(1, cosAngle)));

            Point3D rotatedNormal = rotateVector(this.normal, rotationAxis, angle);
            Point3D rotatedBinormal = rotateVector(this.binormal, rotationAxis, angle);

            return new Frame(newPosition, newT, rotatedNormal, rotatedBinormal);
        }

        private Point3D rotateVector(Point3D vector, Point3D axis, double angle) {
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);

            Point3D term1 = vector.multiply(cos);
            Point3D term2 = axis.cross(vector).multiply(sin);
            Point3D term3 = axis.multiply(axis.dot(vector) * (1 - cos));

            return term1.add(term2).add(term3).normalize();
        }

        public Point3D getVerticalXZNormal() {
            return new Point3D(-tangent.x*tangent.y, 1-Math.pow(tangent.y,2), -tangent.z*tangent.y).normalize();
        }

        @Override
        public String toString() {
            return String.format("pos: %s, tangent: %s, normal: %s, binormal: %s",
                    position, tangent, normal, binormal);
        }
    }

    public interface CurveSegment {
        Point3D evaluate(double t);
        Point3D derivative(double t);
        double getLength();
        AABB bounds();
        List<Point3D> rasterize(int n);
    }

    public static class LineSegment implements CurveSegment {
        private Point3D start, end;

        public LineSegment(Point3D start, Point3D end) {
            this.start = start;
            this.end = end;
        }

        public LineSegment(Vec3 start, Vec3 end) {
            this.start = new Point3D(start);
            this.end = new Point3D(end);
        }

        @Override
        public Point3D evaluate(double t) {
            t = Math.max(0, Math.min(1, t));
            return new Point3D(
                    start.x + t * (end.x - start.x),
                    start.y + t * (end.y - start.y),
                    start.z + t * (end.z - start.z)
            );
        }

        @Override
        public Point3D derivative(double t) {
            return end.subtract(start).normalize();
        }

        @Override
        public double getLength() {
            return start.distanceTo(end);
        }

        @Override
        public AABB bounds() {
            return new AABB(start.x, start.y, start.z, end.x, end.y, end.z);
        }

        @Override
        public List<Point3D> rasterize(int n) {
            List<Point3D> points = new ArrayList<>();
            double len = getLength();
            int steps = Math.max(1, (int) Math.ceil(len));
            for (int i = 0; i <= steps; i++) {
                double t = i / (double) steps;
                Point3D p = evaluate(t);
                points.add(new Point3D(p.x / n, 0, p.z / n));
            }
            return points;
        }
    }

    public static class CubicBezier implements CurveSegment {
        private Point3D p0, p1, p2, p3;

        public CubicBezier(Point3D p0, Point3D p1, Point3D p2, Point3D p3) {
            this.p0 = p0;
            this.p1 = p1;
            this.p2 = p2;
            this.p3 = p3;
        }

        @Override
        public AABB bounds() {
            // The entire Bezier curve is inside the convex hull of its control points.
            return new AABB(p0.x, p0.y, p0.z, p3.x, p3.y, p3.z)
                    .minmax(new AABB(p1.x, p1.y, p1.z, p2.x, p2.y, p2.z));
        }

        public static CubicBezier getCubicBezier(
                Vec3 startPos,
                Vec3 startAxis,
                Vec3 endOffset,
                Vec3 endAxis
        ) {
            Vec3 endPos = startPos.add(endOffset);

            Vec3 axis1 = startAxis.normalize();
            Vec3 axis2 = endAxis.normalize();

            double handleLength = determineHandleLength(startPos, endPos, axis1, axis2);

            Vec3 p0 = startPos;
            Vec3 p1 = startPos.add(axis1.scale(handleLength));
            Vec3 p2 = endPos.add(axis2.scale(handleLength));
            Vec3 p3 = endPos;

            return new CubicBezier(new Point3D(p0), new Point3D(p1), new Point3D(p2), new Point3D(p3));
        }

        private static double determineHandleLength(Vec3 end1, Vec3 end2, Vec3 axis1, Vec3 axis2) {
            Vec3 cross1 = axis1.cross(new Vec3(0, 1, 0));
            Vec3 cross2 = axis2.cross(new Vec3(0, 1, 0));

            double a1 = Mth.atan2(-axis2.z, -axis2.x);
            double a2 = Mth.atan2(axis1.z, axis1.x);
            double angle = a1 - a2;

            float circle = 2 * Mth.PI;
            angle = (angle + circle) % circle;
            if (Math.abs(circle - angle) < Math.abs(angle))
                angle = circle - angle;

            if (Mth.equal(angle, 0)) {
                double[] intersect = VecHelper.intersect(end1, end2, axis1, cross2, Direction.Axis.Y);
                if (intersect != null) {
                    double t = Math.abs(intersect[0]);
                    double u = Math.abs(intersect[1]);
                    double min = Math.min(t, u);
                    double max = Math.max(t, u);

                    if (min > 1.2 && max / min > 1 && max / min < 3) {
                        return (max - min);
                    }
                }

                return end2.distanceTo(end1) / 3;
            }

            double n = circle / angle;
            double factor = 4 / 3d * Math.tan(Math.PI / (2 * n));
            double[] intersect = VecHelper.intersect(end1, end2, cross1, cross2, Direction.Axis.Y);

            if (intersect == null) {
                return end2.distanceTo(end1) / 3;
            }

            double radius = Math.abs(intersect[1]);
            double handleLength = radius * factor;
            if (Mth.equal(handleLength, 0))
                handleLength = 1;

            return handleLength;
        }

        @Override
        public Point3D evaluate(double t) {
            t = Math.max(0, Math.min(1, t));
            double u = 1 - t;
            double u2 = u * u;
            double u3 = u2 * u;
            double t2 = t * t;
            double t3 = t2 * t;

            Point3D result = p0.multiply(u3)
                    .add(p1.multiply(3 * u2 * t))
                    .add(p2.multiply(3 * u * t2))
                    .add(p3.multiply(t3));

            return result;
        }

        @Override
        public Point3D derivative(double t) {
            t = Math.max(0, Math.min(1, t));
            double u = 1 - t;

            Point3D term1 = p1.subtract(p0).multiply(3 * u * u);
            Point3D term2 = p2.subtract(p1).multiply(6 * u * t);
            Point3D term3 = p3.subtract(p2).multiply(3 * t * t);

            return term1.add(term2).add(term3).normalize();
        }

        @Override
        public double getLength() {
            int steps = 100;
            double length = 0;
            Point3D prev = evaluate(0);

            for (int i = 1; i <= steps; i++) {
                Point3D current = evaluate(i / (double) steps);
                length += prev.distanceTo(current);
                prev = current;
            }

            return length;
        }

        @Override
        public List<Point3D> rasterize(int n) {
            Set<Point3D> rasterPoints = new HashSet<>();

            recursiveRasterize(p0.div(n), p1.div(n), p2.div(n), p3.div(n), rasterPoints, 0);

            return new ArrayList<>(rasterPoints);
        }

        private void recursiveRasterize(Point3D p0, Point3D p1, Point3D p2, Point3D p3,
                                               Set<Point3D> rasterPoints, int depth) {
            final int MAX_DEPTH = 8;

            int x0 = (int) Math.round(p0.x);
            int z0 = (int) Math.round(p0.z);
            int x1 = (int) Math.round(p1.x);
            int z1 = (int) Math.round(p1.z);
            int x2 = (int) Math.round(p2.x);
            int z2 = (int) Math.round(p2.z);
            int x3 = (int) Math.round(p3.x);
            int z3 = (int) Math.round(p3.z);

            if ((x0 == x1 && x1 == x2 && x2 == x3 && z0 == z1 && z1 == z2 && z2 == z3) || depth >= MAX_DEPTH) {
                rasterPoints.add(new Point3D(x0, 0, z0));
                rasterPoints.add(new Point3D(x3, 0, z3));
                return;
            }

            Point3D[] subdivided = subdivideBezier(p0, p1, p2, p3, 0.5);
            Point3D leftP0 = subdivided[0];
            Point3D leftP1 = subdivided[1];
            Point3D leftP2 = subdivided[2];
            Point3D leftP3 = subdivided[3];
            Point3D rightP0 = subdivided[3];
            Point3D rightP1 = subdivided[4];
            Point3D rightP2 = subdivided[5];
            Point3D rightP3 = subdivided[6];

            recursiveRasterize(leftP0, leftP1, leftP2, leftP3, rasterPoints, depth + 1);
            recursiveRasterize(rightP0, rightP1, rightP2, rightP3, rasterPoints, depth + 1);
        }

        private Point3D[] subdivideBezier(Point3D p0, Point3D p1, Point3D p2, Point3D p3, double t) {
            Point3D p01 = interpolate(p0, p1, t);
            Point3D p12 = interpolate(p1, p2, t);
            Point3D p23 = interpolate(p2, p3, t);

            Point3D p012 = interpolate(p01, p12, t);
            Point3D p123 = interpolate(p12, p23, t);

            Point3D p0123 = interpolate(p012, p123, t);

            return new Point3D[] {
                    p0, p01, p012, p0123,
                    p123, p23, p3
            };
        }

        private Point3D interpolate(Point3D a, Point3D b, double t) {
            return new Point3D(
                    a.x + t * (b.x - a.x),
                    a.y + t * (b.y - a.y),
                    a.z + t * (b.z - a.z)
            );
        }
    }

    public static class NearestPointResult {
        public Point3D nearestPoint;
        public double parameter;
        public double distance;
        public Frame frame;
        public int segmentIndex;

        public NearestPointResult(Point3D nearestPoint, double parameter, double distance,
                                  Frame frame, int segmentIndex) {
            this.nearestPoint = nearestPoint;
            this.parameter = parameter;
            this.distance = distance;
            this.frame = frame;
            this.segmentIndex = segmentIndex;
        }
    }

    public static class ParallelTransportFrameCalculator {
        public static List<Frame> computeParallelTransportFrames(CompositeCurve curve, int sampleCount) {
            List<Frame> frames = new ArrayList<>();

            if (curve.getSegments().isEmpty()) {
                return frames;
            }

            List<Point3D> samples = new ArrayList<>();
            List<Point3D> tangents = new ArrayList<>();

            for (int i = 0; i < sampleCount; i++) {
                double t = i / (double) (sampleCount - 1);
                CurveSegment segment = curve.getSegmentAtParameter(t);
                double segmentT = curve.getSegmentParameter(t);

                Point3D point = segment.evaluate(segmentT);
                Point3D tangent = segment.derivative(segmentT);

                samples.add(point);
                tangents.add(tangent);
            }

            Frame initialFrame = computeInitialFrame(samples.get(0), tangents.get(0));
            frames.add(initialFrame);

            for (int i = 1; i < samples.size(); i++) {
                Frame prevFrame = frames.get(i - 1);
                Point3D currentPoint = samples.get(i);
                Point3D currentTangent = tangents.get(i);

                Frame newFrame = prevFrame.rotateToNewTangent(currentTangent, currentPoint);
                frames.add(newFrame);
            }

            return frames;
        }

        public static Frame getFrameAtParameter(List<Frame> frames, double t, int sampleCount) {
            if (frames.isEmpty()) {
                return null;
            }

            double index = t * (sampleCount - 1);
            int idx1 = (int) Math.floor(index);
            int idx2 = (int) Math.ceil(index);

            if (idx1 < 0) idx1 = 0;
            if (idx2 >= frames.size()) idx2 = frames.size() - 1;
            if (idx1 == idx2) return frames.get(idx1);

            double blend = index - idx1;
            return interpolateFrames(frames.get(idx1), frames.get(idx2), blend);
        }

        private static Frame interpolateFrames(Frame frame1, Frame frame2, double blend) {
            Point3D pos = interpolatePoints(frame1.position, frame2.position, blend);
            Point3D tangent = interpolatePoints(frame1.tangent, frame2.tangent, blend).normalize();

            Point3D normal = slerp(frame1.normal, frame2.normal, blend);
            Point3D binormal = tangent.cross(normal).normalize();
            normal = binormal.cross(tangent).normalize();

            return new Frame(pos, tangent, normal, binormal);
        }

        private static Point3D interpolatePoints(Point3D p1, Point3D p2, double blend) {
            return new Point3D(
                    p1.x + blend * (p2.x - p1.x),
                    p1.y + blend * (p2.y - p1.y),
                    p1.z + blend * (p2.z - p1.z)
            );
        }

        private static Point3D slerp(Point3D v1, Point3D v2, double blend) {
            double dot = Math.max(-1, Math.min(1, v1.dot(v2)));
            double angle = Math.acos(dot);

            if (angle < 1e-10) {
                return interpolatePoints(v1, v2, blend).normalize();
            }

            double sinAngle = Math.sin(angle);
            double w1 = Math.sin((1 - blend) * angle) / sinAngle;
            double w2 = Math.sin(blend * angle) / sinAngle;

            return new Point3D(
                    w1 * v1.x + w2 * v2.x,
                    w1 * v1.y + w2 * v2.y,
                    w1 * v1.z + w2 * v2.z
            ).normalize();
        }

        private static Frame computeInitialFrame(Point3D point, Point3D tangent) {
            Point3D t = tangent.normalize();
            Point3D n, b;

            if (Math.abs(t.x) > 0.1 || Math.abs(t.y) > 0.1) {
                n = new Point3D(0, 0, 1).cross(t).normalize();
            } else {
                n = new Point3D(1, 0, 0).cross(t).normalize();
            }

            b = t.cross(n).normalize();
            n = b.cross(t).normalize();

            return new Frame(point, t, n, b);
        }
    }

    public static class CompositeCurve {
        private final List<CurveSegment> segments = new ArrayList<>();
        private final List<Double> segmentLengths = new ArrayList<>();
        private final List<Double> segmentStartLengths = new ArrayList<>();
        private final List<AABB> segmentBounds = new ArrayList<>();

        public double getTotalLength() {
            return totalLength;
        }

        private double totalLength = 0;
        private volatile List<Frame> parallelFrames;
        private static final int SAMPLE_COUNT = 100;

        public void addSegment(CurveSegment segment) {
            segments.add(segment);
            double length = segment.getLength();
            segmentLengths.add(length);
            segmentStartLengths.add(totalLength);
            segmentBounds.add(segment.bounds());
            totalLength += length;
            parallelFrames = null;
        }

        public List<CurveSegment> getSegments() {
            return segments;
        }

        public CurveSegment getSegmentAtParameter(double t) {
            t = Math.max(0, Math.min(1, t));
            double targetLength = t * totalLength;
            double accumulated = 0;

            for (int i = 0; i < segments.size(); i++) {
                double segmentLength = segmentLengths.get(i);
                if (accumulated + segmentLength >= targetLength) {
                    return segments.get(i);
                }
                accumulated += segmentLength;
            }

            return segments.get(segments.size() - 1);
        }

        public double getSegmentParameter(double t) {
            t = Math.max(0, Math.min(1, t));
            double targetLength = t * totalLength;
            double accumulated = 0;

            for (int i = 0; i < segments.size(); i++) {
                double segmentLength = segmentLengths.get(i);
                if (accumulated + segmentLength >= targetLength) {
                    double segmentT = (targetLength - accumulated) / segmentLength;
                    return Math.max(0, Math.min(1, segmentT));
                }
                accumulated += segmentLength;
            }

            return 1.0;
        }

        private synchronized List<Frame> computeFramesIfAbsent() {
            if (parallelFrames == null) {
                parallelFrames = ParallelTransportFrameCalculator.computeParallelTransportFrames(this, SAMPLE_COUNT);
            }
            return parallelFrames;
        }

        public NearestPointResult findNearestPoint(Point3D point) {
            return findNearestPoint(point, 0);
        }

        public NearestPointResult findNearestPoint(Point3D point, int initialSegment) {
            if (segments.isEmpty()) {
                throw new IllegalStateException("Curve has no segments defined");
            }

            Vec3 target = new Vec3(point.x, point.y, point.z);
            int bestSegmentIndex = initialSegment;
            CurveSegment initial = segments.get(initialSegment);
            double bestParameter = findNearestParameter(initial, point);
            Point3D bestPoint = initial.evaluate(bestParameter);
            double bestDistance = bestPoint.distanceToSqr(point);

            for (int i = 0; i < segments.size(); i++) {
                if (i == initialSegment || segmentBounds.get(i).distanceToSqr(target) > bestDistance) {
                    continue;
                }
                CurveSegment segment = segments.get(i);
                double parameter = findNearestParameter(segment, point);
                Point3D nearest = segment.evaluate(parameter);
                double distance = nearest.distanceToSqr(point);
                if (distance < bestDistance || (distance == bestDistance && i < bestSegmentIndex)) {
                    bestSegmentIndex = i;
                    bestParameter = parameter;
                    bestPoint = nearest;
                    bestDistance = distance;
                }
            }

            List<Frame> frames = parallelFrames;
            if (frames == null) {
                frames = computeFramesIfAbsent();
            }
            Frame frame = ParallelTransportFrameCalculator.getFrameAtParameter(
                    frames, getGlobalParameter(bestSegmentIndex, bestParameter), SAMPLE_COUNT);
            return new NearestPointResult(bestPoint, bestParameter, Math.sqrt(bestDistance), frame, bestSegmentIndex);
        }

        private double findNearestParameter(CurveSegment segment, Point3D point) {
            int iterations = 20;
            double low = 0.0;
            double high = 1.0;

            for (int i = 0; i < iterations; i++) {
                double t1 = low + (high - low) / 3.0;
                double t2 = high - (high - low) / 3.0;

                Point3D p1 = segment.evaluate(t1);
                Point3D p2 = segment.evaluate(t2);

                double d1 = p1.distanceToSqr(point);
                double d2 = p2.distanceToSqr(point);

                if (d1 < d2) {
                    high = t2;
                } else {
                    low = t1;
                }
            }

            return (low + high) / 2.0;
        }

        public double getGlobalParameter(int segmentIndex, double segmentT) {
            double accumulated = segmentStartLengths.get(segmentIndex) + segmentLengths.get(segmentIndex) * segmentT;
            return accumulated / totalLength;
        }

        public ListTag toNBT() {
            ListTag curveTag = new ListTag();
            for (CurveSegment segment : segments) {
                ListTag parameters = new ListTag();
                if (segment instanceof LineSegment line) {
                    parameters.add(line.start.toNBT());
                    parameters.add(line.end.toNBT());
                } else if (segment instanceof CubicBezier bezier) {
                    parameters.add(bezier.p0.toNBT());
                    parameters.add(bezier.p1.toNBT());
                    parameters.add(bezier.p2.toNBT());
                    parameters.add(bezier.p3.toNBT());
                }
                curveTag.add(parameters);
            }
            return curveTag;
        }

        public static CompositeCurve fromNBT(ListTag curveTag) {
            CompositeCurve curve = new CompositeCurve();
            for (int i = 0; i < curveTag.size(); i++) {
                ListTag parameters = curveTag.getList(i);
                if (parameters.size() == 2) {
                    Point3D start = Point3D.fromNBT((ListTag) parameters.get(0));
                    Point3D end = Point3D.fromNBT((ListTag) parameters.get(1));
                    curve.addSegment(new LineSegment(start, end));
                } else if (parameters.size() == 4) {
                    Point3D p0 = Point3D.fromNBT((ListTag) parameters.get(0));
                    Point3D p1 = Point3D.fromNBT((ListTag) parameters.get(1));
                    Point3D p2 = Point3D.fromNBT((ListTag) parameters.get(2));
                    Point3D p3 = Point3D.fromNBT((ListTag) parameters.get(3));
                    curve.addSegment(new CubicBezier(p0, p1, p2, p3));
                }
            }
            return curve;
        }
    }

    public static Frame adjustmentFrame(Frame inputFrame) {
        Frame outputFrame = new Frame(inputFrame.position, inputFrame.tangent, inputFrame.normal, inputFrame.binormal);
        outputFrame.position = inputFrame.position;

        var worldUp = new Point3D(0, 1, 0);
        if (outputFrame.normal.dot(worldUp) < 0) {
            outputFrame = new Frame(outputFrame.position, outputFrame.tangent,
                    outputFrame.normal.multiply(-1), outputFrame.binormal.multiply(-1));
        }

        outputFrame.tangent = new Point3D(inputFrame.tangent.x, 0, inputFrame.tangent.z).normalize();

        outputFrame.normal = new Point3D(0, 1, 0);

        outputFrame.binormal = outputFrame.tangent.cross(outputFrame.normal);

        return outputFrame;
    }
}
