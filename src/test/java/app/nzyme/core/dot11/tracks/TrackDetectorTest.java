package app.nzyme.core.dot11.tracks;

import app.nzyme.core.dot11.db.SignalTrackHistogramEntry;
import app.nzyme.core.dot11.tracks.db.TrackDetectorConfig;
import com.google.common.collect.Lists;
import org.joda.time.DateTime;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Random;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

public class TrackDetectorTest {

    private static final DateTime START = new DateTime(2026, 12, 18, 0, 7, 0);
    private static final int EIGHT_HOURS = 480;

    private interface Scene {
        void record(int minute, Recording recording);
    }

    private static final class Recording {

        private final Random random = new Random(1);
        private long[] signals;

        private void transmitter(double signal, double spread, int frames) {
            for (int i = 0; i < frames; i++) {
                int recorded = (int) Math.round(signal + random.nextGaussian() * spread);
                if (recorded >= -100 && recorded <= -1) {
                    signals[recorded + 100]++;
                }
            }
        }

    }

    private static TrackDetection detect(int minutes, TrackDetectorConfig config, Scene scene) {
        Recording recording = new Recording();
        List<List<Long>> z = Lists.newArrayList();
        List<DateTime> y = Lists.newArrayList();

        for (int minute = 0; minute < minutes; minute++) {
            recording.signals = new long[100];
            scene.record(minute, recording);

            List<Long> row = Lists.newArrayList();
            long frames = 0;
            for (long signal : recording.signals) {
                row.add(signal);
                frames += signal;
            }

            if (frames > 0) {
                z.add(row);
                y.add(START.plusMinutes(minute));
            }
        }

        return TrackDetector.detect(TrackDetector.TrackDetectorHeatmapData.create(z, y), config);
    }

    private static TrackDetection detect(Scene scene) {
        return detect(EIGHT_HOURS, TrackDetector.DEFAULT_CONFIG, scene);
    }

    @Test
    public void testNoDataHasNoTracks() {
        TrackDetection detection = detect((minute, recording) -> { });

        assertTrue(detection.tracks().isEmpty());
        assertFalse(detection.simultaneousTracks());
    }

    @Test
    public void testSingleTransmitterIsOneTrack() {
        TrackDetection detection = detect((minute, recording) -> recording.transmitter(-60, 2, 600));

        assertEquals(detection.tracks().size(), 1);
        assertFalse(detection.simultaneousTracks());
        assertFalse(detection.limited());
        assertFalse(detection.raisesAlert());
        assertEquals(detection.windowMinutes(), 1);

        Track track = detection.tracks().get(0);
        assertEquals(track.centerline(), -60);
        assertTrue(track.minSignal() >= -66 && track.minSignal() <= -63, "Lower edge was " + track.minSignal());
        assertTrue(track.maxSignal() >= -57 && track.maxSignal() <= -54, "Upper edge was " + track.maxSignal());
        assertEquals(track.start(), START);
        assertEquals(track.end(), START.plusMinutes(EIGHT_HOURS - 1));
    }

    @Test
    public void testTwoTransmittersAreSimultaneousTracks() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter(-60, 2, 600);
            recording.transmitter(-40, 2, 600);
        });

        assertEquals(detection.tracks().size(), 2);
        assertTrue(detection.simultaneousTracks());
        assertTrue(detection.tracks().stream().allMatch(Track::simultaneous));
        assertEquals(detection.tracks().stream().map(Track::centerline).sorted().toList(), List.of(-60, -40));
    }

    @Test
    public void testTransmittersTwelveDecibelsApartAreSeparated() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter(-60, 1.5, 600);
            recording.transmitter(-48, 1.5, 600);
        });

        assertEquals(detection.tracks().size(), 2);
        assertTrue(detection.simultaneousTracks());
    }

    @Test
    public void testChannelThatIsRarelyVisitedStillHasTracks() {
        TrackDetection single = detect((minute, recording) -> recording.transmitter(-60, 2, 20));

        assertEquals(single.tracks().size(), 1);
        assertFalse(single.simultaneousTracks());
        assertTrue(single.windowMinutes() > 1);

        TrackDetection two = detect((minute, recording) -> {
            recording.transmitter(-60, 2, 20);
            recording.transmitter(-40, 2, 20);
        });

        assertEquals(two.tracks().size(), 2);
        assertTrue(two.simultaneousTracks());
    }

    @Test
    public void testMinutesWithoutFrames() {
        TrackDetection detection = detect((minute, recording) -> {
            if (minute % 3 == 0) {
                recording.transmitter(-60, 2, 60);
                recording.transmitter(-40, 2, 60);
            }
        });

        assertEquals(detection.tracks().size(), 2);
        assertTrue(detection.simultaneousTracks());
    }

    @Test
    public void testTooFewFramesHaveNoTracks() {
        TrackDetection detection = detect((minute, recording) -> {
            if (minute % 10 == 0) {
                recording.transmitter(-60, 2, 1);
            }
        });

        assertTrue(detection.tracks().isEmpty());
    }

    @Test
    public void testDriftingSignalIsOneTrack() {
        TrackDetection detection = detect((minute, recording) ->
                recording.transmitter(-55 - 15.0 * minute / EIGHT_HOURS, 2, 600));

        assertEquals(detection.tracks().size(), 1);
        assertFalse(detection.simultaneousTracks());
        assertTrue(detection.tracks().get(0).minSignal() <= -70);
        assertTrue(detection.tracks().get(0).maxSignal() >= -55);
    }

    @Test
    public void testSignalThatMovesToAnotherStrengthIsNotSimultaneous() {
        TrackDetection detection = detect((minute, recording) ->
                recording.transmitter(minute < 240 ? -60 : -45, 2, 600));

        assertEquals(detection.tracks().size(), 2);
        assertFalse(detection.simultaneousTracks());
        assertEquals(detection.tracks().get(0).centerline(), -60);
        assertEquals(detection.tracks().get(0).end(), START.plusMinutes(239));
        assertEquals(detection.tracks().get(1).centerline(), -45);
        assertEquals(detection.tracks().get(1).start(), START.plusMinutes(240));
    }

    @Test
    public void testSignalThatMovesOnChannelThatIsRarelyVisitedIsNotSimultaneous() {
        TrackDetection detection = detect((minute, recording) ->
                recording.transmitter(minute < 247 ? -60 : -45, 2, 20));

        assertEquals(detection.tracks().size(), 2);
        assertFalse(detection.simultaneousTracks());
    }

    @Test
    public void testSignalThatMovesBackAndForthIsNotSimultaneous() {
        TrackDetection detection = detect((minute, recording) ->
                recording.transmitter((minute / 40) % 2 == 0 ? -60 : -45, 2, 600));

        assertEquals(detection.tracks().size(), 2);
        assertFalse(detection.simultaneousTracks());
    }

    @Test
    public void testSignalThatReturnsContinuesItsTrack() {
        TrackDetection detection = detect((minute, recording) ->
                recording.transmitter(minute >= 200 && minute < 260 ? -45 : -60, 2, 600));

        assertEquals(detection.tracks().size(), 2);
        assertEquals(detection.tracks().get(0).centerline(), -60);
        assertEquals(detection.tracks().get(0).end(), START.plusMinutes(EIGHT_HOURS - 1));
    }

    @Test
    public void testTrackHasPeriodForEveryTimeItsSignalWasThere() {
        TrackDetection detection = detect((minute, recording) ->
                recording.transmitter(minute >= 200 && minute < 260 ? -45 : -60, 2, 600));

        Track returning = detection.tracks().get(0);
        assertEquals(returning.periods().size(), 2);
        assertEquals(returning.periods().get(0).start(), START);
        assertEquals(returning.periods().get(0).end(), START.plusMinutes(199));
        assertEquals(returning.periods().get(1).start(), START.plusMinutes(260));
        assertEquals(returning.periods().get(1).end(), START.plusMinutes(EIGHT_HOURS - 1));

        Track between = detection.tracks().get(1);
        assertEquals(between.periods().size(), 1);
        assertEquals(between.periods().get(0).start(), START.plusMinutes(200));
        assertEquals(between.periods().get(0).end(), START.plusMinutes(259));
    }

    @Test
    public void testSteadyTrackHasOnePeriod() {
        TrackDetection detection = detect((minute, recording) -> recording.transmitter(-60, 2, 600));

        Track track = detection.tracks().get(0);
        assertEquals(track.periods().size(), 1);
        assertEquals(track.periods().get(0).start(), track.start());
        assertEquals(track.periods().get(0).end(), track.end());
    }

    @Test
    public void testPauseInRecordingEndsPeriod() {
        TrackDetection detection = detect((minute, recording) -> {
            if (minute < 200 || minute >= 260) {
                recording.transmitter(-60, 2, 600);
            }
        });

        assertEquals(detection.tracks().size(), 1);
        assertEquals(detection.tracks().get(0).periods().size(), 2);
        assertEquals(detection.tracks().get(0).periods().get(0).end(), START.plusMinutes(199));
        assertEquals(detection.tracks().get(0).periods().get(1).start(), START.plusMinutes(260));
    }

    @Test
    public void testFewFramesAtOneSignalStrengthAreNoTrack() {
        Scene scene = (minute, recording) -> {
            recording.transmitter(-27, 1, 22);
            recording.transmitter(-60, 0, 1);
        };

        TrackDetection detection = detect(scene);
        assertEquals(detection.tracks().size(), 1);
        assertEquals(detection.tracks().get(0).centerline(), -27);
        assertFalse(detection.raisesAlert());

        TrackDetection lower = detect(EIGHT_HOURS, TrackDetectorConfig.create(4, 4, 10), scene);
        assertEquals(lower.tracks().size(), 2);
        assertTrue(lower.simultaneousTracks());
    }

    @Test
    public void testFewFramesNextToSignalThatChangesItsStrengthRaiseNoAlert() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter((minute / 60) % 2 == 0 ? -27 : -38, 1, 22);
            recording.transmitter(-60, 0, 1);
        });

        assertEquals(detection.tracks().size(), 2);
        assertEquals(detection.tracksAtSameTime(), 0);
        assertFalse(detection.raisesAlert());
    }

    @Test
    public void testWeakerSecondTransmitterIsStillATrack() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter(-27, 1, 22);
            recording.transmitter(-60, 1, 8);
        });

        assertEquals(detection.tracks().size(), 2);
        assertEquals(detection.tracksAtSameTime(), 2);
    }

    @Test
    public void testTracksAtSameTimeLeavesOutTracksOfSignalThatChangesItsStrength() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter((minute / 60) % 2 == 0 ? -27 : -38, 1, 600);
            recording.transmitter(-70, 1, 600);
        });

        assertEquals(detection.tracks().size(), 3);
        assertTrue(detection.tracks().stream().allMatch(Track::simultaneous));
        assertEquals(detection.tracksAtSameTime(), 2);
    }

    @Test
    public void testThreeTransmittersAreThreeTracksAtSameTime() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter(-30, 1, 600);
            recording.transmitter(-50, 1, 600);
            recording.transmitter(-70, 1, 600);
        });

        assertEquals(detection.tracksAtSameTime(), 3);
    }

    @Test
    public void testNoTracksAtSameTime() {
        assertEquals(detect((minute, recording) -> recording.transmitter(-60, 2, 600)).tracksAtSameTime(), 0);
    }

    @Test
    public void testSignalSplitBetweenTwoStrengthsRaisesNoAlert() {
        TrackDetection detection = detect((minute, recording) -> {
            boolean split = minute >= 200 && minute < 260;
            recording.transmitter(-50, 1, split ? 360 : 600);
            if (split) {
                recording.transmitter(-78, 1, 240);
            }
        });

        assertEquals(detection.tracks().size(), 2);
        assertTrue(detection.splitSignal());
        assertEquals(detection.tracksAtSameTime(), 0);
        assertFalse(detection.raisesAlert());
        assertTrue(detection.tracks().stream().noneMatch(Track::simultaneous));
    }

    @Test
    public void testSignalSplitOnChannelThatIsRarelyVisitedRaisesNoAlert() {
        TrackDetection detection = detect((minute, recording) -> {
            boolean split = minute >= 200 && minute < 260;
            recording.transmitter(-50, 1, split ? 12 : 20);
            if (split) {
                recording.transmitter(-78, 1, 8);
            }
        });

        assertEquals(detection.tracks().size(), 2);
        assertTrue(detection.splitSignal());
        assertFalse(detection.raisesAlert());
    }

    @Test
    public void testSecondTransmitterAddsFramesAndIsNoSplitSignal() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter(-50, 1, 600);
            if (minute >= 200 && minute < 260) {
                recording.transmitter(-78, 1, 240);
            }
        });

        assertEquals(detection.tracks().size(), 2);
        assertFalse(detection.splitSignal());
        assertEquals(detection.tracksAtSameTime(), 2);
        assertTrue(detection.raisesAlert());
    }

    @Test
    public void testSecondTransmitterWhileFirstLosesFewFramesIsNoSplitSignal() {
        TrackDetection detection = detect((minute, recording) -> {
            boolean second = minute >= 200 && minute < 260;
            recording.transmitter(-50, 1, second ? 540 : 600);
            if (second) {
                recording.transmitter(-78, 1, 240);
            }
        });

        assertFalse(detection.splitSignal());
        assertTrue(detection.raisesAlert());
    }

    @Test
    public void testSplitSignalThatWasNeverAloneRaisesAlert() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter(-50, 1, 360);
            recording.transmitter(-78, 1, 240);
        });

        assertFalse(detection.splitSignal());
        assertTrue(detection.raisesAlert());
    }

    @Test
    public void testSplitSignalNoLargerThanUsualChangesOfFramesRaisesAlert() {
        TrackDetection detection = detect((minute, recording) -> {
            int frames = (minute / 10) % 2 == 0 ? 10 : 30;
            boolean split = minute >= 200 && minute < 260;
            recording.transmitter(-50, 1, split ? frames * 7 / 10 : frames);
            if (split) {
                recording.transmitter(-78, 1, frames * 3 / 10);
            }
        });

        assertFalse(detection.splitSignal());
        assertTrue(detection.raisesAlert());
    }

    @Test
    public void testSignalSplitBetweenThreeStrengthsRaisesAlert() {
        TrackDetection detection = detect((minute, recording) -> {
            boolean split = minute >= 200 && minute < 260;
            recording.transmitter(-50, 1, split ? 300 : 600);
            if (split) {
                recording.transmitter(-65, 1, 150);
                recording.transmitter(-80, 1, 150);
            }
        });

        assertEquals(detection.tracks().size(), 3);
        assertTrue(detection.raisesAlert());
    }

    @Test
    public void testShortBurstIsNoTrack() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter(-60, 2, 600);
            if (minute == 100) {
                recording.transmitter(-40, 1, 200);
            }
        });

        assertEquals(detection.tracks().size(), 1);
        assertFalse(detection.simultaneousTracks());
    }

    @Test
    public void testMinimumDuration() {
        Scene scene = (minute, recording) -> {
            recording.transmitter(-60, 2, 600);
            if (minute >= 200 && minute < 220) {
                recording.transmitter(-40, 2, 600);
            }
        };

        TrackDetection shorter = detect(EIGHT_HOURS, TrackDetectorConfig.create(10, 4, 20), scene);
        assertEquals(shorter.tracks().size(), 2);
        assertTrue(shorter.simultaneousTracks());
        assertEquals(shorter.tracks().get(1).start(), START.plusMinutes(200));
        assertEquals(shorter.tracks().get(1).end(), START.plusMinutes(219));

        TrackDetection longer = detect(EIGHT_HOURS, TrackDetectorConfig.create(10, 4, 21), scene);
        assertEquals(longer.tracks().size(), 1);
        assertFalse(longer.simultaneousTracks());
    }

    @Test
    public void testSecondTransmitterThatComesAndGoesIsNotSimultaneous() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter(-60, 2, 600);
            if ((minute / 5) % 2 == 0) {
                recording.transmitter(-40, 2, 600);
            }
        });

        assertEquals(detection.tracks().size(), 2);
        assertFalse(detection.simultaneousTracks());
    }

    @Test
    public void testSecondTransmitterThatPausesBrieflyIsSimultaneous() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter(-60, 2, 600);
            if (minute % 10 != 9) {
                recording.transmitter(-40, 2, 600);
            }
        });

        assertEquals(detection.tracks().size(), 2);
        assertTrue(detection.simultaneousTracks());
    }

    @Test
    public void testSecondTransmitterThatChangesSignalStrengthIsSimultaneous() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter(-60, 2, 600);
            recording.transmitter((minute / 5) % 2 == 0 ? -40 : -20, 2, 600);
        });

        assertEquals(detection.tracks().size(), 3);
        assertTrue(detection.tracks().stream().allMatch(Track::simultaneous));
    }

    @Test
    public void testFloodDoesNotHideAccessPoint() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter(-60, 2, 600);
            if (minute >= 360) {
                recording.transmitter(-40, 2, 12000);
            }
        });

        assertEquals(detection.tracks().size(), 2);
        assertTrue(detection.simultaneousTracks());
        assertEquals(detection.tracks().get(0).end(), START.plusMinutes(EIGHT_HOURS - 1));
    }

    @Test
    public void testFloodDoesNotHideAccessPointOnChannelThatIsRarelyVisited() {
        TrackDetection detection = detect((minute, recording) -> {
            recording.transmitter(-60, 2, 20);
            if (minute >= 360) {
                recording.transmitter(-40, 2, 400);
            }
        });

        assertEquals(detection.tracks().size(), 2);
        assertTrue(detection.simultaneousTracks());
    }

    @Test
    public void testFrameThreshold() {
        Scene scene = (minute, recording) -> {
            recording.transmitter(-60, 2, 600);
            recording.transmitter(-40, 2, 30);
        };

        assertEquals(detect(EIGHT_HOURS, TrackDetectorConfig.create(10, 4, 10), scene).tracks().size(), 1);

        TrackDetection lower = detect(EIGHT_HOURS, TrackDetectorConfig.create(2, 4, 10), scene);
        assertEquals(lower.tracks().size(), 2);
        assertTrue(lower.simultaneousTracks());
    }

    @Test
    public void testGapThreshold() {
        Scene scene = (minute, recording) -> {
            recording.transmitter(-60, 0.5, 600);
            recording.transmitter(-50, 0.5, 600);
        };

        TrackDetection separate = detect(EIGHT_HOURS, TrackDetectorConfig.create(10, 4, 10), scene);
        assertEquals(separate.tracks().size(), 2);
        assertTrue(separate.simultaneousTracks());

        TrackDetection merged = detect(EIGHT_HOURS, TrackDetectorConfig.create(10, 9, 10), scene);
        assertEquals(merged.tracks().size(), 1);
        assertFalse(merged.simultaneousTracks());
        assertEquals(merged.tracks().get(0).minSignal(), -61);
        assertEquals(merged.tracks().get(0).maxSignal(), -49);
    }

    @Test
    public void testSignalAtEdgeOfRange() {
        TrackDetection strong = detect((minute, recording) -> recording.transmitter(-2, 1, 600));
        assertEquals(strong.tracks().size(), 1);
        assertEquals(strong.tracks().get(0).maxSignal(), -1);

        TrackDetection weak = detect((minute, recording) -> recording.transmitter(-99, 1, 600));
        assertEquals(weak.tracks().size(), 1);
        assertEquals(weak.tracks().get(0).minSignal(), -100);
    }

    @Test
    public void testPauseInRecordingDoesNotConnectTracks() {
        TrackDetection detection = detect(EIGHT_HOURS, TrackDetectorConfig.create(10, 4, 2), (minute, recording) -> {
            if (minute < 100) {
                recording.transmitter(-60, 2, 600);
            } else if (minute >= 220) {
                recording.transmitter(-40, 2, 600);
            }

            if (minute == 99) {
                recording.transmitter(-40, 2, 600);
            }
            if (minute == 220) {
                recording.transmitter(-60, 2, 600);
            }
        });

        assertEquals(detection.tracks().size(), 2);
        assertFalse(detection.simultaneousTracks());
    }

    @Test
    public void testNumberOfTracksIsLimited() {
        /*
         * The first two minutes put a signal on every second signal strength, which is one track each. The third
         * minute has its signals between those, and one of them has no track left to continue.
         */
        TrackDetection detection = detect(EIGHT_HOURS, TrackDetectorConfig.create(10, 0, 1), (minute, recording) -> {
            int[] first = {-100, -98, -99};
            int[] step = {4, 4, 2};
            for (int signal = first[minute % 3]; signal <= -1; signal += step[minute % 3]) {
                recording.transmitter(signal, 0, 30);
            }
        });

        assertTrue(detection.limited());
        assertTrue(detection.raisesAlert());
        assertTrue(detection.tracks().size() <= TrackDetector.MAXIMUM_TRACKS);
    }

    @Test
    public void testTransmittersAreTrackedAfterMaximumNumberOfTracks() {
        TrackDetection detection = detect(EIGHT_HOURS, TrackDetectorConfig.create(10, 0, 10), (minute, recording) -> {
            if (minute >= 3) {
                recording.transmitter(-60, 1, 600);
                recording.transmitter(-40, 1, 600);
                return;
            }

            int[] first = {-100, -98, -99};
            int[] step = {4, 4, 2};
            for (int signal = first[minute]; signal <= -1; signal += step[minute]) {
                recording.transmitter(signal, 0, 30);
            }
        });

        assertTrue(detection.limited());
        assertTrue(detection.simultaneousTracks());
    }

    @Test
    public void testChartAxisMaps() {
        List<SignalTrackHistogramEntry> signals = List.of(
                SignalTrackHistogramEntry.create(START.plusMinutes(1), -60, 5),
                SignalTrackHistogramEntry.create(START, -100, 2),
                SignalTrackHistogramEntry.create(START, -1, 3),
                SignalTrackHistogramEntry.create(START.plusMinutes(1), -61, 7)
        );

        TrackDetector.TrackDetectorHeatmapData heatmap = TrackDetector.toChartAxisMaps(signals);

        assertEquals(heatmap.y(), List.of(START, START.plusMinutes(1)));
        assertEquals(heatmap.z().get(0).size(), 100);
        assertEquals((long) heatmap.z().get(0).get(0), 2);
        assertEquals((long) heatmap.z().get(0).get(99), 3);
        assertEquals((long) heatmap.z().get(1).get(39), 7);
        assertEquals((long) heatmap.z().get(1).get(40), 5);
    }

}
