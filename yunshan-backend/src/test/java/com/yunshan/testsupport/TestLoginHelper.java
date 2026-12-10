package com.yunshan.testsupport;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 测试用登录工具（W12）。
 *
 * <p><b>它解决什么问题</b>：验证码「5 分钟过期 + 用后失效」，而
 * {@code MockSmsComponent} 有个 {@code require-issue} 开关，测试里设为
 * {@code false} 后可以直接用固定码登录。这个类把三种端的登录收成一行，
 * 免得每个测试类各写一遍。
 *
 * <p><b>为什么 MockMvc 是延迟取的</b>：
 * 有些测试（如 {@code CouponCalcTest}）是纯计算测试，没有
 * {@code @AutoConfigureMockMvc}，Spring 上下文里就没有 MockMvc bean。
 * 如果构造器直接 {@code @Autowired MockMvc}，那些测试会因为
 * 「TestLoginHelper 装配不上」而整个上下文启动失败 ——
 * 一个工具类把无关的测试搞垮，是很糟的耦合。
 *
 * <p>改成从 {@link ApplicationContext} 里按需 {@code getBean}，
 * 没有 MockMvc 时不影响上下文启动，真用到时才报错（那时给出的信息更准确）。
 */
@Component
public class TestLoginHelper {

    private final ApplicationContext ctx;
    private final ObjectMapper objectMapper;

    @Autowired
    public TestLoginHelper(ApplicationContext ctx, ObjectMapper objectMapper) {
        this.ctx = ctx;
        this.objectMapper = objectMapper;
    }

    /**
     * 按需取 MockMvc。
     *
     * <p>取不到时给出可操作的错误信息，而不是一个裸的 NoSuchBean：
     * 「加 @AutoConfigureMockMvc」是调用方真正该做的事。
     */
    private MockMvc mvc() {
        try {
            return ctx.getBean(MockMvc.class);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "TestLoginHelper 需要 MockMvc，但当前 Spring 上下文里没有。"
                            + "请给测试类加 @AutoConfigureMockMvc。原始错误: " + e.getMessage(), e);
        }
    }

    /**
     * 顾客登录。
     *
     * <p>是否要先取验证码由 {@code yunshan.sms.require-issue} 决定：
     * 测试 profile 里是 false（只校验码对，不要求先取），
     * 生产是 true（必须先取）。所以这里不强制取码 ——
     * 有些测试刻意要验证「没取码就被拒」的行为，强行取码会把那条用例废掉。
     */
    public String userLogin(String phone) throws Exception {
        MvcResult r = mvc().perform(post("/api/user/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"code\":\"1234\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(r.getResponse().getContentAsString(), "$.data.token");
    }

    /** 顾客登录（先取码，用于确实需要走完整流程的场景）。 */
    public String userLoginWithCode(String phone) throws Exception {
        mvc().perform(get("/api/user/auth/sms-code").param("phone", phone))
                .andExpect(jsonPath("$.code").value(200));
        return userLogin(phone);
    }

    public String shopLogin(String username, String password) throws Exception {
        MvcResult r = mvc().perform(post("/api/shop/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(r.getResponse().getContentAsString(), "$.data.token");
    }

    public String adminLogin(String username, String password) throws Exception {
        MvcResult r = mvc().perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(r.getResponse().getContentAsString(), "$.data.token");
    }

    public String userLogin() throws Exception {
        return userLogin("13800138000");
    }

    public String shopLogin() throws Exception {
        return shopLogin("shop01", "123456");
    }

    public String adminLogin() throws Exception {
        return adminLogin("admin", "123456");
    }
}
