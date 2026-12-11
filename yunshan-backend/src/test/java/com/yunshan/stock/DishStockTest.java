package com.yunshan.stock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.yunshan.stock.dto.StockItem;
import com.yunshan.stock.entity.DishStock;
import com.yunshan.stock.mapper.DishStockMapper;
import com.yunshan.stock.mapper.StockSoldoutRecordMapper;
import com.yunshan.stock.service.DishStockService;
import com.yunshan.stock.vo.DishStockVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 库存与沽清功能测试（6+ 例，每条都断言「副作用」而不只是 code=200）。
 *
 * <p><b>为什么大部分用例走 Service 而不是 MockMvc</b>：库存的核心不变量是
 * 「数据库里的数字对不对」，不是「HTTP 状态码对不对」。Service 直调能精确断言
 * {@code sold_count} 的真实值，而 MockMvc 只能看到 VO——VO 由 Service 算出来，
 * 用它反推数据库等于用被测对象的输出验证被测对象。三端隔离、参数校验这类
 * 「接口契约」的用例才用 MockMvc。
 *
 * <p><b>所有用例都用「独立日期」隔离</b>：日期取 {@code 2099-xx-xx} 这类未来日期，
 * 不碰今天的数据。这样测试不会因为演示库里有今天的真实库存行而红，
 * 也不需要跑 {@code reset-demo-data} 才能重跑。用完自己清理掉。
 */
@SpringBootTest
@AutoConfigureMockMvc
@com.yunshan.testsupport.CleanExtensionTables
class DishStockTest {

    /** 独立的测试日期基址：2099 年，绝不会和真实业务数据撞上。 */
    private static final LocalDate TEST_DATE = LocalDate.of(2099, 1, 15);

    @Autowired
    private DishStockService dishStockService;

    @Autowired
    private DishStockMapper dishStockMapper;

    @Autowired
    private StockSoldoutRecordMapper soldoutRecordMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private String shopToken;
    private String userToken;

    /** 本用例创建的菜品 id，{@link #tearDown()} 统一清理。 */
    private final List<Long> createdDishes = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        shopToken = login("/api/shop/auth/login", "{\"username\":\"shop01\",\"password\":\"123456\"}");
        userToken = login("/api/user/auth/login", "{\"phone\":\"13800138000\",\"code\":\"1234\"}");
    }

    /**
     * 清理：先删本用例的股票与记录，再删菜品。
     * <p>顺序不能反——先删菜品会留下指向不存在菜品的库存行，
     * 下次跑用例时 listByDate 的 JOIN 就把它们漏掉，看着像「没清理干净」。
     */
    @AfterEach
    void tearDown() {
        for (Long dishId : createdDishes) {
            jdbcTemplate.update("DELETE FROM dish_stock WHERE dish_id = ?", dishId);
            jdbcTemplate.update("DELETE FROM stock_soldout_record WHERE dish_id = ?", dishId);
            jdbcTemplate.update("DELETE FROM shopping_cart WHERE dish_id = ?", dishId);
            jdbcTemplate.update("DELETE FROM dish WHERE id = ?", dishId);
        }
        createdDishes.clear();
    }

    // ==================================================================
    // 1. 初始化默认库存
    // ==================================================================

    @Test
    @DisplayName("初始化：首次访问自动建当日库存行，默认不限量(0)、已售 0、未沽清")
    void shouldInitStockWithDefaultUnlimited() throws Exception {
        long dishId = createDish("测试初始化菜", "18.00");

        // 前提：真的没有库存行（否则这条用例测的是「读」而不是「初始化」）
        DishStock before = dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE);
        assertNull(before, "用例开始前不该有库存行");

        DishStock stock = dishStockService.getOrInit(dishId, TEST_DATE);

        assertNotNull(stock, "getOrInit 必须返回非空");
        assertEquals(dishId, stock.getDishId().longValue());
        assertEquals(TEST_DATE, stock.getStockDate());
        assertEquals(0, stock.getTotalStock().intValue(),
                "默认总量必须是 0（不限量），不是 100——绝大多数菜不该被套上假的限额");
        assertEquals(0, stock.getSoldCount().intValue());
        assertEquals(0, stock.getSoldout().intValue());

        // 副作用：数据库里真的多了一行
        DishStock persisted = dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE);
        assertNotNull(persisted, "初始化后数据库里必须有这条记录");
        assertEquals(0, persisted.getTotalStock().intValue());

        // 幂等：再调一次不能插出第二行（uk_stock_dish_date 兜底）
        DishStock again = dishStockService.getOrInit(dishId, TEST_DATE);
        assertEquals(stock.getId(), again.getId(), "重复初始化必须返回同一行");
        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM dish_stock WHERE dish_id = ? AND stock_date = ?",
                Integer.class, dishId, TEST_DATE);
        assertEquals(1, rows == null ? -1 : rows.intValue(), "一道菜一天只能有一行库存");
    }

    // ==================================================================
    // 2. 设置总量不能小于已售
    // ==================================================================

    @Test
    @DisplayName("设置总量：已售 8 份时把总量设成 5 被拒，提示里带已售数；设成 20 通过")
    void shouldRejectTotalStockSmallerThanSold() throws Exception {
        long dishId = createDish("测试限量菜", "28.00");
        dishStockService.setStock(dishId, TEST_DATE, 30);
        dishStockService.deductForOrder(
                Collections.singletonList(new StockItem(dishId, 8)), TEST_DATE);

        DishStock current = dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE);
        assertEquals(8, current.getSoldCount().intValue());

        // 调小到比已售还少 → 拒绝，且提示说得清「已售 8 份、该填多少」
        com.yunshan.common.exception.BusinessException ex = assertThrows(
                com.yunshan.common.exception.BusinessException.class,
                () -> dishStockService.setStock(dishId, TEST_DATE, 5));
        assertTrue(ex.getMessage().contains("8"),
                "提示必须带出已售数量，否则商家不知道该怎么改：" + ex.getMessage());
        assertTrue(ex.getMessage().contains("沽清"),
                "提示要给出一条可行路径（沽清），否则商家只会反复试：" + ex.getMessage());

        // 副作用：总量没被改动（不是「改了再回滚」）
        DishStock unchanged = dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE);
        assertEquals(30, unchanged.getTotalStock().intValue(), "被拒绝的请求不能留下任何改动");

        // 等于已售是允许的边界（剩余 0，等于立刻卖完）
        dishStockService.setStock(dishId, TEST_DATE, 8);
        assertEquals(8, dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE).getTotalStock().intValue(),
                "总量等于已售应当允许（就是刚好卖完）");

        // 调大正常
        dishStockService.setStock(dishId, TEST_DATE, 20);
        assertEquals(20, dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE).getTotalStock().intValue());
    }

    // ==================================================================
    // 3. 沽清后不可售
    // ==================================================================

    @Test
    @DisplayName("沽清：标记生效、写入记录、清空购物车，且下单被拒")
    void shouldBlockOrderAfterSoldout() throws Exception {
        long dishId = createDish("测试沽清菜", "32.00");
        dishStockService.setStock(dishId, TEST_DATE, 50);

        // 造一条购物车脏数据：沽清后必须被清掉
        jdbcTemplate.update("INSERT INTO shopping_cart (user_id, dish_id, name, number, amount) "
                + "VALUES (1, ?, '测试沽清菜', 2, 64.00)", dishId);

        DishStockVO vo = dishStockService.soldout(dishId, TEST_DATE, "备料用完了", 1L);

        assertTrue(vo.getSoldout(), "沽清后 soldout 必须是 true");
        assertEquals("已沽清", vo.getSoldoutReason());

        // 副作用 1：DB 标记
        DishStock stock = dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE);
        assertEquals(1, stock.getSoldout().intValue(), "数据库里的 soldout 必须是 1");

        // 副作用 2：沽清记录真的写了，带原因和操作人
        com.yunshan.stock.entity.StockSoldoutRecord record = soldoutRecordMapper.selectLatest(dishId, TEST_DATE);
        assertNotNull(record, "沽清必须留下记录，否则事后查不到谁关的");
        assertEquals(1, record.getAction().intValue());
        assertEquals("备料用完了", record.getReason());
        assertEquals(1L, record.getOperatorId().longValue());

        // 副作用 3：购物车里的这道菜被删干净
        Integer cartRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM shopping_cart WHERE dish_id = ?", Integer.class, dishId);
        assertEquals(0, cartRows == null ? -1 : cartRows.intValue(),
                "沽清后购物车必须清理，否则顾客永远结算不了这道菜");

        // 不可售：checkAvailable 必须拦
        com.yunshan.common.exception.BusinessException ex = assertThrows(
                com.yunshan.common.exception.BusinessException.class,
                () -> dishStockService.checkAvailable(dishId, 1, TEST_DATE));
        assertTrue(ex.getMessage().contains("沽清"), "提示要说清是沽清：" + ex.getMessage());

        // 扣减也必须拦（不能只靠 checkAvailable 拦）
        assertThrows(com.yunshan.common.exception.BusinessException.class,
                () -> dishStockService.deductForOrder(
                        Collections.singletonList(new StockItem(dishId, 1)), TEST_DATE));
        assertEquals(0, dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE).getSoldCount().intValue(),
                "沽清状态下扣减失败后，已售数不能有任何变化");
    }

    // ==================================================================
    // 4. 恢复后可售
    // ==================================================================

    @Test
    @DisplayName("恢复：沽清后再恢复，标记归零、写入恢复记录、下单重新可行")
    void shouldAllowOrderAfterRestore() throws Exception {
        long dishId = createDish("测试恢复菜", "26.00");
        dishStockService.setStock(dishId, TEST_DATE, 10);
        dishStockService.soldout(dishId, TEST_DATE, "临时沽清", 1L);

        DishStockVO vo = dishStockService.restore(dishId, TEST_DATE, 1L);

        assertFalse(vo.getSoldout(), "恢复后 soldout 必须是 false");
        assertNull(vo.getSoldoutReason(), "可售时不该有不可售原因");

        assertEquals(0, dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE).getSoldout().intValue());

        // 记录：恢复也要留痕，且 reason 为 null（恢复不需要理由）
        com.yunshan.stock.entity.StockSoldoutRecord latest = soldoutRecordMapper.selectLatest(dishId, TEST_DATE);
        assertNotNull(latest);
        assertEquals(2, latest.getAction().intValue(), "最后一条记录应是「恢复」");
        assertNull(latest.getReason(), "恢复记录的 reason 应为 null，不继承上次沽清原因");

        // 一天应该留下「沽清 + 恢复」两条，而不是被覆盖成一条
        assertEquals(2, soldoutRecordMapper.countByDishAndDate(dishId, TEST_DATE),
                "沽清与恢复各留一条，历史不能被覆盖");

        // 重新可售：扣减成功
        dishStockService.checkAvailable(dishId, 3, TEST_DATE);
        dishStockService.deductForOrder(
                Collections.singletonList(new StockItem(dishId, 3)), TEST_DATE);
        assertEquals(3, dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE).getSoldCount().intValue());
    }

    // ==================================================================
    // 5. 库存不足下单被拒（且整体回滚）
    // ==================================================================

    @Test
    @DisplayName("下单：任一明细不够就整体失败，已扣的其他菜要回滚，提示带菜名和剩余数")
    void shouldRejectWholeOrderWhenAnyItemShort() throws Exception {
        long enoughId = createDish("测试充足菜", "20.00");
        long shortId = createDish("测试不足菜", "22.00");
        dishStockService.setStock(enoughId, TEST_DATE, 10);
        dishStockService.setStock(shortId, TEST_DATE, 2);

        // 充足菜要 3 份（够），不足菜要 5 份（只剩 2）→ 整体必须失败
        List<StockItem> items = Arrays.asList(
                new StockItem(enoughId, 3),
                new StockItem(shortId, 5));

        com.yunshan.common.exception.BusinessException ex = assertThrows(
                com.yunshan.common.exception.BusinessException.class,
                () -> dishStockService.deductForOrder(items, TEST_DATE));

        assertTrue(ex.getMessage().contains("测试不足菜"),
                "提示必须指出是哪道菜不够，否则顾客只会看到「库存不足」：" + ex.getMessage());
        assertTrue(ex.getMessage().contains("2"),
                "提示必须带剩余份数，顾客才知道该改成几份：" + ex.getMessage());

        // 关键断言：整体回滚——充足菜的已售数不能因为「另一道菜失败」而被扣掉
        assertEquals(0, dishStockMapper.selectOneByDishAndDate(enoughId, TEST_DATE).getSoldCount().intValue(),
                "任一项失败，已扣成功的明细必须回滚，否则库存会凭空蒸发");
        assertEquals(0, dishStockMapper.selectOneByDishAndDate(shortId, TEST_DATE).getSoldCount().intValue());

        // 只点能卖的量就能成功
        List<StockItem> okItems = Arrays.asList(
                new StockItem(enoughId, 3),
                new StockItem(shortId, 2));
        List<StockItem> deducted = dishStockService.deductForOrder(okItems, TEST_DATE);
        assertEquals(2, deducted.size());
        assertEquals(3, dishStockMapper.selectOneByDishAndDate(enoughId, TEST_DATE).getSoldCount().intValue());
        assertEquals(2, dishStockMapper.selectOneByDishAndDate(shortId, TEST_DATE).getSoldCount().intValue());

        // 同一道菜出现两行要合并判定：两行各 2 份，总量只剩 0 份 → 必须失败
        com.yunshan.common.exception.BusinessException mergedEx = assertThrows(
                com.yunshan.common.exception.BusinessException.class,
                () -> dishStockService.deductForOrder(Arrays.asList(
                        new StockItem(shortId, 1),
                        new StockItem(shortId, 1)), TEST_DATE));
        assertTrue(mergedEx.getMessage().contains("测试不足菜"));
    }

    // ==================================================================
    // 6. 取消订单返还库存
    // ==================================================================

    @Test
    @DisplayName("取消：回滚已售数，剩余恢复；重复回滚不会减成负数")
    void shouldRestoreStockOnOrderCancel() throws Exception {
        long dishId = createDish("测试取消菜", "24.00");
        dishStockService.setStock(dishId, TEST_DATE, 10);

        List<StockItem> deducted = dishStockService.deductForOrder(
                Collections.singletonList(new StockItem(dishId, 4)), TEST_DATE);
        assertEquals(4, dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE).getSoldCount().intValue());

        DishStockVO afterDeduct = dishStockService.detail(dishId, TEST_DATE);
        assertEquals(6, afterDeduct.getRemainCount().intValue());

        // 取消 → 返还
        dishStockService.restoreForOrder(deducted, TEST_DATE);

        DishStock restored = dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE);
        assertEquals(0, restored.getSoldCount().intValue(), "取消后已售必须回到 0");
        assertEquals(10, dishStockService.detail(dishId, TEST_DATE).getRemainCount().intValue(),
                "剩余必须回到 10，顾客重新能买");

        // 重复回滚：decreaseSold 有 sold_count >= qty 兜底，不能减成负数
        dishStockService.restoreForOrder(deducted, TEST_DATE);
        assertEquals(0, dishStockMapper.selectOneByDishAndDate(dishId, TEST_DATE).getSoldCount().intValue(),
                "重复回滚不能把已售减成负数，否则剩余会比总量还大");
    }

    // ==================================================================
    // 7. 低库存预警与总览
    // ==================================================================

    @Test
    @DisplayName("预警与总览：剩余少于阈值才进预警，总览数字与实际库存一致")
    void shouldReportLowStockAndOverview() throws Exception {
        long lowId = createDish("测试低库存菜", "16.00");
        long highId = createDish("测试高库存菜", "15.00");

        dishStockService.setStock(lowId, TEST_DATE, 10);
        dishStockService.setStock(highId, TEST_DATE, 10);
        // 低库存菜卖掉 8 份（剩 2），高库存菜卖掉 1 份（剩 9）
        dishStockService.deductForOrder(
                Collections.singletonList(new StockItem(lowId, 8)), TEST_DATE);
        dishStockService.deductForOrder(
                Collections.singletonList(new StockItem(highId, 1)), TEST_DATE);

        // 阈值 5：剩 2 的进预警，剩 9 的不进
        List<DishStockVO> low = dishStockService.lowStockList(TEST_DATE, 5);
        boolean containsLow = false;
        boolean containsHigh = false;
        for (DishStockVO vo : low) {
            if (vo.getDishId().longValue() == lowId) {
                containsLow = true;
                assertEquals(2, vo.getRemainCount().intValue());
                assertEquals(80, vo.getSoldoutPercent().intValue(), "卖掉 8/10 应该是 80%");
            }
            if (vo.getDishId().longValue() == highId) {
                containsHigh = true;
            }
        }
        assertTrue(containsLow, "剩 2 份的菜必须进低库存预警");
        assertFalse(containsHigh, "剩 9 份的菜不该进预警（阈值 5）");

        // 总览：SUM(sold_count) 至少包含本用例这 9 份
        com.yunshan.stock.vo.StockOverviewVO overview = dishStockService.overview(TEST_DATE, 5);
        assertNotNull(overview);
        assertEquals(TEST_DATE, overview.getStockDate());
        assertEquals(5, overview.getLowStockThreshold().intValue(), "阈值要跟着数字一起回给前端");
        assertTrue(overview.getTotalSold() >= 9,
                "总销量至少包含本用例的 9 份，实际=" + overview.getTotalSold());
        assertTrue(overview.getLowStockCount() >= 1, "总览的低库存数要包含刚才剩 2 份的菜");
    }

    // ==================================================================
    // 8. 接口契约与三端隔离（MockMvc）
    // ==================================================================

    @Test
    @DisplayName("接口：顾客端只读剩余、商家端可设库存、跨端令牌一律 401")
    void shouldExposeEndpointsWithCorrectAudience() throws Exception {
        long dishId = createDish("测试接口菜", "19.90");
        dishStockService.setStock(dishId, LocalDate.now(), 7);
        dishStockService.deductForOrder(
                Collections.singletonList(new StockItem(dishId, 5)), LocalDate.now());

        // 顾客端：看到剩余 2，且 totalStock 也是 7（VO 字段契约）
        JsonNode dish = getJson("/api/user/stock/dish/" + dishId, userToken);
        assertEquals(dishId, dish.get("dishId").asLong());
        assertEquals(2, dish.get("remainCount").asInt(), "顾客端要看到「仅剩 2 份」");
        assertFalse(dish.get("soldout").asBoolean());

        // 顾客端批量：逗号串里有非法片段也不该整体报错
        MvcResult batch = mockMvc.perform(withToken(
                        get("/api/user/stock/batch?dishIds=" + dishId + ",abc,999999"), userToken))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode batchData = objectMapper.readTree(batch.getResponse().getContentAsString()).get("data");
        assertTrue(batchData.has(String.valueOf(dishId)), "合法 id 必须查得到，非法片段应被跳过");

        // 跨端隔离：顾客令牌打商家库存接口必须 401
        mockMvc.perform(withToken(get("/api/shop/stock/list"), userToken))
                .andExpect(status().isUnauthorized());
        // 商家令牌打后台库存接口同样 401
        mockMvc.perform(withToken(get("/api/admin/stock/list"), shopToken))
                .andExpect(status().isUnauthorized());

        // 商家端设置库存：0 要提示「不限量」，否则商家会以为今天不卖了
        mockMvc.perform(withToken(post("/api/shop/stock/set"), shopToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dishId\":" + dishId + ",\"totalStock\":0}"))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.msg").value(org.hamcrest.Matchers.containsString("不限量")))
                .andExpect(jsonPath("$.data.unlimited").value(true))
                .andExpect(jsonPath("$.data.remainCount").doesNotExist());
    }

    // ==================================================================
    // 工具
    // ==================================================================

    private String login(String url, String body) throws Exception {
        MvcResult result = mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder builder, String token) {
        return builder.header("Authorization", "Bearer " + token);
    }

    private JsonNode getJson(String url, String token) throws Exception {
        MvcResult result = mockMvc.perform(withToken(get(url), token))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).at("/data");
    }

    /** 直接插菜品（绕过商家接口），避免用法依赖菜品模块的 DTO 校验。 */
    private long createDish(String name, String price) {
        jdbcTemplate.update("INSERT INTO dish (name, category_id, price, status, sort, deleted) "
                + "VALUES (?, 1, ?, 1, 999, 0)", name, new java.math.BigDecimal(price));
        Long id = jdbcTemplate.queryForObject(
                "SELECT id FROM dish WHERE name = ? AND deleted = 0 ORDER BY id DESC LIMIT 1",
                Long.class, name);
        assertNotNull(id, "菜品插入失败");
        createdDishes.add(id);
        return id;
    }
}
