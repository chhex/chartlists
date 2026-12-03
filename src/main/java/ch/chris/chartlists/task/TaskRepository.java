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
    private static final String TASK_SELECT = """
            SELECT t.id, t.code, t.name, t.task_type, s.code AS source_code, s.name AS source_name,
                   t.cron, t.enabled,
                   r.started_at AS last_started_at, r.finished_at AS last_finished_at,
                   r.outcome AS last_outcome, r.message AS last_message, r.chart_list_id AS last_list_id
              FROM scheduled_task t
              LEFT JOIN source s ON s.id = t.source_id
              LEFT JOIN LATERAL (
                    SELECT tr.started_at, tr.finished_at, tr.outcome, tr.message, tr.chart_list_id
                      FROM task_run tr
                     WHERE tr.task_id = t.id
                     ORDER BY tr.started_at DESC, tr.id DESC
                     LIMIT 1) r ON true
            """;

    private static final RowMapper<ScheduledTask> TASK_MAPPER = (rs, i) -> new ScheduledTask(
            rs.getLong("id"),
            rs.getString("code"),
            rs.getString("name"),
            rs.getString("task_type"),
            rs.getString("source_code"),
            rs.getString("source_name"),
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
        return jdbc.sql(TASK_SELECT + " ORDER BY t.id").query(TASK_MAPPER).list();
    }

    public Optional<ScheduledTask> findByCode(String code) {
        return jdbc.sql(TASK_SELECT + " WHERE t.code = :code")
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
