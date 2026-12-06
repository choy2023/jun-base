package dev.junhub.base.shift;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Constraint-first greedy scheduler with fairness tie-breaking (ADR-004). Pure, deterministic for a given seed.
 *
 * Algorithm:
 *   1. Expand active templates into slots (template × headcount). Keep pinned assignments; reduce each slot's remaining need.
 *   2. Order slots most-constrained-first: fewest eligible candidates, then longest shift.
 *   3. For each slot pick the eligible candidate with the lowest score, where lower is better:
 *        - weekly minutes so far (fairness: spread hours)
 *        - then distance from that person's min hours (prefer people still under their minimum)
 *        - then id (stable tie-break)
 *      Eligible = active, available that weekday, no shift that day yet, and does not exceed max hours.
 *   4. Slots with no eligible candidate are reported as unfilled; the manager resolves them by hand.
 *
 * Why not an ILP/CP solver: 15 staff × 4 weeks solves in microseconds here, the result is explainable
 * ("we picked X because they had the fewest hours and were available"), and no dependency is needed.
 * If the problem grows (hundreds of staff, hour-level availability), swap this class for Timefold/OR-Tools behind the same interface.
 */
public final class Scheduler {

    public record Result(List<Assignment> assignments, List<ShiftTemplate> unfilledSlots, int assignedCount) {}

    private Scheduler() {}

    public static Result schedule(LocalDate weekStart,
                                  List<ShiftTemplate> activeTemplates,
                                  List<Staff> activeStaff,
                                  List<Assignment> existing,
                                  Random random) {
        // ---- state
        Map<Long, Staff> staffById = new HashMap<>();
        for (Staff s : activeStaff) {
            staffById.put(s.getId(), s);
        }
        Map<Long, Integer> minutes = new HashMap<>();          // staffId → minutes this week
        Map<Long, Set<Integer>> daysWorked = new HashMap<>();  // staffId → set of weekdays
        Map<Long, Integer> filledByTemplate = new HashMap<>(); // templateId → already assigned count
        List<Assignment> result = new ArrayList<>();

        for (Assignment a : existing) {
            // only pinned (manual) rows survive an auto-run; auto rows are rebuilt from scratch
            if (a.isPinned()) {
                result.add(a);
                minutes.merge(a.getStaff().getId(), a.getTemplate().minutes(), Integer::sum);
                daysWorked.computeIfAbsent(a.getStaff().getId(), k -> new HashSet<>()).add(a.getTemplate().getDayOfWeek());
                filledByTemplate.merge(a.getTemplate().getId(), 1, Integer::sum);
            }
        }

        // ---- 1. expand into slots
        List<ShiftTemplate> slots = new ArrayList<>();
        for (ShiftTemplate t : activeTemplates) {
            int remaining = t.getHeadcount() - filledByTemplate.getOrDefault(t.getId(), 0);
            for (int i = 0; i < remaining; i++) {
                slots.add(t);
            }
        }

        // ---- 2. most-constrained-first: count eligible per template now (static estimate), longest first as tiebreak
        Map<Long, Integer> eligibleCount = new HashMap<>();
        for (ShiftTemplate t : activeTemplates) {
            int n = 0;
            for (Staff s : activeStaff) {
                if (eligible(s, t, minutes, daysWorked)) {
                    n++;
                }
            }
            eligibleCount.put(t.getId(), n);
        }
        slots.sort(Comparator
                .comparingInt((ShiftTemplate t) -> eligibleCount.get(t.getId()))
                .thenComparing(Comparator.comparingInt(ShiftTemplate::minutes).reversed())
                .thenComparing(ShiftTemplate::getId));

        // ---- 3. fill
        List<ShiftTemplate> unfilled = new ArrayList<>();
        for (ShiftTemplate t : slots) {
            Staff best = null;
            int bestScore = Integer.MAX_VALUE;
            int bestGap = Integer.MAX_VALUE;
            List<Staff> tied = new ArrayList<>();
            for (Staff s : activeStaff) {
                if (!eligible(s, t, minutes, daysWorked)) {
                    continue;
                }
                int score = minutes.getOrDefault(s.getId(), 0);
                int gap = s.getMinHoursPerWeek() * 60 - score; // positive = still under minimum → prefer
                if (score < bestScore || (score == bestScore && gap > bestGap)) {
                    best = s;
                    bestScore = score;
                    bestGap = gap;
                    tied.clear();
                } else if (score == bestScore && gap == bestGap) {
                    tied.add(s);
                }
            }
            if (best == null) {
                unfilled.add(t);
                continue;
            }
            if (!tied.isEmpty()) {
                // random among the tied best (deterministic given the seed)
                tied.add(best);
                best = tied.get(random.nextInt(tied.size()));
            }
            Assignment a = new Assignment();
            a.setWeekStart(weekStart);
            a.setStaff(best);
            a.setTemplate(t);
            a.setPinned(false);
            result.add(a);
            minutes.merge(best.getId(), t.minutes(), Integer::sum);
            daysWorked.computeIfAbsent(best.getId(), k -> new HashSet<>()).add(t.getDayOfWeek());
        }

        return new Result(result, unfilled, result.size() - (int) existing.stream().filter(Assignment::isPinned).count());
    }

    private static boolean eligible(Staff s, ShiftTemplate t, Map<Long, Integer> minutes, Map<Long, Set<Integer>> daysWorked) {
        if (!s.isActive() || !s.availableOn(t.getDayOfWeek())) {
            return false;
        }
        if (daysWorked.getOrDefault(s.getId(), Set.of()).contains(t.getDayOfWeek())) {
            return false;
        }
        int projected = minutes.getOrDefault(s.getId(), 0) + t.minutes();
        return projected <= s.getMaxHoursPerWeek() * 60;
    }
}
