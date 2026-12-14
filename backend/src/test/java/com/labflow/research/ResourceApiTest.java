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
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 实验室资源接口测试：真实过滤器链 + 真实数据库。
 *
 * <p>重点验证三件事：只有 PI 能登记资源、资源目录按实验室作用域收敛、停用后不能再被预约。</p>
 */
class ResourceApiTest extends ApiTestSupport {
    private static final int NEXT_YEAR = Year.now().getValue() + 1;

    private static final String PI = "pi";
    private static final String RESEARCHER_A = "researcher_a";
    private static final String RESEARCHER_B = "researcher_b";

    @Autowired
    private JdbcTemplate jdbc;

    private long labId(String code) {
        return jdbc.queryForObject("select id from labs where code = ?", Long.class, code);
    }

    private String uniqueName(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private Map<String, Object> resourceBody(long labId, String name) {
        Map<String, Object> body = new HashMap<>();
        body.put("labId", labId);
        body.put("name", name);
        body.put("category", "GPU");
        body.put("description", "验证资源登记与作用域");
        return body;
    }

    private long createResource(String token, long labId, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/resources")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(resourceBody(labId, name))))
                .andExpect(status().isCreated())
                .andReturn();
        Number id = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return id.longValue();
    }

    @Test
    @DisplayName("PI 在自己实验室登记资源：默认启用，版本为 0")
    void piCreatesResource() throws Exception {
        String token = login(PI, DEMO_PASSWORD);
        mockMvc.perform(post("/api/v1/resources")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(resourceBody(labId("LAB-A"), uniqueName("A100")))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.version").value(0))
                .andExpect(jsonPath("$.data.category").value("GPU"))
                .andExpect(jsonPath("$.data.labId").value(labId("LAB-A")));
    }

    @Test
    @DisplayName("科研人员没有 resource:manage 权限，登记被拒")
    void researcherCannotCreateResource() throws Exception {
        String token = login(RESEARCHER_A, DEMO_PASSWORD);
        mockMvc.perform(post("/api/v1/resources")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(resourceBody(labId("LAB-A"), uniqueName("越权")))))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("同一实验室资源重名被拒绝")
    void duplicateResourceNameRejected() throws Exception {
        String token = login(PI, DEMO_PASSWORD);
        String name = uniqueName("重名检查");
        createResource(token, labId("LAB-A"), name);
        mockMvc.perform(post("/api/v1/resources")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(resourceBody(labId("LAB-A"), name))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_RESOURCE_NAME"));
    }

    @Test
    @DisplayName("资源目录按实验室作用域收敛：B 实验室成员看不到 A 实验室资源")
    void resourceCatalogIsScoped() throws Exception {
        String piToken = login(PI, DEMO_PASSWORD);
        String name = uniqueName("作用域资源");
        long id = createResource(piToken, labId("LAB-A"), name);

        String tokenB = login(RESEARCHER_B, DEMO_PASSWORD);
        MvcResult result = mockMvc.perform(get("/api/v1/resources").param("size", "100")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        assertThat(body).doesNotContain(name);
        assertThat((Integer) JsonPath.read(body, "$.data.total")).isGreaterThanOrEqualTo(0);

        mockMvc.perform(get("/api/v1/resources").param("labId", String.valueOf(labId("LAB-A")))
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/resources/" + id)
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("版本号过期时修改资源返回 409，避免覆盖他人修改")
    void staleVersionRejected() throws Exception {
        String token = login(PI, DEMO_PASSWORD);
        long id = createResource(token, labId("LAB-A"), uniqueName("乐观锁"));

        Map<String, Object> update = new HashMap<>();
        update.put("name", uniqueName("改名后"));
        update.put("category", "SERVER");
        update.put("version", 99);
        mockMvc.perform(put("/api/v1/resources/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(update)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    }

    @Test
    @DisplayName("修改或停用资源省略版本号时拒绝写入")
    void resourceWritesRequireVersion() throws Exception {
        String token = login(PI, DEMO_PASSWORD);
        String name = uniqueName("版本必填");
        long id = createResource(token, labId("LAB-A"), name);

        mockMvc.perform(put("/api/v1/resources/" + id)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", uniqueName("无版本改名"), "category", "SERVER"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data[0].field").value("version"));

        mockMvc.perform(patch("/api/v1/resources/" + id + "/enabled")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("enabled", false))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data[0].field").value("version"));

        mockMvc.perform(get("/api/v1/resources/" + id).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value(name))
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.version").value(0));
    }

    @Test
    @DisplayName("停用资源后不能再被预约")
    void disabledResourceCannotBeBooked() throws Exception {
        String piToken = login(PI, DEMO_PASSWORD);
        long id = createResource(piToken, labId("LAB-A"), uniqueName("待停用"));

        mockMvc.perform(patch("/api/v1/resources/" + id + "/enabled")
                        .header("Authorization", "Bearer " + piToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("enabled", false, "version", 0))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false));

        String researcher = login(RESEARCHER_A, DEMO_PASSWORD);
        Map<String, Object> booking = new HashMap<>();
        booking.put("resourceId", id);
        booking.put("startAt", NEXT_YEAR + "-06-01T09:00:00Z");
        booking.put("endAt", NEXT_YEAR + "-06-01T11:00:00Z");
        booking.put("purpose", "停用资源预约");
        mockMvc.perform(post("/api/v1/bookings")
                        .header("Authorization", "Bearer " + researcher)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(booking)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESOURCE_DISABLED"));
    }
}
