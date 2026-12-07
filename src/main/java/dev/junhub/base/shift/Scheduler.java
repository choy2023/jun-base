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
 *      Eligible = active, available that weekday, no shift that day yet, does not exceed max hours, and
 *      does not create a rest violation (R6 hard: < REST_ERROR_HOURS from an adjacent shift, ADR-0009).
 *   2b. Senior cover (ADR-0010): the FIRST slot of every template may only go to a SENIOR/MANAGER. If the
 *       template has no eligible senior, that slot is reported unfilled rather than filled with juniors.
 *       The remaining slots are open to everyone, least-hours-first.
 *        - among tied candidates, prefer the one whose placement leaves the largest rest gap (R6 soft: < REST_WARN_HOURS)
 *   4. Slots with no eligible candidate are reported as unfilled; the manager resolves them by hand.
 *
 * Rest is checked on the absolute timeline via Assignment.weekStart, so `existing` may include pinned rows from
 * the PREVIOUS week (their Sunday-night close must not collide with this Monday's open). Only rows whose
 * weekStart equals the week being built count toward minutes / one-per-day / template fill.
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
        Map<Long, Boolean> seniorOnTemplate = new HashMap<>();    // templateId → a senior is already on it (R7)
        List<Assignment> result = new ArrayList<>();
        Map<Long, List<Assignment>> placedByStaff = new HashMap<>(); // staffId → every shift that affects rest (any week)

        for (Assignment a : existing) {
            boolean thisWeek = weekStart.equals(a.getWeekStart());
            if (!thisWeek) {
                // neighbouring-week context only: it constrains rest, never minutes/days/fill
                placedByStaff.computeIfAbsent(a.getStaff().getId(), k -> new ArrayList<>()).add(a);
                continue;
            }
            // only pinned (manual) rows survive an auto-run; auto rows are rebuilt from scratch
            if (a.isPinned()) {
                result.add(a);
                minutes.merge(a.getStaff().getId(), a.getTemplate().minutes(), Integer::sum);
                daysWorked.computeIfAbsent(a.getStaff().getId(), k -> new HashSet<>()).add(a.getTemplate().getDayOfWeek());
                filledByTemplate.merge(a.getTemplate().getId(), 1, Integer::sum);
                if (a.getStaff().isSenior()) {
                    seniorOnTemplate.put(a.getTemplate().getId(), true);
                }
                placedByStaff.computeIfAbsent(a.getStaff().getId(), k -> new ArrayList<>()).add(a);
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
            boolean needSenior = !seniorOnTemplate.getOrDefault(t.getId(), false)
                    && filledByTemplate.getOrDefault(t.getId(), 0) < t.getHeadcount();
            int n = 0;
            for (Staff s : activeStaff) {
                if (needSenior && !s.isSenior()) {
                    continue;
                }
                if (eligible(s, t, weekStart, minutes, daysWorked, placedByStaff)) {
                    n++;
                }
            }
            eligibleCount.put(t.getId(), n);
        }
        slots.sort(Comparator
                .comparingInt((ShiftTemplate t) -> eligibleCount.get(t.getId()))
                .thenComparing(Comparator.comparingInt(ShiftTemplate::minutes).reversed())
                .thenComparing(t -> t.getId() == null ? 0L : t.getId())); // id is a stable tie-break only; must not NPE on unsaved templates

        // ---- 3. fill
        List<ShiftTemplate> unfilled = new ArrayList<>();
        Set<Long> abandoned = new HashSet<>(); // templates whose senior slot could not be filled → do not fill juniors into it either
        for (ShiftTemplate t : slots) {
            if (abandoned.contains(t.getId())) {
                unfilled.add(t);
                continue;
            }
            Staff best = null;
            int bestScore = Integer.MAX_VALUE;
            int bestGap = Integer.MAX_VALUE;
            int bestMinGap = Integer.MIN_VALUE;
            List<Staff> tied = new ArrayList<>();
            boolean needSenior = !seniorOnTemplate.getOrDefault(t.getId(), false);
            for (Staff s : activeStaff) {
                if (needSenior && !s.isSenior()) {
                    continue;
                }
                if (!eligible(s, t, weekStart, minutes, daysWorked, placedByStaff)) {
                    continue;
                }
                int score = minutes.getOrDefault(s.getId(), 0);
                int gap = s.getMinHoursPerWeek() * 60 - score; // positive = still under minimum → prefer
                // R6 soft: the tightest rest this placement would leave (capped at the warn threshold, anything
                // above is equally "fine"). Compared BEFORE min-hours: a tired person is worse than an under-hour person.
                int rest = (int) Math.min(RuleValidator.REST_WARN_HOURS * 60L, minRestAfter(s, t, weekStart, placedByStaff));
                if (score < bestScore
                        || (score == bestScore && rest > bestMinGap)
                        || (score == bestScore && rest == bestMinGap && gap > bestGap)) {
                    best = s;
                    bestScore = score;
                    bestGap = gap;
                    bestMinGap = rest;
                    tied.clear();
                } else if (score == bestScore && rest == bestMinGap && gap == bestGap) {
                    tied.add(s);
                }
            }
            if (best == null) {
                unfilled.add(t);
                if (needSenior) {
                    abandoned.add(t.getId()); // R7: never fill the rest of this template with non-seniors
                }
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
            placedByStaff.computeIfAbsent(best.getId(), k -> new ArrayList<>()).add(a);
            if (best.isSenior()) {
                seniorOnTemplate.put(t.getId(), true);
            }
        }

        int pinnedThisWeek = (int) result.stream().filter(Assignment::isPinned).count();
        return new Result(result, unfilled, result.size() - pinnedThisWeek);
    }

    private static boolean eligible(Staff s, ShiftTemplate t, LocalDate weekStart,
                                    Map<Long, Integer> minutes, Map<Long, Set<Integer>> daysWorked,
                                    Map<Long, List<Assignment>> placedByStaff) {
        if (!s.isActive() || !s.availableOn(t.getDayOfWeek())) {
            return false;
        }
        if (!s.worksLabel(t.getLabel())) { // ADR-0016: fixed crews; empty list means any shift
            return false;
        }
        if (daysWorked.getOrDefault(s.getId(), Set.of()).contains(t.getDayOfWeek())) {
            return false;
        }
        int projected = minutes.getOrDefault(s.getId(), 0) + t.minutes();
        if (projected > s.getMaxHoursPerWeek() * 60) {
            return false;
        }
        // R6 hard: refuse any placement that would leave less than REST_ERROR_HOURS on either side.
        return minRestAfter(s, t, weekStart, placedByStaff) >= RuleValidator.REST_ERROR_HOURS * 60L;
    }

    /** Smallest gap (minutes) between the proposed shift and any of this person's existing shifts; MAX if none. */
    private static long minRestAfter(Staff s, ShiftTemplate t, LocalDate weekStart, Map<Long, List<Assignment>> placedByStaff) {
        List<Assignment> mine = placedByStaff.get(s.getId());
        if (mine == null || mine.isEmpty()) {
            return Long.MAX_VALUE;
        }
        Assignment probe = new Assignment();
        probe.setWeekStart(weekStart);
        probe.setTemplate(t);
        long min = Long.MAX_VALUE;
        for (Assignment a : mine) {
            // gap is measured end→start in chronological order
            long gap = a.getTemplate().startDateTime(a.getWeekStart()).isBefore(t.startDateTime(weekStart))
                    ? RuleValidator.restMinutes(a, probe)
                    : RuleValidator.restMinutes(probe, a);
            min = Math.min(min, gap);
        }
        return min;
    }
}
