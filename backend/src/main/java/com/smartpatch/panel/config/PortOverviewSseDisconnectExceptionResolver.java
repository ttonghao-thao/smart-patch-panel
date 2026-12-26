package com.smartpatch.panel.config;

import com.smartpatch.panel.controller.PortOverviewRealtimeController;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.util.DisconnectedClientHelper;

final class PortOverviewSseDisconnectExceptionResolver implements HandlerExceptionResolver {
    @Override
    public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
                                         Object handler, Exception error) {
        if (request.getDispatcherType() == DispatcherType.ASYNC && response.isCommitted()
                && handler instanceof HandlerMethod method
                && PortOverviewRealtimeController.class.isAssignableFrom(method.getBeanType())
                && method.getMethod().getName().equals("events")
                && error instanceof IOException
                && DisconnectedClientHelper.isClientDisconnectedException(error)) {
            // The broadcaster already removed the connection. Never render into the closed stream.
            return new ModelAndView();
        }
        return null;
    }
}
