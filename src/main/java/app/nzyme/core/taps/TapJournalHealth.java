package app.nzyme.core.taps;

import java.util.Collection;

// What a tap last reported about the journal of reports it could not deliver. Ordered from fine to worst.
public enum TapJournalHealth {

    OK,
    // More than FILLING_PERCENT of the journal is in use.
    FILLING,
    // Reports have been waiting for a while and the oldest one is not getting younger.
    NOT_CATCHING_UP,
    // The tap cannot write its journal and keeps undelivered reports in memory only.
    UNUSABLE,
    // Reports were discarded in the last hour, because the journal was full or a node refused them for good.
    LOSING_REPORTS;

    public static final int FILLING_PERCENT = 80;

    public static TapJournalHealth worstOf(Collection<TapJournalHealth> health) {
        TapJournalHealth worst = OK;
        for (TapJournalHealth h : health) {
            if (h.compareTo(worst) > 0) {
                worst = h;
            }
        }

        return worst;
    }

}
