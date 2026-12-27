package app.nzyme.core.connect;

import app.nzyme.core.connect.ConnectService.ConnectionState;
import app.nzyme.core.connect.ConnectService.Reason;
import app.nzyme.core.connect.ConnectService.ReportFailure;
import app.nzyme.core.connect.ConnectService.Summary;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.joda.time.Duration;
import org.testng.annotations.Test;

import static org.testng.Assert.*;

public class ConnectServiceTest {

    private static final DateTime NOW = new DateTime(2026, 12, 26, 12, 0, DateTimeZone.UTC);

    private static final Duration RAN_JUST_NOW = Duration.standardSeconds(20);
    private static final Duration SILENT = Duration.standardMinutes(3);
    private static final Duration NOT_WAITING = Duration.ZERO;

    private static ReportFailure failure(int minutesAgo, Reason reason) {
        return new ReportFailure(NOW.minusMinutes(minutesAgo).toString(), reason.name(), "0123456789abcdef");
    }

    @Test
    public void testOkWithRecentAcceptedReport() {
        ConnectionState state = ConnectService.judge(NOW.minusSeconds(90), null, RAN_JUST_NOW, NOT_WAITING, NOW);

        assertEquals(state.summary(), Summary.OK);
        assertNull(state.reason());
        assertEquals(state.lastSuccessfulReport(), NOW.minusSeconds(90));
    }

    @Test
    public void testOneFailedReportAfterRecentAcceptedReportIsOk() {
        ConnectionState state = ConnectService.judge(
                NOW.minusSeconds(70), failure(0, Reason.UNREACHABLE), RAN_JUST_NOW, NOT_WAITING, NOW
        );

        assertEquals(state.summary(), Summary.OK);
    }

    @Test
    public void testFailsWithReasonOfRecentFailure() {
        ConnectionState state = ConnectService.judge(
                NOW.minusMinutes(3), failure(0, Reason.UNREACHABLE), RAN_JUST_NOW, NOT_WAITING, NOW
        );

        assertEquals(state.summary(), Summary.FAIL);
        assertEquals(state.reason(), Reason.UNREACHABLE);
        assertEquals(state.lastSuccessfulReport(), NOW.minusMinutes(3));
    }

    @Test
    public void testFailsOnFirstRejectedReportWithoutAcceptedReport() {
        ConnectionState state = ConnectService.judge(
                null, failure(0, Reason.API_KEY_REJECTED), RAN_JUST_NOW, NOT_WAITING, NOW
        );

        assertEquals(state.summary(), Summary.FAIL);
        assertEquals(state.reason(), Reason.API_KEY_REJECTED);
        assertNull(state.lastSuccessfulReport());
    }

    @Test
    public void testPendingBeforeFirstResult() {
        assertEquals(ConnectService.judge(null, null, Duration.ZERO, NOT_WAITING, NOW).summary(), Summary.PENDING);

        ConnectionState state = ConnectService.judge(
                NOW.minusHours(6), null, RAN_JUST_NOW, Duration.standardSeconds(20), NOW
        );

        assertEquals(state.summary(), Summary.PENDING);
        assertEquals(state.lastSuccessfulReport(), NOW.minusHours(6));
    }

    @Test
    public void testPendingAfterDowntimeDespiteOldResults() {
        ConnectionState state = ConnectService.judge(
                NOW.minusHours(6), failure(361, Reason.UNREACHABLE), RAN_JUST_NOW, NOT_WAITING, NOW
        );

        assertEquals(state.summary(), Summary.PENDING);
        assertNull(state.reason());
    }

    @Test
    public void testFailsWhenReporterIsSilent() {
        ConnectionState state = ConnectService.judge(NOW.minusHours(6), null, SILENT, NOT_WAITING, NOW);

        assertEquals(state.summary(), Summary.FAIL);
        assertEquals(state.reason(), Reason.NOT_REPORTING);
    }

    @Test
    public void testFailsWhenReporterRunsWithoutResult() {
        ConnectionState state = ConnectService.judge(null, null, RAN_JUST_NOW, Duration.standardMinutes(3), NOW);

        assertEquals(state.summary(), Summary.FAIL);
        assertEquals(state.reason(), Reason.NOT_REPORTING);
        assertNull(state.lastSuccessfulReport());
    }

    @Test
    public void testAcceptedReportOfAnotherNodeWinsOverReporterWithoutResult() {
        ConnectionState state = ConnectService.judge(
                NOW.minusSeconds(30), null, RAN_JUST_NOW, Duration.standardMinutes(3), NOW
        );

        assertEquals(state.summary(), Summary.OK);
    }

    @Test
    public void testLimitsAreInclusive() {
        Duration limit = ConnectService.STALE_AFTER;

        assertEquals(ConnectService.judge(null, null, limit, limit, NOW).summary(), Summary.PENDING);
        assertEquals(ConnectService.judge(NOW.minus(limit), null, SILENT, NOT_WAITING, NOW).summary(), Summary.OK);
    }

    @Test
    public void testApiKeyFingerprint() {
        String key = "k".repeat(64);

        assertEquals(ConnectService.apiKeyFingerprint(key).length(), 16);
        assertEquals(ConnectService.apiKeyFingerprint(key), ConnectService.apiKeyFingerprint(key));
        assertNotEquals(ConnectService.apiKeyFingerprint(key), ConnectService.apiKeyFingerprint("j".repeat(64)));
        assertFalse(key.contains(ConnectService.apiKeyFingerprint(key)));
    }

}
