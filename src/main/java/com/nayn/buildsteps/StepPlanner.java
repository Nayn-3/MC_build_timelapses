package com.nayn.buildsteps;

import com.moulberry.flashback.record.ReplayMarker;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Turns the replay markers and block changes into the list of ticks to capture.
 *
 * Image 0 is the untouched build, taken just before the first block change.
 * Then one image per marker, taken at the last quiet tick after the marker
 * (just before the next block change), so the step is fully finished.
 */
public final class StepPlanner {

    public enum Kind { START, STEP, BIG_STEP }

    public record Capture(int tick, Kind kind, int markerTick, int markerColour, String markerDescription) {}

    private static final int MAX_WAIT_AFTER_LAST_MARKER = 10;

    private StepPlanner() {}

    public static List<Capture> plan(TreeMap<Integer, ReplayMarker> markers, List<ReplayScanner.BlockChange> changes,
                                     int totalTicks, int bigStepColour) {
        List<Capture> captures = new ArrayList<>();
        if (changes.isEmpty()) {
            return captures;
        }

        int firstChange = changes.getFirst().tick();
        captures.add(new Capture(Math.max(0, firstChange - 1), Kind.START, -1, 0, null));

        List<Map.Entry<Integer, ReplayMarker>> stepMarkers = new ArrayList<>();
        for (Map.Entry<Integer, ReplayMarker> entry : markers.entrySet()) {
            ReplayMarker marker = entry.getValue();
            if ("Changed Dimension".equals(marker.description())) {
                continue; // automatic Flashback marker
            }
            if (entry.getKey() < firstChange) {
                continue; // marker before anything was broken: nothing to show
            }
            stepMarkers.add(entry);
        }

        for (int i = 0; i < stepMarkers.size(); i++) {
            int markerTick = stepMarkers.get(i).getKey();
            ReplayMarker marker = stepMarkers.get(i).getValue();
            int limit = i + 1 < stepMarkers.size() ? stepMarkers.get(i + 1).getKey() : Math.max(markerTick, totalTicks - 1);

            int nextChange = firstChangeAfter(changes, markerTick);
            int captureTick;
            if (nextChange >= 0 && nextChange <= limit) {
                captureTick = Math.max(markerTick, nextChange - 1);
            } else {
                captureTick = Math.min(markerTick + MAX_WAIT_AFTER_LAST_MARKER, limit);
            }

            int previous = captures.getLast().tick();
            if (captureTick <= previous) {
                continue; // two markers on the same moment
            }

            boolean big = (marker.colour() & 0xFFFFFF) == (bigStepColour & 0xFFFFFF);
            captures.add(new Capture(captureTick, big ? Kind.BIG_STEP : Kind.STEP, markerTick, marker.colour(), marker.description()));
        }

        return mergeEmptySteps(captures, changes);
    }

    /**
     * A marker with no block broken since the previous image would give a duplicate image:
     * drop it, and keep its "big step" flag on the previous image.
     */
    private static List<Capture> mergeEmptySteps(List<Capture> captures, List<ReplayScanner.BlockChange> changes) {
        List<Capture> result = new ArrayList<>();
        for (Capture capture : captures) {
            if (result.isEmpty()) {
                result.add(capture);
                continue;
            }
            Capture previous = result.getLast();
            if (hasBreakBetween(changes, previous.tick(), capture.tick())) {
                result.add(capture);
            } else if (capture.kind() == Kind.BIG_STEP && previous.kind() == Kind.STEP) {
                result.set(result.size() - 1, new Capture(previous.tick(), Kind.BIG_STEP, previous.markerTick(),
                    capture.markerColour(), capture.markerDescription()));
            }
        }
        return result;
    }

    private static boolean hasBreakBetween(List<ReplayScanner.BlockChange> changes, int fromExclusive, int toInclusive) {
        for (ReplayScanner.BlockChange change : changes) {
            if (change.tick() > toInclusive) {
                break;
            }
            if (change.tick() > fromExclusive && change.state().isAir()) {
                return true;
            }
        }
        return false;
    }

    private static int firstChangeAfter(List<ReplayScanner.BlockChange> changes, int tick) {
        int lo = 0;
        int hi = changes.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (changes.get(mid).tick() <= tick) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo < changes.size() ? changes.get(lo).tick() : -1;
    }

}
