package erekirassistant.planning;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/** Stable topological scheduler. Among currently-ready steps, original plan order wins. */
public final class PlanScheduler {
    private PlanScheduler() {}

    public static List<PlanStep> schedule(PlanDependencyGraph graph) {
        PlanGraphValidator.ValidationResult validation = PlanGraphValidator.validate(graph);
        if (!validation.valid()) {
            throw new IllegalArgumentException("Invalid plan dependency graph: "
                + String.join("; ", validation.errors()));
        }
        int n = graph.steps().size();
        List<List<Integer>> outgoing = adjacency(graph, n);
        int[] indegree = indegrees(graph, n);
        PriorityQueue<Integer> ready = new PriorityQueue<>();
        for (int i = 0; i < n; i++) if (indegree[i] == 0) ready.add(i);

        List<PlanStep> ordered = new ArrayList<>(n);
        while (!ready.isEmpty()) {
            int current = ready.remove();
            ordered.add(graph.steps().get(current));
            for (int next : outgoing.get(current)) {
                if (--indegree[next] == 0) ready.add(next);
            }
        }
        if (ordered.size() != n) {
            throw new IllegalArgumentException("Invalid plan dependency graph: dependency graph contains a cycle");
        }
        return List.copyOf(ordered);
    }

    static boolean hasCycle(PlanDependencyGraph graph) {
        int n = graph.steps().size();
        int[] indegree = indegrees(graph, n);
        List<List<Integer>> outgoing = adjacency(graph, n);
        PriorityQueue<Integer> ready = new PriorityQueue<>();
        for (int i = 0; i < n; i++) if (indegree[i] == 0) ready.add(i);
        int visited = 0;
        while (!ready.isEmpty()) {
            int current = ready.remove();
            visited++;
            for (int next : outgoing.get(current)) if (--indegree[next] == 0) ready.add(next);
        }
        return visited != n;
    }

    private static int[] indegrees(PlanDependencyGraph graph, int n) {
        int[] result = new int[n];
        for (PlanDependency edge : graph.dependencies()) result[edge.dependentStep()]++;
        return result;
    }

    private static List<List<Integer>> adjacency(PlanDependencyGraph graph, int n) {
        List<List<Integer>> result = new ArrayList<>(n);
        for (int i = 0; i < n; i++) result.add(new ArrayList<>());
        for (PlanDependency edge : graph.dependencies()) {
            result.get(edge.prerequisiteStep()).add(edge.dependentStep());
        }
        return result;
    }
}
