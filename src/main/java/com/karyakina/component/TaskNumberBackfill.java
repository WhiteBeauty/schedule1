package com.karyakina.component;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(0)
public class TaskNumberBackfill implements ApplicationRunner {
    private final JdbcTemplate jdbc;

    public TaskNumberBackfill(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        jdbc.execute("lock table support_task in share row exclusive mode");
        jdbc.update("""
                update support_task
                set completion_due_at = start_time + case
                    when duration_months is not null then duration_months * interval '1 month'
                    else duration_minutes * interval '1 minute'
                end
                where status = 'DONE' and completion_due_at is null and start_time is not null
                """);
        jdbc.update("""
                with numbered as materialized (
                    select id, nextval('task_public_number_seq') as public_number
                    from (select id from support_task where number is null order by id) as old_tasks
                )
                update support_task as task set number = numbered.public_number
                from numbered where task.id = numbered.id
                """);
    }
}
