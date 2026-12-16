package com.xkmxz.tongdarailway_for_forge.util;

import java.util.*;

// Reference: https://www.redblobgames.com/pathfinding/a-star/introduction.html
public class AStarPathfinder {

    // Possible movement directions: up, down, left, right, diagonals
    private static final int[][] DIRECTIONS = {
            {-1, 0}, {1, 0}, {0, -1}, {0, 1},    // Cardinal
            {-1, -1}, {-1, 1}, {1, -1}, {1, 1}    // Diagonal
    };

    // Movement cost: cardinal is 1, diagonal is sqrt(2) ≈ 1.414
    private static final double DIAGONAL_COST = 1.414;
    private static final double[] MOVEMENT_COST = {
            1.0, 1.0, 1.0, 1.0,                  // Cardinal
            DIAGONAL_COST, DIAGONAL_COST, DIAGONAL_COST, DIAGONAL_COST
    };

    public static List<int[]> findPath(int[][] image, int[] start, int[] end, AdditionalCostFunction additionalCostFunction) {
        if (image == null || image.length == 0 || image[0].length == 0) {
            return List.of();
        }

        int rows = image.length;
        int cols = image[0].length;

        // Verify start and end are within image bounds
        if (!isValidCoordinate(start[0], start[1], rows, cols) ||
                !isValidCoordinate(end[0], end[1], rows, cols)) {
            return List.of();
        }

        // Priority queue sorted by f value
        PriorityQueue<Node> openSet = new PriorityQueue<>(Comparator.comparingDouble(Node::priority));

        // Record g value for each node (actual cost from start)
        double[][] gScore = new double[rows][cols];
        for (double[] row : gScore) {
            Arrays.fill(row, Double.POSITIVE_INFINITY);
        }

        gScore[start[0]][start[1]] = 0;
        openSet.offer(new Node(start[0], start[1], 0, heuristic(start[0], start[1], end), null));

        while (!openSet.isEmpty()) {
            Node current = openSet.poll();
            int currentX = current.x;
            int currentY = current.y;
            if (current.cost != gScore[currentX][currentY]) {
                continue;
            }

            // Charge per expanded cell. The endpoint still has to be passable.
            double additionalCost = additionalCostFunction.cost(currentX, currentY);
            if (!Double.isFinite(additionalCost)) {
                continue;
            }
            if (currentX == end[0] && currentY == end[1]) {
                return reconstructPath(current);
            }

            int currentHeight = image[currentX][currentY];
            double departureCost = current.cost + additionalCost;

            // Explore all possible movements
            for (int i = 0; i < DIRECTIONS.length; i++) {
                int[] direction = DIRECTIONS[i];
                int newX = currentX + direction[0];
                int newY = currentY + direction[1];

                // Check if coordinate is valid
                if (!isValidCoordinate(newX, newY, rows, cols)) {
                    continue;
                }

                // Calculate movement cost
                double heightCost = Math.abs((long) currentHeight - image[newX][newY]);
                double tentativeG = departureCost + MOVEMENT_COST[i] + heightCost;

                if (tentativeG < gScore[newX][newY]) {
                    gScore[newX][newY] = tentativeG;
                    openSet.offer(new Node(newX, newY, tentativeG, tentativeG + heuristic(newX, newY, end), current));
                }
            }
        }

        // Open set empty without reaching end, no path
        return List.of();
    }

    // Check if coordinate is valid
    private static boolean isValidCoordinate(int x, int y, int rows, int cols) {
        return x >= 0 && x < rows && y >= 0 && y < cols;
    }

    private static double heuristic(int x, int y, int[] end) {
        int dx = Math.abs(x - end[0]);
        int dy = Math.abs(y - end[1]);
        return Math.max(dx, dy) + (DIAGONAL_COST - 1) * Math.min(dx, dy);
    }

    // Reconstruct path
    private static List<int[]> reconstructPath(Node current) {
        Deque<int[]> path = new ArrayDeque<>();

        // Trace back from end to start
        while (current != null) {
            path.addFirst(new int[]{current.x, current.y});
            current = current.parent;
        }

        return new ArrayList<>(path);
    }

    private record Node(int x, int y, double cost, double priority, Node parent) {}

    /** Additional non-negative cost of leaving a cell. Infinity marks an impassable cell. */
    @FunctionalInterface
    public interface AdditionalCostFunction {
        double cost(int x, int y);
    }

}
