package app.nzyme.core.util;

import org.jdbi.v3.core.statement.SqlStatement;

/*
 * The buckets of a histogram, as parts of a statement. Rows get the number of their bucket, so that they are joined
 * to the buckets by equality and the work does not grow with buckets times rows. Buckets are counted in seconds from
 * the first one, which holds in every time zone of the database session.
 *
 * A range with more buckets than any chart shows, like "All Time" that starts in 1970, is cut down to the data.
 */
public class BucketSeries {

    public static final int MAX_BUCKETS = 10_000;

    /*
     * Two common table expressions: "series" with the first and the last bucket, and "buckets" with the number "i"
     * and the start "bucket" of each. The oldest and newest time of the data are scalar expressions.
     */
    public static String of(String oldest, String newest) {
        return "series_range AS (SELECT " +
                "CASE WHEN :series_of_data THEN GREATEST(COALESCE(" + oldest + ", NOW()), COALESCE(" + newest +
                ", NOW()) - make_interval(secs => :bucket_size_s * " + (MAX_BUCKETS - 1) + ")) " +
                "ELSE :tr_from::timestamptz END AS series_from, " +
                "CASE WHEN :series_of_data THEN COALESCE(" + newest + ", NOW()) " +
                "ELSE :tr_to::timestamptz END AS series_to), " +
                "series AS (SELECT date_trunc(:date_trunc, series_from) AS origin, " +
                "floor(EXTRACT(EPOCH FROM (date_trunc(:date_trunc, series_to) - date_trunc(:date_trunc, series_from))) " +
                "/ :bucket_size_s)::int AS last FROM series_range), " +
                "buckets AS (SELECT i, series.origin + make_interval(secs => i * :bucket_size_s) AS bucket " +
                "FROM series CROSS JOIN LATERAL generate_series(0, series.last) AS i) ";
    }

    // The number of the bucket of a time, where "series" is joined.
    public static String numberOf(String time) {
        return "floor(EXTRACT(EPOCH FROM (" + time + " - series.origin)) / :bucket_size_s)::bigint";
    }

    public static <Q extends SqlStatement<Q>> Q bind(Q statement,
                                                     TimeRange timeRange,
                                                     Bucketing.BucketingConfiguration bucketing) {
        long buckets = (timeRange.to().getMillis() - timeRange.from().getMillis()) / bucketing.bucketSizeMs();

        return statement
                .bind("series_of_data", timeRange.isAllTime() || buckets >= MAX_BUCKETS)
                .bind("date_trunc", bucketing.type().getDateTruncName())
                .bind("bucket_size_s", bucketing.bucketSizeMs() / 1000.0);
    }

}
