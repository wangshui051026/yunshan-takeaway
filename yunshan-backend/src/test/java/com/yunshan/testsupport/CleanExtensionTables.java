package com.yunshan.testsupport;

import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 「每个测试前清空 W12 扩展表」的注解（W12）。
 *
 * <p><b>用法</b>：挂在测试类上即可，不用写任何清理代码：
 * <pre>
 *   &#64;SpringBootTest
 *   &#64;AutoConfigureMockMvc
 *   &#64;CleanExtensionTables
 *   class MyTest { ... }
 * </pre>
 *
 * <p><b>为什么做成注解</b>：直接在每个测试类里写
 * {@code @Autowired TestDataCleaner cleaner} + {@code @BeforeEach cleaner.clean()}，
 * 要改的地方多、容易漏。做成注解后「加了就是加了」，
 * 新写测试只需多写一行。
 *
 * <p><b>为什么只清扩展表不清基础表</b>：
 * <ul>
 *   <li>扩展表（配送、券、积分、库存…）的数据全由测试产生，清掉无副作用；</li>
 *   <li>基础表（user/dish/orders）是演示数据根基，清掉会让所有老测试一起红。
 *       老测试靠唯一键错开数据，本来就不需要清。</li>
 * </ul>
 *
 * <p><b>它解决的是哪一类失败</b>：只在全量跑时出现、单独跑必过的用例。
 * 例如「自动派单挑在手最少的骑手」这条断言，如果前一个测试留下一个
 * 在手 0 单的骑手，本条就会挑错人 —— 单独跑时没有那个骑手，所以不会失败。
 * 这类失败最容易误判成「产品有并发 bug」。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@ExtendWith(CleanExtensionTables.Extension.class)
public @interface CleanExtensionTables {

    /**
     * 实际执行清理的 JUnit5 扩展。
     *
     * <p>通过 {@link SpringExtension#getApplicationContext} 拿到当前测试的
     * Spring 上下文，再从中取 {@link TestDataCleaner}。
     * 这样不用在每个测试类里声明字段，也不会因为多个测试类
     * 各自 new 一个 cleaner 而互相干扰（cleaner 本身无状态，但复用更省）。
     */
    class Extension implements BeforeEachCallback {

        @Override
        public void beforeEach(ExtensionContext context) {
            try {
                org.springframework.context.ApplicationContext ctx =
                        SpringExtension.getApplicationContext(context);
                TestDataCleaner cleaner = ctx.getBean(TestDataCleaner.class);
                cleaner.cleanExtensionTables();
            } catch (Exception e) {
                // 拿不到上下文（比如纯单元测试没用 Spring）时不该让测试挂：
                // 这类测试本来也不该依赖数据库
                System.err.println("[CleanExtensionTables] 跳过清理: " + e.getMessage());
            }
        }
    }
}
