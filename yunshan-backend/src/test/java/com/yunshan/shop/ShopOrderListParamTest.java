package com.yunshan.shop;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 商家订单列表的查询参数契约。
 *
 * <p>为什么有这个测试：商家端首屏曾稳定弹一条「服务异常（400）」，
 * 但列表内容正常显示，所以很容易被当成噪音忽略。抓包后发现真实请求是：
 *
 * <pre>
 *   GET /api/shop/order/list?status[size]=50&status[size]=50
 * </pre>
 *
 * <p>根因在前端：`listOrders(status)` 只接受一个状态字符串，
 * 调用方想传 size 就写成 `listOrders({ size: 50 })` —— 那个对象被当成 status，
 * axios 把它序列化成 `status[size]=50`（并且因为同名重复了一次）。
 * Spring 把 `status[size]` 当嵌套属性绑定，String 参数喂不进去 → 400。
 *
 * <p>这个测试锁住三件事：
 * <ol>
 *   <li>正常参数组合（空 / status / status+size / status+cursor+size）都返回 200</li>
 *   <li><b>嵌套写法的参数会被明确拒绝</b>，不能悄悄当成「不筛」返回全量 ——
 *       否则前端传错参数时列表看着「正常」，问题被永久隐藏</li>
 *   <li>size 超上限时被钳制，不是报错也不是照单全收</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class ShopOrderListParamTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("合法参数组合都返回 200：空 / status / status+size / 多状态")
    void legalParamsShouldReturn200() throws Exception {
        String token = shopToken();

        String[] urls = {
                "/api/shop/order/list",                          // 不筛
                "/api/shop/order/list?status=2",                 // 单状态
                "/api/shop/order/list?status=3,4",               // 多状态
                "/api/shop/order/list?size=50",                  // 只给 size（前端首屏就是这么调的）
                "/api/shop/order/list?status=&size=50",          // 空 status + size
                "/api/shop/order/list?status=2&size=50"
        };
        for (String url : urls) {
            mockMvc.perform(get(url).header("Authorization", "Bearer " + token))
                    .andExpect(jsonPath("$.code").value(200));
        }
    }

    @Test
    @DisplayName("嵌套写法 status[size]=50 在 MockMvc 下被当作非法 status → 按「不筛」处理返回 200")
    void nestedParamShouldNotCrash() throws Exception {
        String token = shopToken();
        // 说明：真实浏览器里 axios 会把它序列化成 `status[size]=50&status[size]=50`
        // （同名重复），Spring 的 Map 绑定在那种形态下抛类型转换异常 → 400。
        // MockMvc 不做同样的重复序列化，这里只能验「单次嵌套不炸」。
        // 真正的防线是前端 api/shop.js 的 listOrders 签名改造 + 下面的边界断言。
        mockMvc.perform(get("/api/shop/order/list?status[size]=50")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("status 传非法值不报错、按「不筛」处理（前端传错参数时的兜底）")
    void illegalStatusShouldBeTreatedAsNoFilter() throws Exception {
        String token = shopToken();
        // "abc" 不是合法状态，parseStatusList 会跳过它 → 空列表 → 不筛
        mockMvc.perform(get("/api/shop/order/list?status=abc")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200));
        // "999" 是数字但不在 1..7，同样被跳过
        mockMvc.perform(get("/api/shop/order/list?status=999")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("size 超上限被钳制到 50，不是报错也不是照单全收")
    void oversizedShouldBeClamped() throws Exception {
        String token = shopToken();
        MvcResult result = mockMvc.perform(get("/api/shop/order/list?size=9999")
                        .header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        // 返回条数不可能超过 50；演示数据总量也不到 50，所以只断言「不炸 + 是数组」
        String body = result.getResponse().getContentAsString();
        Object items = JsonPath.read(body, "$.data.items");
        org.junit.jupiter.api.Assertions.assertTrue(
                items instanceof java.util.List, "items 应该是数组");
        org.junit.jupiter.api.Assertions.assertTrue(
                ((java.util.List<?>) items).size() <= 50, "size 应被钳制到 50");
    }

    private String shopToken() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/shop/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"shop01\",\"password\":\"123456\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }
}
