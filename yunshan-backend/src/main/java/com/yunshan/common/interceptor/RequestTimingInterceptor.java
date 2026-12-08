package com.yunshan.common.interceptor;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * 只做一件事：把请求开始时间塞进 request，供操作日志算耗时。
 *
 * <p>为什么不写在 AuthInterceptor 里：鉴权是「能不能进」，计时是「花了多久」，
 * 两件事拆开，出问题时能单独关掉一个而不影响另一个。
 */
@Component
public class RequestTimingInterceptor implements HandlerInterceptor {

    public static final String ATTR_START = "reqStartMillis";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        request.setAttribute(ATTR_START, System.currentTimeMillis());
        return true;
    }
}
