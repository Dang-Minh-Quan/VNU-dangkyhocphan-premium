-- Sample once per second with psql or DBeaver on the benchmark database.
-- Database counters are cumulative. Compare deltas over the measurement window.
WITH sessions AS (
    SELECT count(*) AS clients,
           count(*) FILTER (WHERE state = 'active') AS active,
           count(*) FILTER (WHERE state = 'idle in transaction') AS idle_in_tx,
           count(*) FILTER (WHERE wait_event_type = 'Lock') AS waiting_lock,
           max(clock_timestamp() - xact_start) AS oldest_tx
    FROM pg_stat_activity
    WHERE datname = current_database() AND backend_type = 'client backend'
      AND pid <> pg_backend_pid()
)
SELECT clock_timestamp() AS sampled_at, sessions.*, d.xact_commit, d.xact_rollback,
       d.blks_hit, d.blks_read, d.deadlocks, d.temp_bytes, d.stats_reset
FROM sessions CROSS JOIN pg_stat_database d
WHERE d.datname = current_database();
