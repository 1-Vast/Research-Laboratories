package com.labflow.research.infrastructure.persistence;

import com.labflow.research.domain.repository.UserDirectory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 在科研业务的写事务内锁定账号，避免依赖身份模块的实体。 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class UserDirectoryAdapter implements UserDirectory {

    private final JdbcTemplate jdbc;

    public UserDirectoryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean lockEnabledUser(Long userId) {
        return userId != null && !jdbc.queryForList("""
                select id from users where id = ? and enabled = true and deleted_at is null for update
                """, Long.class, userId).isEmpty();
    }
}
