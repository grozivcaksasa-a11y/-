package dev.chestbot;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.*;

/** Простой A*: ходьба, прыжок на 1 блок вверх, спуск до 3 блоков. Ничего не ломает. */
public final class PathFinder {
    private record Node(BlockPos pos, Node parent, double g, double f) {}
    private record Step(BlockPos pos, double cost) {}

    public static List<BlockPos> find(World w, BlockPos start, Vec3d target, int maxNodes) {
        return search(w, start, target, maxNodes, false);
    }

    /** Как find, но если до цели не дойти, возвращает путь до самой близкой к цели точки. */
    public static List<BlockPos> findBest(World w, BlockPos start, Vec3d target, int maxNodes) {
        return search(w, start, target, maxNodes, true);
    }

    private static List<BlockPos> search(World w, BlockPos start, Vec3d target, int maxNodes, boolean bestEffort) {
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::f));
        Map<BlockPos, Double> best = new HashMap<>();
        Set<BlockPos> closed = new HashSet<>();
        open.add(new Node(start, null, 0, h(start, target)));
        best.put(start, 0.0);
        int count = 0;
        Node closest = null;
        while (!open.isEmpty() && count < maxNodes) {
            Node n = open.poll();
            if (!closed.add(n.pos())) continue;
            count++;
            if (isGoal(n.pos(), target)) return rebuild(n);
            if (closest == null || n.f() - n.g() < closest.f() - closest.g()) closest = n;
            for (Step s : neighbors(w, n.pos())) {
                if (closed.contains(s.pos())) continue;
                double g = n.g() + s.cost();
                Double old = best.get(s.pos());
                if (old != null && old <= g) continue;
                best.put(s.pos(), g);
                open.add(new Node(s.pos(), n, g, g + h(s.pos(), target)));
            }
        }
        if (bestEffort && closest != null && closest.parent() != null) return rebuild(closest);
        return null;
    }

    private static double h(BlockPos p, Vec3d t) {
        return Math.max(0, new Vec3d(p.getX() + .5, p.getY() + 1.62, p.getZ() + .5).distanceTo(t) - 3.0);
    }

    private static boolean isGoal(BlockPos p, Vec3d t) {
        return new Vec3d(p.getX() + .5, p.getY() + 1.62, p.getZ() + .5).distanceTo(t) < 3.5;
    }

    private static List<BlockPos> rebuild(Node n) {
        LinkedList<BlockPos> out = new LinkedList<>();
        while (n.parent() != null) { out.addFirst(n.pos()); n = n.parent(); }
        return out;
    }

    /** Блоки, через которые нельзя идти (паутина всегда, остальное при включённом обходе опасностей). */
    private static boolean badToEnter(Block b) {
        if (b == Blocks.COBWEB) return true;
        if (!ChestBotConfig.avoidDanger) return false;
        return b == Blocks.FIRE || b == Blocks.SOUL_FIRE || b == Blocks.SWEET_BERRY_BUSH
                || b == Blocks.POWDER_SNOW || b == Blocks.WITHER_ROSE;
    }

    /** Блоки, на которые нельзя вставать. */
    private static boolean badToStandOn(Block b) {
        if (!ChestBotConfig.avoidDanger) return false;
        return b == Blocks.MAGMA_BLOCK || b == Blocks.CACTUS || b == Blocks.CAMPFIRE || b == Blocks.SOUL_CAMPFIRE;
    }

    private static boolean passable(World w, BlockPos p) {
        BlockState s = w.getBlockState(p);
        return s.getCollisionShape(w, p).isEmpty() && s.getFluidState().isEmpty() && !badToEnter(s.getBlock());
    }

    private static boolean standable(World w, BlockPos p) {
        if (!passable(w, p) || !passable(w, p.up())) return false;
        BlockState below = w.getBlockState(p.down());
        return !below.getCollisionShape(w, p.down()).isEmpty()
                && below.getFluidState().isEmpty()
                && !badToStandOn(below.getBlock());
    }

    private static List<Step> neighbors(World w, BlockPos pos) {
        List<Step> out = new ArrayList<>(8);
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos p = pos.offset(d);
            if (standable(w, p)) { out.add(new Step(p, 1)); continue; }
            // шаг вверх на 1
            if (passable(w, pos.up(2)) && standable(w, p.up())) { out.add(new Step(p.up(), 2)); continue; }
            // спуск до 3 блоков
            if (passable(w, p) && passable(w, p.up())) {
                for (int k = 1; k <= 3; k++) {
                    if (!passable(w, p.down(k - 1))) break;
                    if (standable(w, p.down(k))) { out.add(new Step(p.down(k), 1 + 0.5 * k)); break; }
                }
            }
        }
        // диагонали по ровной поверхности: только если оба боковых прохода свободны
        int[][] diag = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        for (int[] d : diag) {
            BlockPos p = pos.add(d[0], 0, d[1]);
            BlockPos a = pos.add(d[0], 0, 0);
            BlockPos b = pos.add(0, 0, d[1]);
            if (standable(w, p) && passable(w, a) && passable(w, a.up()) && passable(w, b) && passable(w, b.up())) {
                out.add(new Step(p, 1.414));
            }
        }
        return out;
    }
}
