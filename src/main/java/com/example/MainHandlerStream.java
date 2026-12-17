package com.example;

import com.aliyun.fc.runtime.Context;
import com.aliyun.fc.runtime.StreamRequestHandler;
import com.example.fc.mysql.service.UserService;
import com.example.fc.mysql.model.UserInfo;
import com.example.fc.mysql.model.UserSession;
import com.example.http.dao.HttpRequest;
import com.example.http.dao.HttpResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

public class MainHandlerStream implements StreamRequestHandler {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final UserService userService = new UserService();

    @Override
    public void handleRequest(InputStream inputStream, OutputStream outputStream, Context context)
            throws IOException {

        // 解析HTTP请求
        HttpRequest request = parseHttpRequest(inputStream);
        HttpResponse response = new HttpResponse();

        try {
            // 根据请求方法和路径路由到不同的处理逻辑
            String method = request.getMethod();
            String path = request.getPath();

            // 清理过期会话
            userService.cleanupExpiredSessions();

            if ("GET".equalsIgnoreCase(method)) {
                handleGetRequest(request, response, path);
            } else if ("POST".equalsIgnoreCase(method)) {
                handlePostRequest(request, response, path);
            } else if ("PUT".equalsIgnoreCase(method)) {
                handlePutRequest(request, response, path);
            } else if ("DELETE".equalsIgnoreCase(method)) {
                handleDeleteRequest(request, response, path);
            } else if ("OPTIONS".equalsIgnoreCase(method)) {
                // 处理跨域预检请求
                handleOptionsRequest(response);
            } else {
                response.setStatusCode(405);
                response.setBody("{\"code\":405,\"message\":\"Method not allowed\"}");
            }

        } catch (SQLException e) {
            // 数据库异常处理
            response.setStatusCode(500);
            ObjectNode errorNode = objectMapper.createObjectNode();
            errorNode.put("code", 500);
            errorNode.put("message", "Database error");
            errorNode.put("error", e.getMessage());
            response.setBody(errorNode.toString());
            e.printStackTrace();
        } catch (Exception e) {
            // 其他异常处理
            response.setStatusCode(500);
            ObjectNode errorNode = objectMapper.createObjectNode();
            errorNode.put("code", 500);
            errorNode.put("message", "Internal server error");
            errorNode.put("error", e.getMessage());
            response.setBody(errorNode.toString());
            e.printStackTrace();
        }

        // 构建并发送HTTP响应
        sendHttpResponse(outputStream, response);
    }

    // 处理GET请求
    private void handleGetRequest(HttpRequest request, HttpResponse response, String path)
            throws SQLException, IOException {

        // 解析查询参数
        Map<String, String> queryParams = request.getQueryParams();

        if ("/api/users".equals(path) || "/api/users/".equals(path)) {
            // 获取用户列表
            int page = getIntParam(queryParams, "page", 1);
            int size = getIntParam(queryParams, "size", 20);
            String statusStr = queryParams.get("status");

            ObjectNode result = objectMapper.createObjectNode();

            if (statusStr != null) {
                // 按状态查询用户
                int status = Integer.parseInt(statusStr);
                List<UserInfo> users = new com.example.fc.mysql.dao.UserInfoDAO().findByStatus(status);
                result.put("code", 200);
                result.put("message", "success");
                result.set("data", objectMapper.valueToTree(users));
            } else {
                // 分页查询所有用户
                List<UserInfo> users = new com.example.fc.mysql.dao.UserInfoDAO().findAll(page, size);
                int total = new com.example.fc.mysql.dao.UserInfoDAO().countAll();

                result.put("code", 200);
                result.put("message", "success");
                result.put("page", page);
                result.put("size", size);
                result.put("total", total);
                result.put("totalPages", (int) Math.ceil((double) total / size));
                result.set("data", objectMapper.valueToTree(users));
            }

            response.setStatusCode(200);
            response.setBody(result.toString());

        } else if (path.startsWith("/api/users/")) {
            // 获取单个用户
            String idStr = path.substring("/api/users/".length());
            if (!idStr.isEmpty()) {
                try {
                    long id = Long.parseLong(idStr);
                    Optional<UserInfo> userOpt = new com.example.fc.mysql.dao.UserInfoDAO().findById(id);

                    ObjectNode result = objectMapper.createObjectNode();
                    if (userOpt.isPresent()) {
                        result.put("code", 200);
                        result.put("message", "success");
                        result.set("data", objectMapper.valueToTree(userOpt.get()));
                    } else {
                        result.put("code", 404);
                        result.put("message", "User not found");
                    }
                    response.setStatusCode(result.get("code").asInt());
                    response.setBody(result.toString());
                } catch (NumberFormatException e) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"Invalid user ID format\"}");
                }
            } else {
                // 重定向到用户列表
                response.setStatusCode(301);
                response.addHeader("Location", "/api/users");
                response.setBody("");
            }

        } else if ("/api/health".equals(path)) {
            // 健康检查
            ObjectNode result = objectMapper.createObjectNode();
            result.put("code", 200);
            result.put("status", "healthy");
            result.put("timestamp", System.currentTimeMillis());
            response.setStatusCode(200);
            response.setBody(result.toString());

        } else if ("/api/validate".equals(path)) {
            // 验证token
            String token = queryParams.get("token");
            if (token != null && !token.isEmpty()) {
                boolean isValid = userService.validateToken(token);
                ObjectNode result = objectMapper.createObjectNode();
                result.put("code", 200);
                result.put("valid", isValid);
                response.setStatusCode(200);
                response.setBody(result.toString());
            } else {
                response.setStatusCode(400);
                response.setBody("{\"code\":400,\"message\":\"Token parameter is required\"}");
            }

        } else if (path.startsWith("/api/profile/")) {
            // 根据token获取用户信息
            String token = path.substring("/api/profile/".length());
            if (!token.isEmpty()) {
                Optional<UserInfo> userOpt = userService.getUserByToken(token);

                ObjectNode result = objectMapper.createObjectNode();
                if (userOpt.isPresent()) {
                    result.put("code", 200);
                    result.put("message", "success");
                    result.set("data", objectMapper.valueToTree(userOpt.get()));
                } else {
                    result.put("code", 401);
                    result.put("message", "Invalid or expired token");
                }
                response.setStatusCode(result.get("code").asInt());
                response.setBody(result.toString());
            } else {
                response.setStatusCode(400);
                response.setBody("{\"code\":400,\"message\":\"Token is required\"}");
            }

        } else {
            // API文档
            ObjectNode result = objectMapper.createObjectNode();
            result.put("code", 200);
            result.put("message", "User Management API is running");

            ObjectNode endpoints = objectMapper.createObjectNode();
            endpoints.put("GET /api/users", "Get users list (with pagination)");
            endpoints.put("GET /api/users/{id}", "Get user by ID");
            endpoints.put("GET /api/health", "Health check");
            endpoints.put("GET /api/validate?token={token}", "Validate token");
            endpoints.put("GET /api/profile/{token}", "Get user profile by token");
            endpoints.put("POST /api/login", "User login/register");
            endpoints.put("POST /api/logout?token={token}", "User logout");
            endpoints.put("PUT /api/users/{id}", "Update user (Authorization: Bearer {token})");
            endpoints.put("DELETE /api/users/{id}", "Delete user (Authorization: Bearer {token})");

            result.set("endpoints", endpoints);
            response.setStatusCode(200);
            response.setBody(result.toString());
        }
    }

    // 处理POST请求
    private void handlePostRequest(HttpRequest request, HttpResponse response, String path)
            throws SQLException, IOException {

        if ("/api/login".equals(path)) {
            // 用户登录/注册
            try {
                String body = request.getBody();
                if (body == null || body.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"Request body is required\"}");
                    return;
                }

                JsonNode jsonNode = objectMapper.readTree(body);
                UserInfo userInfo = new UserInfo();

                // 验证必填字段
                if (!jsonNode.has("openid") || jsonNode.get("openid").asText().isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"openid is required\"}");
                    return;
                }

                if (!jsonNode.has("session_key") || jsonNode.get("session_key").asText().isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"session_key is required\"}");
                    return;
                }

                // 填充用户信息
                userInfo.setOpenId(jsonNode.get("openid").asText());
                userInfo.setSessionKey(jsonNode.get("session_key").asText());

                if (jsonNode.has("unionid")) {
                    userInfo.setUnionId(jsonNode.get("unionid").asText());
                }
                if (jsonNode.has("nick_name")) {
                    userInfo.setNickName(jsonNode.get("nick_name").asText());
                }
                if (jsonNode.has("avatar_url")) {
                    userInfo.setAvatarUrl(jsonNode.get("avatar_url").asText());
                }
                if (jsonNode.has("gender")) {
                    userInfo.setGender(jsonNode.get("gender").asInt());
                }
                if (jsonNode.has("country")) {
                    userInfo.setCountry(jsonNode.get("country").asText());
                }
                if (jsonNode.has("province")) {
                    userInfo.setProvince(jsonNode.get("province").asText());
                }
                if (jsonNode.has("city")) {
                    userInfo.setCity(jsonNode.get("city").asText());
                }

                // 调用服务
                UserSession session = userService.loginOrRegister(userInfo, userInfo.getSessionKey());

                ObjectNode result = objectMapper.createObjectNode();
                result.put("code", 200);
                result.put("message", "Login successful");
                result.put("token", session.getToken());
                result.put("expires_at", session.getExpiresAt().getTime());

                response.setStatusCode(200);
                response.setBody(result.toString());

            } catch (Exception e) {
                response.setStatusCode(400);
                ObjectNode errorNode = objectMapper.createObjectNode();
                errorNode.put("code", 400);
                errorNode.put("message", "Invalid request body");
                errorNode.put("error", e.getMessage());
                response.setBody(errorNode.toString());
            }

        } else if ("/api/logout".equals(path)) {
            // 用户登出
            String token = request.getQueryParams().get("token");
            if (token != null && !token.isEmpty()) {
                boolean success = userService.logout(token);

                ObjectNode result = objectMapper.createObjectNode();
                result.put("code", 200);
                result.put("success", success);
                result.put("message", success ? "Logout successful" : "Token not found or already invalid");
                response.setStatusCode(200);
                response.setBody(result.toString());
            } else {
                response.setStatusCode(400);
                response.setBody("{\"code\":400,\"message\":\"Token parameter is required\"}");
            }

        } else {
            response.setStatusCode(404);
            response.setBody("{\"code\":404,\"message\":\"Endpoint not found\"}");
        }
    }

    // 处理PUT请求
    private void handlePutRequest(HttpRequest request, HttpResponse response, String path)
            throws SQLException, IOException {

        if (path.startsWith("/api/users/")) {
            // 更新用户信息
            String idStr = path.substring("/api/users/".length());
            if (!idStr.isEmpty()) {
                try {
                    long id = Long.parseLong(idStr);

                    // 验证授权
                    String authHeader = request.getHeader("Authorization");
                    if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                        response.setStatusCode(401);
                        response.setBody("{\"code\":401,\"message\":\"Authorization header is required (Bearer token)\"}");
                        return;
                    }

                    String token = authHeader.substring(7);
                    if (!userService.validateToken(token)) {
                        response.setStatusCode(401);
                        response.setBody("{\"code\":401,\"message\":\"Invalid or expired token\"}");
                        return;
                    }

                    // 获取要更新的用户
                    Optional<UserInfo> currentUserOpt = userService.getUserByToken(token);
                    if (!currentUserOpt.isPresent()) {
                        response.setStatusCode(401);
                        response.setBody("{\"code\":401,\"message\":\"User not found for token\"}");
                        return;
                    }

                    UserInfo currentUser = currentUserOpt.get();

                    // 只有用户自己可以更新自己的信息
                    if (currentUser.getId() != id) {
                        response.setStatusCode(403);
                        response.setBody("{\"code\":403,\"message\":\"Can only update your own profile\"}");
                        return;
                    }

                    // 解析请求体
                    String body = request.getBody();
                    if (body == null || body.isEmpty()) {
                        response.setStatusCode(400);
                        response.setBody("{\"code\":400,\"message\":\"Request body is required\"}");
                        return;
                    }

                    JsonNode jsonNode = objectMapper.readTree(body);

                    // 更新用户信息
                    if (jsonNode.has("nick_name")) {
                        currentUser.setNickName(jsonNode.get("nick_name").asText());
                    }
                    if (jsonNode.has("avatar_url")) {
                        currentUser.setAvatarUrl(jsonNode.get("avatar_url").asText());
                    }
                    if (jsonNode.has("gender")) {
                        currentUser.setGender(jsonNode.get("gender").asInt());
                    }
                    if (jsonNode.has("country")) {
                        currentUser.setCountry(jsonNode.get("country").asText());
                    }
                    if (jsonNode.has("province")) {
                        currentUser.setProvince(jsonNode.get("province").asText());
                    }
                    if (jsonNode.has("city")) {
                        currentUser.setCity(jsonNode.get("city").asText());
                    }

                    // 更新数据库
                    boolean success = new com.example.fc.mysql.dao.UserInfoDAO().updateProfile(currentUser);

                    ObjectNode result = objectMapper.createObjectNode();
                    if (success) {
                        result.put("code", 200);
                        result.put("message", "User updated successfully");
                        result.set("data", objectMapper.valueToTree(currentUser));
                    } else {
                        result.put("code", 500);
                        result.put("message", "Failed to update user");
                    }
                    response.setStatusCode(result.get("code").asInt());
                    response.setBody(result.toString());

                } catch (NumberFormatException e) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"Invalid user ID format\"}");
                } catch (Exception e) {
                    response.setStatusCode(400);
                    ObjectNode errorNode = objectMapper.createObjectNode();
                    errorNode.put("code", 400);
                    errorNode.put("message", "Invalid request body");
                    errorNode.put("error", e.getMessage());
                    response.setBody(errorNode.toString());
                }
            } else {
                response.setStatusCode(400);
                response.setBody("{\"code\":400,\"message\":\"User ID is required\"}");
            }
        } else {
            response.setStatusCode(404);
            response.setBody("{\"code\":404,\"message\":\"Endpoint not found\"}");
        }
    }

    // 处理DELETE请求
    private void handleDeleteRequest(HttpRequest request, HttpResponse response, String path)
            throws SQLException, IOException {

        if (path.startsWith("/api/users/")) {
            // 删除用户
            String idStr = path.substring("/api/users/".length());
            if (!idStr.isEmpty()) {
                try {
                    long id = Long.parseLong(idStr);

                    // 验证授权
                    String authHeader = request.getHeader("Authorization");
                    if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                        response.setStatusCode(401);
                        response.setBody("{\"code\":401,\"message\":\"Authorization header is required (Bearer token)\"}");
                        return;
                    }

                    String token = authHeader.substring(7);
                    if (!userService.validateToken(token)) {
                        response.setStatusCode(401);
                        response.setBody("{\"code\":401,\"message\":\"Invalid or expired token\"}");
                        return;
                    }

                    // 获取当前用户
                    Optional<UserInfo> currentUserOpt = userService.getUserByToken(token);
                    if (!currentUserOpt.isPresent()) {
                        response.setStatusCode(401);
                        response.setBody("{\"code\":401,\"message\":\"User not found for token\"}");
                        return;
                    }

                    UserInfo currentUser = currentUserOpt.get();

                    // 只有用户自己可以删除自己的账户
                    if (currentUser.getId() != id) {
                        response.setStatusCode(403);
                        response.setBody("{\"code\":403,\"message\":\"Can only delete your own account\"}");
                        return;
                    }

                    // 逻辑删除用户
                    boolean success = new com.example.fc.mysql.dao.UserInfoDAO().deleteByOpenId(currentUser.getOpenId());

                    ObjectNode result = objectMapper.createObjectNode();
                    if (success) {
                        result.put("code", 200);
                        result.put("message", "User deleted successfully");
                    } else {
                        result.put("code", 500);
                        result.put("message", "Failed to delete user");
                    }
                    response.setStatusCode(result.get("code").asInt());
                    response.setBody(result.toString());

                } catch (NumberFormatException e) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"Invalid user ID format\"}");
                }
            } else {
                response.setStatusCode(400);
                response.setBody("{\"code\":400,\"message\":\"User ID is required\"}");
            }
        } else {
            response.setStatusCode(404);
            response.setBody("{\"code\":404,\"message\":\"Endpoint not found\"}");
        }
    }

    // 处理OPTIONS请求（CORS预检）
    private void handleOptionsRequest(HttpResponse response) {
        response.setStatusCode(200);
        response.addHeader("Access-Control-Allow-Origin", "*");
        response.addHeader("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
        response.addHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
        response.addHeader("Access-Control-Max-Age", "86400");
        response.setBody("");
    }

    // 辅助方法：解析HTTP请求
    private HttpRequest parseHttpRequest(InputStream inputStream) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
        HttpRequest request = new HttpRequest();

        // 读取请求行
        String requestLine = reader.readLine();
        if (requestLine == null || requestLine.isEmpty()) {
            return request;
        }

        System.out.println("request line : " + requestLine);

        String[] requestParts = requestLine.split(" ");
        if (requestParts.length >= 2) {
            request.setMethod(requestParts[0]);

            // 解析路径和查询参数
            String[] pathAndQuery = requestParts[1].split("\\?", 2);
            String path = pathAndQuery[0];
            request.setPath(path);

            if (pathAndQuery.length > 1) {
                String queryString = pathAndQuery[1];
                Map<String, String> queryParams = new HashMap<>();
                String[] params = queryString.split("&");
                for (String param : params) {
                    String[] keyValue = param.split("=", 2);
                    if (keyValue.length == 2) {
                        String key = URLDecoder.decode(keyValue[0], StandardCharsets.UTF_8.name());
                        String value = URLDecoder.decode(keyValue[1], StandardCharsets.UTF_8.name());
                        queryParams.put(key, value);
                    } else if (keyValue.length == 1) {
                        String key = URLDecoder.decode(keyValue[0], StandardCharsets.UTF_8.name());
                        queryParams.put(key, "");
                    }
                }
                request.setQueryParams(queryParams);
            }
        }

        // 读取请求头
        String line;
        int contentLength = 0;
        while ((line = reader.readLine()) != null) {
            if (line.isEmpty()) {
                break; // 请求头结束
            }

            String[] headerParts = line.split(":", 2);
            if (headerParts.length == 2) {
                String headerName = headerParts[0].trim();
                String headerValue = headerParts[1].trim();
                request.addHeader(headerName, headerValue);

                if ("Content-Length".equalsIgnoreCase(headerName)) {
                    try {
                        contentLength = Integer.parseInt(headerValue);
                    } catch (NumberFormatException e) {
                        // 忽略格式错误
                    }
                }
            }
        }

        // 读取请求体
        if (contentLength > 0) {
            char[] bodyChars = new char[contentLength];
            int bytesRead = reader.read(bodyChars, 0, contentLength);
            if (bytesRead > 0) {
                String body = new String(bodyChars, 0, bytesRead);
                request.setBody(body);
            }
        }

        return request;
    }

    // 辅助方法：发送HTTP响应
    private void sendHttpResponse(OutputStream outputStream, HttpResponse response) throws IOException {
        PrintWriter writer = new PrintWriter(new OutputStreamWriter(outputStream, StandardCharsets.UTF_8));

        // 状态行
        writer.print("HTTP/1.1 ");
        writer.print(response.getStatusCode());
        writer.print(" ");
        writer.print(getStatusMessage(response.getStatusCode()));
        writer.print("\r\n");

        // 响应头
        writer.print("Content-Type: application/json; charset=utf-8\r\n");
        writer.print("Access-Control-Allow-Origin: *\r\n");

        // 添加自定义响应头
        for (Map.Entry<String, String> header : response.getHeaders().entrySet()) {
            writer.print(header.getKey());
            writer.print(": ");
            writer.print(header.getValue());
            writer.print("\r\n");
        }

        // 内容长度
        String body = response.getBody();
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        writer.print("Content-Length: ");
        writer.print(bodyBytes.length);
        writer.print("\r\n");

        // 空行分隔头和体
        writer.print("\r\n");

        // 响应体
        writer.write(body);
        writer.flush();
    }

    // 辅助方法：获取HTTP状态消息
    private String getStatusMessage(int statusCode) {
        switch (statusCode) {
            case 200: return "OK";
            case 201: return "Created";
            case 301: return "Moved Permanently";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 500: return "Internal Server Error";
            default: return "Unknown";
        }
    }

    // 辅助方法：获取整数参数
    private int getIntParam(Map<String, String> params, String key, int defaultValue) {
        String value = params.get(key);
        if (value != null && !value.isEmpty()) {
            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }
        return defaultValue;
    }
}
