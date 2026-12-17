package com.example;

import com.aliyun.fc.runtime.Context;
import com.aliyun.fc.runtime.HttpRequestHandler;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;

public class SimpleHttpHandler implements HttpRequestHandler {
    // 方法签名必须完全一致
    @Override
    public void handleRequest(HttpServletRequest request,
                              HttpServletResponse response,
                              Context context)
            throws IOException, ServletException {

        // 设置响应
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");

        PrintWriter writer = response.getWriter();
        writer.write("{\"status\":\"success\",\"message\":\"Hello from FC Java 11\"}");
        writer.flush();
    }
}
