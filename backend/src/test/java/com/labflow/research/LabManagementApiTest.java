package com.labflow.research;

import com.jayway.jsonpath.JsonPath;
import com.labflow.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LabManagementApiTest extends ApiTestSupport {
    private static final String LABS = "/api/v1/labs";
    private static final String PI = "pi";
    private static final String LEADER = "leader";

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void administratorCreatesAndAppointsWithoutAcquiringMembershipAccess() throws Exception {
        String admin = loginAsAdmin();
        String pi = login(PI, DEMO_PASSWORD);
        String code = uniqueUsername("verify-");
        long lab = createLab(admin, code);
        postJsonWithToken(LABS, Map.of("code", code.toUpperCase(Locale.ROOT), "name", "重复编码"), admin)
                .andExpect(status().isConflict());
        postJsonWithToken(LABS, Map.of("code", "INVALID CODE", "name", "非法编码"), admin)
                .andExpect(status().isBadRequest());
        postJsonWithToken(LABS, Map.of("code", code, "name", "越权登记"), pi)
                .andExpect(status().isForbidden());

        getWithToken(LABS + "/administration", admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id == " + lab + ")].name").value("测试实验室"));
        getWithToken(LABS + "/administration", pi).andExpect(status().isForbidden());
        getWithToken(LABS + "/" + lab, pi).andExpect(status().isNotFound());
        getWithToken(LABS + "/" + lab + "/members", admin).andExpect(status().isForbidden());
        getWithToken(LABS + "/" + lab + "/members", pi).andExpect(status().isForbidden());

        long piId = userId(PI);
        appointment(lab, userId(RESEARCHER_USERNAME), admin).andExpect(status().isConflict());
        appointment(lab, piId, pi).andExpect(status().isForbidden());
        getWithToken(LABS + "/" + lab + "/member-candidates?forAppointment=true&username=PI", admin)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(piId));
        getWithToken(LABS + "/" + lab + "/member-candidates?forAppointment=true&username=", admin)
                .andExpect(status().isBadRequest());
        appointment(lab, piId, admin).andExpect(status().isOk());
        appointment(lab, piId, admin).andExpect(status().isOk());

        getWithToken(LABS + "/" + lab, pi).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.description").value("实验室简介"));
        getWithToken(LABS + "/" + lab + "/pis", admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].userId").value(piId));
        getWithToken(LABS + "/managed", pi).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id == " + lab + ")].name").value("测试实验室"));
        assertThat(jdbc.queryForObject("""
                select count(*) from audit_events where action = 'lab.appointPi' and target_id = ?
                """, Long.class, String.valueOf(lab))).isEqualTo(1L);
    }

    @Test
    void deletionRequiresExplicitRevocationOfAllPiAppointments() throws Exception {
        String admin = loginAsAdmin();
        String username = uniqueUsername("appointed");
        postJsonWithToken("/api/v1/admin/users", Map.of("username", username, "password", DEMO_PASSWORD,
                "roles", List.of("PI")), admin).andExpect(status().isCreated());
        long id = userId(username);
        long first = createLab(admin, uniqueUsername("multi-"));
        long second = createLab(admin, uniqueUsername("sole-"));
        appointment(first, userId(PI), admin).andExpect(status().isOk());
        appointment(first, id, admin).andExpect(status().isOk());
        String token = login(username, DEMO_PASSWORD);
        String account = "/api/v1/admin/users/" + id;

        // 即使有其他 PI，也必须先通过任免接口解除本人的职责。
        mockMvc.perform(delete(account).header("Authorization", "Bearer " + admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("PI")));
        getWithToken(LABS + "/" + first + "/members", token).andExpect(status().isOk());
        appointment(second, id, admin).andExpect(status().isOk());
        mockMvc.perform(delete(LABS + "/" + first + "/pi/" + id).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete(account).header("Authorization", "Bearer " + admin))
                .andExpect(status().isConflict());
        getWithToken(LABS + "/" + second + "/members", token).andExpect(status().isOk());

        mockMvc.perform(delete(LABS + "/" + second + "/pi/" + id).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete(account).header("Authorization", "Bearer " + admin))
                .andExpect(status().isNoContent());
        getWithToken("/api/v1/me", token).andExpect(status().isUnauthorized());
    }

    @Test
    void administratorCanRevokeLastPiAndOldTokenLosesManagementScopeImmediately() throws Exception {
        String admin = loginAsAdmin();
        String pi = login(PI, DEMO_PASSWORD);
        long lab = createLab(admin, uniqueUsername("verify-"));
        long otherLab = createLab(admin, uniqueUsername("verify-"));
        long piId = userId(PI);
        appointment(lab, piId, admin).andExpect(status().isOk());
        appointment(otherLab, piId, admin).andExpect(status().isOk());
        getWithToken(LABS + "/" + lab + "/members", pi).andExpect(status().isOk());
        var joinedAt = jdbc.queryForObject(
                "select joined_at from lab_members where lab_id = ? and user_id = ?",
                java.time.OffsetDateTime.class, lab, piId);

        mockMvc.perform(delete(LABS + "/" + lab + "/pi/" + piId)
                .header("Authorization", "Bearer " + pi)).andExpect(status().isForbidden());
        mockMvc.perform(delete(LABS + "/" + lab + "/pi/" + piId)
                .header("Authorization", "Bearer " + admin)).andExpect(status().isNoContent());
        mockMvc.perform(delete(LABS + "/" + lab + "/pi/" + piId)
                .header("Authorization", "Bearer " + admin)).andExpect(status().isNoContent());

        getWithToken(LABS + "/" + lab + "/pis", admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        getWithToken(LABS + "/" + lab + "/members", pi).andExpect(status().isForbidden());
        putMember(lab, userId(RESEARCHER_USERNAME), pi).andExpect(status().isForbidden());
        getWithToken(LABS + "/" + lab, pi).andExpect(status().isOk());
        getWithToken(LABS + "/" + otherLab + "/members", pi).andExpect(status().isOk());
        getWithToken(LABS + "/managed", pi).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id == " + lab + ")]").isEmpty());
        assertThat(jdbc.queryForObject("""
                select member_type from lab_members where lab_id = ? and user_id = ? and active = true
                """, String.class, lab, piId)).isEqualTo("MEMBER");
        assertThat(jdbc.queryForObject("select joined_at from lab_members where lab_id = ? and user_id = ?",
                java.time.OffsetDateTime.class, lab, piId)).isEqualTo(joinedAt);
        assertThat(jdbc.queryForObject("""
                select count(*) from audit_events where action = 'lab.revokePi' and target_id = ?
                """, Long.class, String.valueOf(lab))).isEqualTo(1L);
        appointment(lab, piId, admin).andExpect(status().isOk());
        getWithToken(LABS + "/" + lab + "/members", pi).andExpect(status().isOk());
    }

    @Test
    void appointedPiAddsRemovesAndReactivatesMembersWithinTheirLab() throws Exception {
        String admin = loginAsAdmin();
        String pi = login(PI, DEMO_PASSWORD);
        long lab = createLab(admin, uniqueUsername("verify-"));
        long otherLab = createLab(admin, uniqueUsername("verify-"));
        long piId = userId(PI);
        appointment(lab, piId, admin).andExpect(status().isOk());
        String username = uniqueUsername("labmember");
        long member = registerUser(username);
        String memberToken = login(username, "Passw0rd1");

        getWithToken(LABS + "/" + otherLab + "/members", pi).andExpect(status().isForbidden());
        getWithToken(LABS + "/" + otherLab + "/member-candidates?username=" + username, pi)
                .andExpect(status().isForbidden());
        putMember(otherLab, member, pi).andExpect(status().isForbidden());
        deleteMember(otherLab, member, pi).andExpect(status().isForbidden());
        putMember(lab, member, memberToken).andExpect(status().isForbidden());
        getWithToken(LABS + "/" + lab + "/member-candidates?username=" + username, pi)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(member));

        putMember(lab, member, pi).andExpect(status().isOk());
        putMember(lab, member, pi).andExpect(status().isOk());
        putMember(lab, piId, pi).andExpect(status().isOk());
        getWithToken(LABS + "/" + lab + "/members", pi).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.username == '" + username + "')].memberType").value("MEMBER"))
                .andExpect(jsonPath("$.data[?(@.username == '" + PI + "')].memberType").value("PI"));
        getWithToken(LABS + "/" + lab, memberToken).andExpect(status().isOk());
        getWithToken(LABS + "/" + lab + "/members", memberToken).andExpect(status().isForbidden());

        deleteMember(lab, piId, pi).andExpect(status().isConflict());
        deleteMember(lab, member, pi).andExpect(status().isNoContent());
        getWithToken(LABS + "/" + lab, memberToken).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select active from lab_members where lab_id = ? and user_id = ?",
                Boolean.class, lab, member)).isFalse();
        putMember(lab, member, pi).andExpect(status().isOk());
        getWithToken(LABS + "/" + lab, memberToken).andExpect(status().isOk());
    }

    @Test
    void piCannotRemoveAnActiveProjectLeaderFromTheirLab() throws Exception {
        String admin = loginAsAdmin();
        String pi = login(PI, DEMO_PASSWORD);
        long lab = createLab(admin, uniqueUsername("verify-"));
        long leader = userId(LEADER);
        appointment(lab, userId(PI), admin).andExpect(status().isOk());
        putMember(lab, leader, pi).andExpect(status().isOk());

        postJsonWithToken("/api/v1/projects", Map.of("labId", lab, "name", "成员交接测试"),
                login(LEADER, DEMO_PASSWORD)).andExpect(status().isCreated());

        deleteMember(lab, leader, pi).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONFLICT"));
        assertThat(jdbc.queryForObject("select active from lab_members where lab_id = ? and user_id = ?",
                Boolean.class, lab, leader)).isTrue();
    }

    private long createLab(String admin, String code) throws Exception {
        MvcResult result = postJsonWithToken(LABS,
                Map.of("code", code, "name", "测试实验室", "description", "实验室简介"), admin)
                .andExpect(status().isCreated()).andReturn();
        Number id = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return id.longValue();
    }

    private long userId(String username) {
        return jdbc.queryForObject("select id from users where username = ?", Long.class, username);
    }

    private ResultActions appointment(long lab, long user, String token) throws Exception {
        return mockMvc.perform(patch(LABS + "/" + lab + "/pi")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("userId", user))));
    }

    private ResultActions putMember(long lab, long user, String token) throws Exception {
        return mockMvc.perform(put(LABS + "/" + lab + "/members/" + user)
                .header("Authorization", "Bearer " + token));
    }

    private ResultActions deleteMember(long lab, long user, String token) throws Exception {
        return mockMvc.perform(delete(LABS + "/" + lab + "/members/" + user)
                .header("Authorization", "Bearer " + token));
    }
}
