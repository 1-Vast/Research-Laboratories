package com.labflow.research.infrastructure.persistence;

import com.labflow.research.domain.repository.LabManagementRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class LabManagementRepositoryAdapter implements LabManagementRepository {
    private static final RowMapper<LabDetails> LAB_MAPPER = (rs, row) ->
            new LabDetails(rs.getLong("id"), rs.getString("code"), rs.getString("name"), rs.getString("description"));

    private static final String PI_ROLE = """
            exists (select 1 from user_roles ur join roles r on r.id = ur.role_id
                    where ur.user_id = u.id and r.code = 'PI')
            """;

    private final JdbcTemplate jdbc;

    public LabManagementRepositoryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Long create(String code, String name, String description, Instant now) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    insert into labs (code, name, description, created_at, updated_at)
                    values (?, ?, ?, ?, ?)
                    """, new String[]{"id"});
            statement.setString(1, code);
            statement.setString(2, name);
            statement.setString(3, description);
            statement.setTimestamp(4, Timestamp.from(now));
            statement.setTimestamp(5, Timestamp.from(now));
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    @Override
    public List<LabDetails> findAll() {
        return jdbc.query("select id, code, name, description from labs where enabled = true order by code",
                LAB_MAPPER);
    }

    @Override
    public Optional<LabDetails> findMemberLab(Long labId, Long userId) {
        return jdbc.query("""
                select l.id, l.code, l.name, l.description
                from labs l join lab_members m on m.lab_id = l.id
                where l.id = ? and l.enabled = true and m.user_id = ? and m.active = true
                """, LAB_MAPPER, labId, userId).stream().findFirst();
    }

    @Override
    public List<LabMember> findMembers(Long labId, boolean piOnly) {
        String sql = """
                select m.user_id, u.username, u.display_name, m.member_type, u.enabled, m.joined_at
                from lab_members m join users u on u.id = m.user_id
                where m.lab_id = ? and m.active = true
                """ + (piOnly ? " and m.member_type = 'PI'" : "") + " order by u.username";
        return jdbc.query(sql, (rs, row) -> new LabMember(rs.getLong("user_id"), rs.getString("username"),
                rs.getString("display_name"), rs.getString("member_type"), rs.getBoolean("enabled"),
                rs.getTimestamp("joined_at").toInstant()), labId);
    }

    @Override
    public Optional<Long> findEnabledUserId(String username, boolean piOnly) {
        String sql = "select u.id from users u where u.username = ? and u.enabled = true"
                + (piOnly ? " and " + PI_ROLE : "");
        return jdbc.queryForList(sql, Long.class, username).stream().findFirst();
    }

    @Override
    public boolean hasPiRole(Long userId) {
        return !jdbc.queryForList("select u.id from users u where u.id = ? and " + PI_ROLE,
                Long.class, userId).isEmpty();
    }

    @Override
    public Optional<String> findActiveMemberType(Long labId, Long userId) {
        return jdbc.queryForList("""
                select member_type from lab_members where lab_id = ? and user_id = ? and active = true
                """, String.class, labId, userId).stream().findFirst();
    }

    @Override
    public void saveMember(Long labId, Long userId, String type, Instant now) {
        if (findActiveMemberType(labId, userId).isEmpty()) {
            deactivateProjectMemberships(labId, userId);
        }
        int updated = jdbc.update("""
                update lab_members set member_type = ?, active = true,
                    joined_at = case when active = true then joined_at else ? end
                where lab_id = ? and user_id = ?
                """, type, Timestamp.from(now), labId, userId);
        if (updated == 0) {
            jdbc.update("""
                    insert into lab_members (lab_id, user_id, member_type, active, joined_at)
                    values (?, ?, ?, true, ?)
                    """, labId, userId, type, Timestamp.from(now));
        }
    }

    @Override
    public boolean revokePi(Long labId, Long userId) {
        return jdbc.update("""
                update lab_members set member_type = 'MEMBER'
                where lab_id = ? and user_id = ? and active = true and member_type = 'PI'
                """, labId, userId) > 0;
    }

    @Override
    public boolean hasCurrentProject(Long labId, Long userId) {
        Long count = jdbc.queryForObject("""
                select count(*)
                from projects p
                where p.lab_id = ? and p.status <> 'ARCHIVED'
                    and (p.leader_id = ? or exists (
                        select 1 from project_members m
                        where m.project_id = p.id and m.user_id = ? and m.active = true))
                """, Long.class, labId, userId, userId);
        return count != null && count > 0;
    }

    @Override
    public void deactivateMember(Long labId, Long userId) {
        jdbc.update("update lab_members set active = false where lab_id = ? and user_id = ?", labId, userId);
        deactivateProjectMemberships(labId, userId);
    }

    @Override
    public boolean leadsUnarchivedProject(Long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from projects where leader_id = ? and status <> 'ARCHIVED')
                """, Boolean.class, userId));
    }

    @Override
    public boolean hasActivePiAppointment(Long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from lab_members where user_id = ? and active = true and member_type = 'PI')
                """, Boolean.class, userId));
    }

    @Override
    public void retireMemberships(Long userId) {
        jdbc.update("update lab_members set active = false where user_id = ? and active = true", userId);
        jdbc.update("update project_members set active = false where user_id = ? and active = true", userId);
    }

    private void deactivateProjectMemberships(Long labId, Long userId) {
        jdbc.update("""
                update project_members set active = false
                where user_id = ? and active = true
                    and project_id in (select id from projects where lab_id = ?)
                """, userId, labId);
    }
}
