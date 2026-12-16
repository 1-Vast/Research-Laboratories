package com.labflow.research;

import com.jayway.jsonpath.JsonPath;
import com.labflow.support.ApiTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Year;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 资源预约接口测试：真实过滤器链 + 真实数据库。
 *
 * <p>核心不是「能约上」，而是这些边界：相邻时段可以连排、重叠必须 409、
 * 取消后时段立刻释放、跨实验室 PI 不能审批别家的预约。</p>
 */
class BookingApiTest extends ApiTestSupport {
    private static final int NEXT_YEAR = Year.now().getValue() + 1;

    private static final String PI = "pi";
    private static final String RESEARCHER_A = "researcher_a";
    private static final String RESEARCHER_B = "researcher_b";

    @Autowired
    private JdbcTemplate jdbc;

    private long labId(String code) {
        return jdbc.queryForObject("select id from labs where code = ?", Long.class, code);
    }

    private long userId(String username) {
        return jdbc.queryForObject("select id from users where username = ?", Long.class, username);
    }

    private String uniqueName(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /** 直接建资源，避免每个用例都先走一遍登记接口（登记已由 ResourceApiTest 覆盖）。 */
    private long newResource(long labId, String name) {
        jdbc.update("insert into lab_resources (lab_id, name, category, description, enabled, version, created_by,"
                        + " created_at, updated_at) values (?, ?, 'WORKSTATION', '测试资源', TRUE, 0, ?,"
                        + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                labId, name, userId(PI));
        return jdbc.queryForObject("select id from lab_resources where lab_id = ? and name = ?",
                Long.class, labId, name);
    }

    private Map<String, Object> bookingBody(long resourceId, String startAt, String endAt) {
        Map<String, Object> body = new HashMap<>();
        body.put("resourceId", resourceId);
        body.put("startAt", startAt);
        body.put("endAt", endAt);
        body.put("purpose", "验证预约时段冲突");
        return body;
    }

    private long book(String token, long resourceId, String startAt, String endAt) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/bookings")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(bookingBody(resourceId, startAt, endAt))))
                .andExpect(status().isCreated())
                .andReturn();
        Number id = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return id.longValue();
    }

    private void approve(String token, long id, String decision, String reason, int version) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("decision", decision);
        body.put("reason", reason);
        body.put("version", version);
        mockMvc.perform(post("/api/v1/bookings/" + id + "/review")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isOk());
    }

    @Test
    void formerLabMemberCannotReceiveNewApprovalButCanCancelExistingBookings() throws Exception {
        String admin = loginAsAdmin();
        String pi = login(PI, DEMO_PASSWORD);
        String researcher = login(RESEARCHER_A, DEMO_PASSWORD);
        String code = uniqueName("VERIFY-BOOK");
        MvcResult registered = postJsonWithToken("/api/v1/labs", Map.of("code", code, "name", code), admin)
                .andExpect(status().isCreated()).andReturn();
        Number lab = JsonPath.read(registered.getResponse().getContentAsString(), "$.data.id");
        long labId = lab.longValue();
        long applicantId = userId(RESEARCHER_A);
        long piId = userId(PI);
        jdbc.update("""
                insert into lab_members (lab_id, user_id, member_type, joined_at)
                values (?, ?, 'PI', current_timestamp), (?, ?, 'MEMBER', current_timestamp)
                """, labId, piId, labId, applicantId);
        long resourceId = newResource(labId, uniqueName("退出预约"));
        long pending = book(researcher, resourceId, NEXT_YEAR + "-04-08T09:00:00Z", NEXT_YEAR + "-04-08T10:00:00Z");
        long approved = book(researcher, resourceId, NEXT_YEAR + "-04-08T10:00:00Z", NEXT_YEAR + "-04-08T11:00:00Z");
        long rejected = book(researcher, resourceId, NEXT_YEAR + "-04-08T11:00:00Z", NEXT_YEAR + "-04-08T12:00:00Z");
        approve(pi, approved, "APPROVE", null, 0);

        mockMvc.perform(delete("/api/v1/labs/" + labId + "/members/" + applicantId)
                        .header("Authorization", "Bearer " + pi))
                .andExpect(status().isNoContent());
        postJsonWithToken("/api/v1/bookings/" + pending + "/review", Map.of("decision", "APPROVE", "version", 0), pi)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("LAB_SCOPE_FORBIDDEN"));
        getWithToken("/api/v1/bookings/" + pending, researcher).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.version").value(0));
        getWithToken("/api/v1/bookings/" + approved, researcher).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.version").value(1));
        postJsonWithToken("/api/v1/bookings/" + pending + "/cancel", Map.of("version", 0), researcher)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("CANCELED"));
        postJsonWithToken("/api/v1/bookings/" + approved + "/cancel", Map.of("version", 1), researcher)
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("CANCELED"));
        approve(pi, rejected, "REJECT", "申请人已退出实验室", 0);
    }

    @Test
    @DisplayName("科研人员发起预约：待审批，继承资源实验室")
    void researcherCreatesPendingBooking() throws Exception {
        long resource = newResource(labId("LAB-A"), uniqueName("预约资源"));
        String token = login(RESEARCHER_A, DEMO_PASSWORD);
        mockMvc.perform(post("/api/v1/bookings")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(bookingBody(resource, NEXT_YEAR + "-04-01T09:00:00Z", NEXT_YEAR + "-04-01T11:00:00Z"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.applicantId").value(userId(RESEARCHER_A)))
                .andExpect(jsonPath("$.data.labId").value(labId("LAB-A")))
                .andExpect(jsonPath("$.data.version").value(0));
    }

    @Test
    @DisplayName("PI 审批通过：记录审批人，状态变为已批准")
    void piApprovesBooking() throws Exception {
        long resource = newResource(labId("LAB-A"), uniqueName("审批资源"));
        String researcher = login(RESEARCHER_A, DEMO_PASSWORD);
        long booking = book(researcher, resource, NEXT_YEAR + "-04-02T09:00:00Z", NEXT_YEAR + "-04-02T11:00:00Z");

        String pi = login(PI, DEMO_PASSWORD);
        Map<String, Object> body = new HashMap<>();
        body.put("decision", "APPROVE");
        body.put("version", 0);
        mockMvc.perform(post("/api/v1/bookings/" + booking + "/review")
                        .header("Authorization", "Bearer " + pi)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.reviewerId").value(userId(PI)))
                .andExpect(jsonPath("$.data.version").value(1));
    }

    @Test
    @DisplayName("审批预约省略版本号时拒绝写入")
    void bookingReviewRequiresVersion() throws Exception {
        long resource = newResource(labId("LAB-A"), uniqueName("审批版本必填"));
        String researcher = login(RESEARCHER_A, DEMO_PASSWORD);
        long booking = book(researcher, resource, NEXT_YEAR + "-04-02T12:00:00Z", NEXT_YEAR + "-04-02T13:00:00Z");
        String pi = login(PI, DEMO_PASSWORD);

        mockMvc.perform(post("/api/v1/bookings/" + booking + "/review")
                        .header("Authorization", "Bearer " + pi)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("decision", "APPROVE"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data[0].field").value("version"));

        mockMvc.perform(get("/api/v1/bookings/" + booking).header("Authorization", "Bearer " + researcher))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.version").value(0));
    }

    @Test
    @DisplayName("同一资源的重叠时段在审批时被拒绝：409 BOOKING_OVERLAP")
    void overlappingApprovalRejected() throws Exception {
        long resource = newResource(labId("LAB-A"), uniqueName("冲突资源"));
        String researcher = login(RESEARCHER_A, DEMO_PASSWORD);
        String pi = login(PI, DEMO_PASSWORD);

        long first = book(researcher, resource, NEXT_YEAR + "-04-03T09:00:00Z", NEXT_YEAR + "-04-03T12:00:00Z");
        long second = book(researcher, resource, NEXT_YEAR + "-04-03T11:00:00Z", NEXT_YEAR + "-04-03T13:00:00Z");
        approve(pi, first, "APPROVE", null, 0);

        Map<String, Object> body = Map.of("decision", "APPROVE", "version", 0);
        mockMvc.perform(post("/api/v1/bookings/" + second + "/review")
                        .header("Authorization", "Bearer " + pi)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_OVERLAP"));
    }

    @Test
    @DisplayName("相邻时段（前一段结束 = 后一段开始）都可以被批准")
    void adjacentBookingsBothApproved() throws Exception {
        long resource = newResource(labId("LAB-A"), uniqueName("连排资源"));
        String researcher = login(RESEARCHER_A, DEMO_PASSWORD);
        String pi = login(PI, DEMO_PASSWORD);

        long morning = book(researcher, resource, NEXT_YEAR + "-04-04T09:00:00Z", NEXT_YEAR + "-04-04T12:00:00Z");
        long afternoon = book(researcher, resource, NEXT_YEAR + "-04-04T12:00:00Z", NEXT_YEAR + "-04-04T15:00:00Z");
        approve(pi, morning, "APPROVE", null, 0);
        approve(pi, afternoon, "APPROVE", null, 0);
    }

    @Test
    @DisplayName("取消已批准预约后时段立刻释放，重叠预约可以再被批准")
    void cancelReleasesSlot() throws Exception {
        long resource = newResource(labId("LAB-A"), uniqueName("释放资源"));
        String researcher = login(RESEARCHER_A, DEMO_PASSWORD);
        String pi = login(PI, DEMO_PASSWORD);

        long first = book(researcher, resource, NEXT_YEAR + "-04-05T09:00:00Z", NEXT_YEAR + "-04-05T12:00:00Z");
        long second = book(researcher, resource, NEXT_YEAR + "-04-05T10:00:00Z", NEXT_YEAR + "-04-05T11:00:00Z");
        approve(pi, first, "APPROVE", null, 0);

        mockMvc.perform(post("/api/v1/bookings/" + first + "/cancel")
                        .header("Authorization", "Bearer " + researcher)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("version", 1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELED"));

        approve(pi, second, "APPROVE", null, 0);
    }

    @Test
    @DisplayName("科研人员没有 booking:review 权限，审批被拒")
    void researcherCannotApprove() throws Exception {
        long resource = newResource(labId("LAB-A"), uniqueName("权限资源"));
        String researcher = login(RESEARCHER_A, DEMO_PASSWORD);
        long booking = book(researcher, resource, NEXT_YEAR + "-04-06T09:00:00Z", NEXT_YEAR + "-04-06T10:00:00Z");

        mockMvc.perform(post("/api/v1/bookings/" + booking + "/review")
                        .header("Authorization", "Bearer " + researcher)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("decision", "APPROVE", "version", 0))))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("跨实验室：A 实验室 PI 不能审批 B 实验室的预约")
    void crossLabApprovalForbidden() throws Exception {
        long labB = labId("LAB-B");
        long resource = newResource(labB, uniqueName("B室资源"));
        String researcherB = login(RESEARCHER_B, DEMO_PASSWORD);
        long booking = book(researcherB, resource, NEXT_YEAR + "-04-07T09:00:00Z", NEXT_YEAR + "-04-07T10:00:00Z");

        String piA = login(PI, DEMO_PASSWORD);
        mockMvc.perform(post("/api/v1/bookings/" + booking + "/review")
                        .header("Authorization", "Bearer " + piA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("decision", "APPROVE", "version", 0))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("LAB_SCOPE_FORBIDDEN"));
    }

    @Test
    void rejectsAlreadyStartedBookings() throws Exception {
        long resource = newResource(labId("LAB-A"), uniqueName("过去时段"));
        String researcher = login(RESEARCHER_A, DEMO_PASSWORD);
        var now = java.time.Instant.now();
        postJsonWithToken("/api/v1/bookings", bookingBody(resource,
                now.minusSeconds(3600).toString(), now.plusSeconds(3600).toString()), researcher)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    @DisplayName("结束时间早于开始时间：参数校验失败 400")
    void invalidWindowRejected() throws Exception {
        long resource = newResource(labId("LAB-A"), uniqueName("非法区间"));
        String researcher = login(RESEARCHER_A, DEMO_PASSWORD);
        mockMvc.perform(post("/api/v1/bookings")
                        .header("Authorization", "Bearer " + researcher)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(bookingBody(resource, NEXT_YEAR + "-04-08T12:00:00Z", NEXT_YEAR + "-04-08T09:00:00Z"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    @DisplayName("取消时版本号过期返回 409")
    void staleVersionOnCancel() throws Exception {
        long resource = newResource(labId("LAB-A"), uniqueName("取消乐观锁"));
        String researcher = login(RESEARCHER_A, DEMO_PASSWORD);
        long booking = book(researcher, resource, NEXT_YEAR + "-04-09T09:00:00Z", NEXT_YEAR + "-04-09T10:00:00Z");

        mockMvc.perform(post("/api/v1/bookings/" + booking + "/cancel")
                        .header("Authorization", "Bearer " + researcher)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("version", 42))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));

        String otherResearcher = login(RESEARCHER_B, DEMO_PASSWORD);
        mockMvc.perform(post("/api/v1/bookings/" + booking + "/cancel")
                        .header("Authorization", "Bearer " + otherResearcher)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("version", 42))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("BOOKING_APPLICANT_REQUIRED"));
    }

    @Test
    @DisplayName("同一时刻的 60 条预约分页后无重复、无遗漏，同值按编号同向排序")
    void stablePagesForTiedBookings() throws Exception {
        long resource = newResource(labId("LAB-A"), uniqueName("分页排序"));
        String token = loginAsResearcher();
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            ids.add(book(token, resource, NEXT_YEAR + "-04-11T09:00:00Z", NEXT_YEAR + "-04-11T10:00:00Z"));
        }
        String url = "/api/v1/bookings?resourceId=" + resource + "&size=10";
        assertThat(collectPages(url, token)).containsExactlyElementsOf(ids);
        Collections.reverse(ids);
        assertThat(collectPages(url + "&sort=status,desc", token)).containsExactlyElementsOf(ids);
        assertThat(collectPages(url + "&sort=id,desc", token)).containsExactlyElementsOf(ids);
    }

    private List<Long> collectPages(String url, String token) throws Exception {
        List<Long> ids = new ArrayList<>();
        for (int page = 1; page <= 6; page++) {
            MvcResult response = getWithToken(url + "&page=" + page, token)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.total").value(60))
                    .andExpect(jsonPath("$.data.items.length()").value(10))
                    .andReturn();
            List<Number> pageIds = JsonPath.read(response.getResponse().getContentAsString(), "$.data.items[*].id");
            pageIds.forEach(id -> ids.add(id.longValue()));
        }
        return ids;
    }

    @Test
    @DisplayName("查询预约时拒绝相等或反向的起止时间")
    void invalidSearchRangeRejected() throws Exception {
        String token = loginAsResearcher();
        String url = "/api/v1/bookings?from=2027-04-12T10:00:00Z&to=";
        for (String to : List.of("2027-04-12T10:00:00Z", "2027-04-12T09:00:00Z")) {
            getWithToken(url + to, token).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
    }

    @Test
    @DisplayName("预约查询支持单边界，按左闭右开区间匹配相交的预约")
    void searchRangeSupportsOpenBounds() throws Exception {
        long resource = newResource(labId("LAB-A"), uniqueName("范围查询"));
        String token = loginAsResearcher();
        String start = NEXT_YEAR + "-04-12T09:00:00Z";
        String end = NEXT_YEAR + "-04-12T10:00:00Z";
        book(token, resource, start, end);
        String url = "/api/v1/bookings?resourceId=" + resource;
        getWithToken(url + "&from=" + end, token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        getWithToken(url + "&to=" + start, token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        getWithToken(url + "&from=" + start + "&to=" + end, token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
    }

    @Test
    @DisplayName("科研人员只能看到自己的预约，看不到同事的")
    void researcherOnlySeesOwnBookings() throws Exception {
        long resource = newResource(labId("LAB-A"), uniqueName("隔离资源"));
        String researcher = login(RESEARCHER_A, DEMO_PASSWORD);
        book(researcher, resource, NEXT_YEAR + "-04-10T09:00:00Z", NEXT_YEAR + "-04-10T10:00:00Z");

        mockMvc.perform(get("/api/v1/bookings").param("resourceId", String.valueOf(resource))
                        .header("Authorization", "Bearer " + researcher))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));

        String researcherB = login(RESEARCHER_B, DEMO_PASSWORD);
        mockMvc.perform(get("/api/v1/bookings").param("resourceId", String.valueOf(resource))
                        .header("Authorization", "Bearer " + researcherB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
    }
}
