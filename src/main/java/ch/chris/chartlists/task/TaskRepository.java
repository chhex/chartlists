package ch.chris.chartlists.task;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class TaskRepository {

    /** Task + Quelle + letzter Lauf (LATERAL: pro Task genau der juengste task_run). */
    /** Task + Chart + letzter Lauf (LATERAL: pro Task genau der juengste TASK_RUN). */
    private static final String TASK_SELECT = """
            SELECT T.ID, T.CODE, T.NAME, T.TASK_TYPE, C.CODE AS CHART_CODE, C.NAME AS CHART_NAME,
                   T.CRON, T.ENABLED,
                   R.STARTED_AT AS LAST_STARTED_AT, R.FINISHED_AT AS LAST_FINISHED_AT,
                   R.OUTCOME AS LAST_OUTCOME, R.MESSAGE AS LAST_MESSAGE, R.CHART_LIST_ID AS LAST_LIST_ID
              FROM SCHEDULED_TASK T
              LEFT JOIN CHART C ON C.ID = T.CHART_ID
              LEFT JOIN LATERAL (
                    SELECT TR.STARTED_AT, TR.FINISHED_AT, TR.OUTCOME, TR.MESSAGE, TR.CHART_LIST_ID
                      FROM TASK_RUN TR
                     WHERE TR.TASK_ID = T.ID
                     ORDER BY TR.STARTED_AT DESC, TR.ID DESC
                     LIMIT 1) R ON true
            """;

    private static final RowMapper<ScheduledTask> TASK_MAPPER = (rs, i) -> new ScheduledTask(
            rs.getLong("id"),
            rs.getString("code"),
            rs.getString("name"),
            rs.getString("task_type"),
            rs.getString("CHART_CODE"),
            rs.getString("CHART_NAME"),
            rs.getString("cron"),
            rs.getBoolean("enabled"),
            rs.getObject("last_started_at", OffsetDateTime.class),
            rs.getObject("last_finished_at", OffsetDateTime.class),
            rs.getString("last_outcome"),
            rs.getString("last_message"),
            rs.getObject("last_list_id", Long.class));

    private final JdbcClient jdbc;

    public TaskRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<ScheduledTask> findAll() {
        return jdbc.sql(TASK_SELECT + " ORDER BY T.ID").query(TASK_MAPPER).list();
    }

    public Optional<ScheduledTask> findByCode(String code) {
        return jdbc.sql(TASK_SELECT + " WHERE T.CODE = :code")
                .param("code", code)
                .query(TASK_MAPPER)
                .optional();
    }

    public boolean setEnabled(String code, boolean enabled) {
        return jdbc.sql("UPDATE scheduled_task SET enabled = :enabled WHERE code = :code")
                .param("enabled", enabled)
                .param("code", code)
                .update() > 0;
    }

    public long startRun(long taskId, TaskTrigger trigger) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO task_run (task_id, trigger_type) VALUES (:taskId, :trigger)")
                .param("taskId", taskId)
                .param("trigger", trigger.name())
                .update(keys, "id");
        Number id = keys.getKey();
        if (id == null) {
            throw new IllegalStateException("Keine ID fuer neuen task_run erhalten");
        }
        return id.longValue();
    }

    public void finishRun(long runId, String outcome, String message, Long chartListId) {
        jdbc.sql("""
                        UPDATE task_run
                           SET finished_at = now(), outcome = :outcome, message = :message,
                               chart_list_id = :listId
                         WHERE id = :id
                        """)
                .param("outcome", outcome)
                .param("message", truncate(message, 2000))
                .param("listId", chartListId)
                .param("id", runId)
                .update();
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

}
