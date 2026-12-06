package app.nzyme.core.detection.alerts;

import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

/*
 * When the data that is being looked at was recorded. Alerts raised while a late tap report is stored, or while a
 * detector runs over a time that has passed, are dated with this time instead of the current time.
 */
public class ObservationTime {

    private record Scope(DateTime at, @Nullable DateTime since) { }

    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

    public static DateTime now() {
        Scope scope = CURRENT.get();
        return scope == null ? DateTime.now() : scope.at();
    }

    /*
     * The time that was looked at before this one, by a detector that goes over a time that has passed in steps.
     * An alert that it raised then and raises again was raised for the whole step.
     */
    @Nullable
    public static DateTime since() {
        Scope scope = CURRENT.get();
        return scope == null ? null : scope.since();
    }

    public static void runAt(DateTime observedAt, Runnable work) {
        run(new Scope(observedAt, null), work);
    }

    public static void runAt(DateTime observedAt, DateTime since, Runnable work) {
        run(new Scope(observedAt, since), work);
    }

    // For work that is handed to another thread and has to keep the time of the thread that handed it over.
    public static Runnable keep(Runnable work) {
        Scope scope = CURRENT.get();
        return scope == null ? work : () -> run(scope, work);
    }

    private static void run(Scope scope, Runnable work) {
        Scope previous = CURRENT.get();
        CURRENT.set(scope);
        try {
            work.run();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

}
