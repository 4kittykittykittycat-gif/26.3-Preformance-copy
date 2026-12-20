package incari.client.mission;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * Walking paths over the real block grid for the bandits: A* over the cells a player can stand in
 * (something solid underneath, two blocks of room), moving in eight directions (a diagonal only
 * when both sides are open, so nobody clips a corner), stepping up one block and dropping up to
 * three. Reads the live world, so a shut gate or a placed block is in the way at once. Server thread.
 */
final class GridPath {

    private static final int MAX_NODES = 2500;
    private static final int MAX_DROP = 3;
    private static final int[][] MOVES = {
        {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}
    };

    private GridPath() {}

    /** Nothing to collide with at {@code pos}: a body fits through it. */
    static boolean open(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getCollisionShape(level, pos).isEmpty();
    }

    /** A cell to stand in: a floor no taller than a slab-and-a-bit under it, two open blocks above. */
    static boolean standable(ServerLevel level, BlockPos pos) {
        if (!open(level, pos) || !open(level, pos.above())) {
            return false;
        }
        BlockPos below = pos.below();
        VoxelShape floor = level.getBlockState(below).getCollisionShape(level, below);
        return !floor.isEmpty() && floor.max(Direction.Axis.Y) <= 1.0;
    }

    /** The cell something at {@code pos} stands in: itself, or the first standable cell up to two below. */
    static @Nullable BlockPos ground(ServerLevel level, BlockPos pos) {
        for (int dy = 0; dy >= -2; dy--) {
            BlockPos at = pos.offset(0, dy, 0);
            if (standable(level, at)) {
                return at;
            }
        }
        if (standable(level, pos.above())) {
            return pos.above();
        }
        return null;
    }

    /**
     * Cells from {@code from} (excluded) to {@code to}, or toward the reachable cell nearest it when
     * {@code to} can't be reached; empty when there's nowhere to go.
     */
    static List<BlockPos> find(ServerLevel level, BlockPos fromPos, BlockPos toPos) {
        BlockPos from = ground(level, fromPos);
        BlockPos to = ground(level, toPos);
        if (from == null) {
            return List.of();
        }
        BlockPos goal = to == null ? toPos : to;
        Map<Long, Node> nodes = new HashMap<>();
        PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
        Node start = new Node(from, null, 0, heuristic(from, goal));
        nodes.put(from.asLong(), start);
        open.add(start);
        Node best = start;
        int expanded = 0;
        while (!open.isEmpty() && expanded < MAX_NODES) {
            Node node = open.poll();
            if (node.closed) {
                continue;
            }
            node.closed = true;
            expanded++;
            if (node.pos.equals(goal)) {
                best = node;
                break;
            }
            if (node.h < best.h) {
                best = node;
            }
            for (int[] move : MOVES) {
                BlockPos next = step(level, node.pos, move[0], move[1]);
                if (next == null) {
                    continue;
                }
                double cost = (move[0] != 0 && move[1] != 0 ? 1.414 : 1.0)
                        + (next.getY() > node.pos.getY() ? 0.8 : 0)
                        + (next.getY() < node.pos.getY() ? 0.3 * (node.pos.getY() - next.getY()) : 0);
                double g = node.g + cost;
                Node seen = nodes.get(next.asLong());
                if (seen == null) {
                    seen = new Node(next, node, g, heuristic(next, goal));
                    nodes.put(next.asLong(), seen);
                    open.add(seen);
                } else if (!seen.closed && g < seen.g) {
                    seen.g = g;
                    seen.f = g + seen.h;
                    seen.parent = node;
                    open.add(seen);
                }
            }
        }
        List<BlockPos> path = new ArrayList<>();
        for (Node node = best; node != null && node != start; node = node.parent) {
            path.add(node.pos);
        }
        Collections.reverse(path);
        return path;
    }

    /** The cell one move away: level, a step up, or a drop; null when blocked. */
    private static @Nullable BlockPos step(ServerLevel level, BlockPos from, int dx, int dz) {
        if (dx != 0 && dz != 0) {
            // Diagonals need both sides clear at body height.
            if (!clear(level, from.offset(dx, 0, 0)) || !clear(level, from.offset(0, 0, dz))) {
                return null;
            }
        }
        BlockPos side = from.offset(dx, 0, dz);
        if (standable(level, side)) {
            return side;
        }
        // A step up: room for the jump above the start, and a cell on top.
        if (open(level, from.above(2)) && standable(level, side.above())) {
            return dx != 0 && dz != 0 ? null : side.above();
        }
        // A drop: the column must be open on the way down.
        if (clear(level, side)) {
            for (int down = 1; down <= MAX_DROP; down++) {
                BlockPos below = side.below(down);
                if (standable(level, below)) {
                    return below;
                }
                if (!open(level, below)) {
                    return null;
                }
            }
        }
        return null;
    }

    private static boolean clear(ServerLevel level, BlockPos pos) {
        return open(level, pos) && open(level, pos.above());
    }

    private static double heuristic(BlockPos a, BlockPos b) {
        int dx = Math.abs(a.getX() - b.getX());
        int dz = Math.abs(a.getZ() - b.getZ());
        return Math.max(dx, dz) + 0.414 * Math.min(dx, dz) + Math.abs(a.getY() - b.getY());
    }

    private static final class Node {
        final BlockPos pos;
        @Nullable Node parent;
        double g;
        final double h;
        double f;
        boolean closed;

        Node(BlockPos pos, @Nullable Node parent, double g, double h) {
            this.pos = pos;
            this.parent = parent;
            this.g = g;
            this.h = h;
            this.f = g + h;
        }
    }
}
