package com.yunshan.mock;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 模拟定位组件：固定返回一个坐标，不调用任何地图服务。
 */
@Component
public class MockLocationComponent {

    private static final double LATITUDE = 22.540501;
    private static final double LONGITUDE = 113.934457;

    public Map<String, Object> current() {
        Map<String, Object> location = new LinkedHashMap<>();
        location.put("shopName", "云膳小馆（科技园店）");
        location.put("address", "广东省深圳市南山区科技园南路 8 号");
        location.put("latitude", LATITUDE);
        location.put("longitude", LONGITUDE);
        location.put("distanceKm", 1.2);
        location.put("deliveryMinutes", 28);
        return location;
    }
}
