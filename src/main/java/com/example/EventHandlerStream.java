package com.example;

import com.aliyun.fc.runtime.Context;
import com.aliyun.fc.runtime.StreamRequestHandler;
import com.example.fc.mysql.dao.UserDAO;
import com.example.fc.mysql.model.User;
import com.example.fc.mysql.service.*;
import com.example.util.JwtUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Base64;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 伙伙多端统一后端 - 路由补丁
 *
 * 使用方式：
 * 在 EventHandlerStream 的 handleGetRequest / handlePostRequest 方法中，
 * 在现有路由判断的 else 分支前，插入对本类方法的调用。
 *
 * 或者直接合并到 EventHandlerStream 中。
 *
 * 新增 GET 路由:
 * - /api/auth/qrcode/status?ticket=xxx  查询扫码登录状态
 * - /api/user/info                     获取用户信息（需鉴权）
 * - /api/auth/refresh                  刷新Token（需鉴权）
 * - /api/auth/has_password             查询是否已设置密码（需鉴权）
 * - /api/auth/captcha                  生成图片验证码（无需鉴权）
 *
 * 新增 POST 路由:
 * - /api/auth/login                    用户名/手机号密码登录
 * - /api/auth/register                 注册
 * - /api/auth/wechat                   微信登录
 * - /api/sms/send                      发送验证码
 * - /api/sms/login                     验证码登录
 * - /api/auth/set_password             设置/修改密码（需鉴权）
 * - /api/auth/qrcode                   生成登录二维码
 * - /api/auth/qrcode/scan              手机扫码（需鉴权）
 * - /api/auth/qrcode/confirm           确认登录（需鉴权）
 * - /api/auth/logout                   登出（需鉴权）
 * - /api/user/update                   更新用户信息（需鉴权）
 * - /api/auth/password_login           手机号+密码登录（支持国家区号）
 * - /api/auth/forgot_password/send_code 忘记密码-发送短信验证码
 * - /api/auth/forgot_password/reset    忘记密码-重置密码
 */

public class EventHandlerStream implements StreamRequestHandler {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    private static final AuthService authService = new AuthService();
    private static final QrcodeAuthService qrcodeAuthService = new QrcodeAuthService();

    private static final CaptchaService captchaService = new CaptchaService();
    private static final SmsService smsService = new SmsService();
    private static final SmsAuthService smsAuthService = new SmsAuthService();
    private static final UserDAO userDAO = new UserDAO();

    /** Phase 0 新增：首登引导 / 认证状态 */
    private static final AuthStatusService authStatusService = new AuthStatusService();

    @Override
    public void handleRequest(InputStream inputStream, OutputStream outputStream, Context context)
            throws IOException {

        // 读取整个输入流
        String eventJson = readInputStream(inputStream);
        System.out.println("Received event: " + eventJson);

        // 解析函数计算事件
        EventRequest event = parseEvent(eventJson);
        System.out.println("Parsed event - Method: " + event.getMethod() + ", Path: " + event.getPath() + ",body: " + event.getBody());

        // 构建HTTP响应
        EventResponse response = new EventResponse();

        try {

            // 处理请求
            processRequest(event, response);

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

        // 设置默认响应头
        response.addHeader("Content-Type", "application/json; charset=utf-8");
        response.addHeader("Access-Control-Allow-Origin", "*");
        response.addHeader("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
        response.addHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");

        // 序列化响应为JSON
        String responseJson = objectMapper.writeValueAsString(response);

        // 写入输出流
        OutputStreamWriter writer = new OutputStreamWriter(outputStream, StandardCharsets.UTF_8);
        writer.write(responseJson);
        writer.flush();
    }

    // 读取输入流
    private String readInputStream(InputStream inputStream) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
        StringBuilder stringBuilder = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            stringBuilder.append(line);
        }
        return stringBuilder.toString();
    }

    // 解析函数计算事件
    private EventRequest parseEvent(String eventJson) throws IOException {
        EventRequest event = new EventRequest();

        if (eventJson == null || eventJson.trim().isEmpty()) {
            return event;
        }

        JsonNode root = objectMapper.readTree(eventJson);

        // 解析HTTP方法
        if (root.has("requestContext") && root.get("requestContext").has("http")) {
            JsonNode httpNode = root.get("requestContext").get("http");
            if (httpNode.has("method")) {
                event.setMethod(httpNode.get("method").asText());
            }
        }

        // 解析路径
        if (root.has("rawPath")) {
            event.setPath(root.get("rawPath").asText());
        } else if (root.has("requestContext") && root.get("requestContext").has("http")) {
            JsonNode httpNode = root.get("requestContext").get("http");
            if (httpNode.has("path")) {
                event.setPath(httpNode.get("path").asText());
            }
        }

        // 解析请求头
        if (root.has("headers")) {
            JsonNode headersNode = root.get("headers");
            Map<String, String> headers = new HashMap<>();
            Iterator<Map.Entry<String, JsonNode>> fields = headersNode.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                headers.put(field.getKey(), field.getValue().asText());
            }
            event.setHeaders(headers);
        }

        // 解析查询参数
        if (root.has("queryParameters")) {
            JsonNode queryNode = root.get("queryParameters");
            Map<String, String> queryParams = new HashMap<>();
            Iterator<Map.Entry<String, JsonNode>> fields = queryNode.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                queryParams.put(field.getKey(), field.getValue().asText());
            }
            event.setQueryParameters(queryParams);
        }

        // 解析请求体
        if (root.has("body")) {
            String body = root.get("body").asText();
            if (!body.isEmpty()) {
                // 检查是否Base64编码
                boolean isBase64Encoded = root.has("isBase64Encoded") &&
                        root.get("isBase64Encoded").asBoolean();

                System.out.println("Request body isBase64Encoded: " + isBase64Encoded);

                if (isBase64Encoded) {
                    // Base64解码
                    byte[] decodedBytes = Base64.getDecoder().decode(body);
                    event.setBody(new String(decodedBytes, StandardCharsets.UTF_8));
                } else {
                    event.setBody(body);
                }
            }
        }

        return event;
    }

    // 处理请求
    private void processRequest(EventRequest request, EventResponse response)
            throws SQLException, IOException {

        String method = request.getMethod();
        String path = request.getPath();
        Map<String, String> queryParams = request.getQueryParameters();

        if ("OPTIONS".equalsIgnoreCase(method)) {
            // CORS 预检请求：返回 204 + CORS 头，让浏览器放行实际请求
            response.setStatusCode(204);
            response.setBody("");
            response.addHeader("Access-Control-Max-Age", "86400");
        } else if ("GET".equalsIgnoreCase(method)) {
            boolean handled = handleGetRequest(request, response, path, queryParams);
            if (!handled) {
                writeNotFound(response, path);
            }
        } else if ("POST".equalsIgnoreCase(method)) {
            boolean handled = handlePostRequest(request, response, path, queryParams);
            if (!handled) {
                writeNotFound(response, path);
            }
        } else {
            response.setStatusCode(405);
            response.setBody("{\"code\":405,\"message\":\"Method not allowed\"}");
        }
    }

    // ==================== GET 路由 ====================

    /**
     * 处理新增的 GET 路由
     * 返回 true 表示已处理，false 表示未匹配，交给上层继续判断
     */
    public static boolean handleGetRequest(EventRequest request, EventResponse response,
                                           String path, Map<String, String> queryParams)
            throws SQLException, IOException {

        // ---------- 扫码登录状态查询（无需鉴权） ----------
        if ("/api/auth/qrcode/status".equals(path)) {
            String ticket = queryParams.get("ticket");
            if (ticket == null || ticket.isEmpty()) {
                response.setStatusCode(400);
                response.setBody("{\"code\":400,\"message\":\"ticket参数不能为空\"}");
                return true;
            }
            String result = qrcodeAuthService.checkQrCodeStatus(ticket);
            response.setStatusCode(200);
            response.setBody(result);
            return true;
        }

        // ---------- 获取用户信息（需鉴权） ----------
        if ("/api/user/info".equals(path)) {
            Long userId = validateTokenAndGetUserId(request, response);
            if (userId == null) return true;

            User user = userDAO.getUserById(userId);
            ObjectNode result = objectMapper.createObjectNode();
            if (user != null) {
                result.put("code", 200);
                result.put("message", "success");
                result.set("data", objectMapper.readTree(user.toSecureJson()));
            } else {
                result.put("code", 404);
                result.put("message", "用户不存在");
            }
            response.setStatusCode(result.get("code").asInt());
            response.setBody(result.toString());
            return true;
        }

        // ---------- 刷新 Token（需鉴权） ----------
        if ("/api/auth/refresh".equals(path)) {
            String authHeader = request.getHeaders().get("Authorization");
            if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                response.setStatusCode(401);
                response.setBody("{\"code\":401,\"message\":\"请先登录\"}");
                return true;
            }
            String token = authHeader.substring(7);
            String result = authService.refreshToken(token);
            response.setStatusCode(200);
            response.setBody(result);
            return true;
        }

        // ---------- 获取积分（需鉴权） ----------
        if ("/api/points".equals(path)) {
            Long userId = validateTokenAndGetUserId(request, response);
            if (userId == null) return true;

            int points = userDAO.getPoints(userId);
            ObjectNode result = objectMapper.createObjectNode();
            result.put("code", 200);
            result.put("points", points);
            response.setStatusCode(200);
            response.setBody(result.toString());
            return true;
        }

        // ---------- 生成图片验证码（无需鉴权） ----------
        if ("/api/auth/captcha".equals(path)) {
            try {
                String result = captchaService.generateCaptcha();
                response.setStatusCode(200);
                response.setBody(result);
            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"生成验证码失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 首登引导：认证状态（需鉴权） ----------
        if ("/api/user/auth-status".equals(path)) {
            Long userId = validateTokenAndGetUserId(request, response);
            if (userId == null) return true;

            String result = authStatusService.getAuthStatus(userId);

            // AuthStatusService 内部用业务 code 表达错误（401/404/500），
            // 这里把业务 code 同步到 HTTP 状态，前端 api.js 才能正确判断
            int bizCode = 200;
            try {
                JsonNode node = objectMapper.readTree(result);
                if (node.has("code")) {
                    bizCode = node.get("code").asInt();
                }
            } catch (Exception ignore) {
                // 解析失败按成功处理，body 原样返回
            }

            response.setStatusCode(bizCode >= 400 ? bizCode : 200);
            response.setBody(result);
            return true;
        }

        // 未匹配
        return false;
    }

    // ==================== POST 路由 ====================

    /**
     * 处理新增的 POST 路由
     * 返回 true 表示已处理，false 表示未匹配，交给上层继续判断
     */
    public static boolean handlePostRequest(EventRequest request, EventResponse response,
                                            String path, Map<String, String> queryParams)
            throws SQLException, IOException {

        String body = request.getBody();

        // ---------- 用户名密码登录 ----------
        if ("/api/auth/login".equals(path)) {
            try {
                if (body == null || body.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"请求体不能为空\"}");
                    return true;
                }
                JsonNode jsonNode = objectMapper.readTree(body);
                String username = jsonNode.path("username").asText(null);
                String password = jsonNode.path("password").asText(null);
                String platform = jsonNode.path("platform").asText("web");

                if (username == null || username.isEmpty() || password == null || password.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"用户名和密码不能为空\"}");
                    return true;
                }

                String result = authService.login(username, password, platform);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"登录失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 注册 ----------
        if ("/api/auth/register".equals(path)) {
            try {
                if (body == null || body.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"请求体不能为空\"}");
                    return true;
                }
                JsonNode jsonNode = objectMapper.readTree(body);
                String username = jsonNode.path("username").asText(null);
                String password = jsonNode.path("password").asText(null);
                String phone = jsonNode.path("phone").asText(null);

                if (username == null || username.isEmpty() || password == null || password.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"用户名和密码不能为空\"}");
                    return true;
                }

                String result = authService.register(username, password, phone);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"注册失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 微信登录 ----------
        if ("/api/auth/wechat".equals(path)) {
            try {
                if (body == null || body.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"请求体不能为空\"}");
                    return true;
                }
                JsonNode jsonNode = objectMapper.readTree(body);
                String code = jsonNode.path("code").asText(null);
                String platform = jsonNode.path("platform").asText("miniprogram");

                if (code == null || code.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"微信授权码不能为空\"}");
                    return true;
                }

                String result = authService.wechatLogin(code, platform);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"微信登录失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 发送短信验证码 ----------
        if ("/api/sms/send".equals(path)) {
            try {
                if (body == null || body.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"请求体不能为空\"}");
                    return true;
                }
                JsonNode jsonNode = objectMapper.readTree(body);
                String phone = jsonNode.path("phone").asText(null);

                if (phone == null || phone.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"手机号不能为空\"}");
                    return true;
                }

                String result = smsService.sendSmsCode(phone);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"发送验证码失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 验证码登录 ----------
        if ("/api/sms/login".equals(path)) {
            try {
                if (body == null || body.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"请求体不能为空\"}");
                    return true;
                }
                JsonNode jsonNode = objectMapper.readTree(body);
                String phone = jsonNode.path("phone").asText(null);
                String smsCode = jsonNode.path("code").asText(null);
                String platform = jsonNode.path("platform").asText("web");

                if (phone == null || phone.isEmpty() || smsCode == null || smsCode.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"手机号和验证码不能为空\"}");
                    return true;
                }

                String result = smsAuthService.smsLogin(phone, smsCode, platform);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"登录失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 设置/修改密码（需鉴权） ----------
        if ("/api/auth/set_password".equals(path)) {
            try {
                Long userId = validateTokenAndGetUserId(request, response);
                if (userId == null) return true;

                if (body == null || body.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"请求体不能为空\"}");
                    return true;
                }
                JsonNode jsonNode = objectMapper.readTree(body);
                String oldPassword = jsonNode.path("old_password").asText(null);
                String newPassword = jsonNode.path("new_password").asText(null);

                if (newPassword == null || newPassword.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"新密码不能为空\"}");
                    return true;
                }

                String result = authService.setPassword(userId, oldPassword, newPassword);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"设置密码失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 生成登录二维码 ----------
        if ("/api/auth/qrcode".equals(path)) {
            try {
                String platform = "web";
                if (body != null && !body.isEmpty()) {
                    JsonNode jsonNode = objectMapper.readTree(body);
                    platform = jsonNode.path("platform").asText("web");
                }
                String result = qrcodeAuthService.createQrCode(platform);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"生成二维码失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 手机扫码（需鉴权） ----------
        if ("/api/auth/qrcode/scan".equals(path)) {
            try {
                String authHeader = request.getHeaders().get("Authorization");
                if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                    response.setStatusCode(401);
                    response.setBody("{\"code\":401,\"message\":\"请先登录\"}");
                    return true;
                }

                if (body == null || body.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"请求体不能为空\"}");
                    return true;
                }
                JsonNode jsonNode = objectMapper.readTree(body);
                String ticket = jsonNode.path("ticket").asText(null);

                if (ticket == null || ticket.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"ticket不能为空\"}");
                    return true;
                }

                String result = qrcodeAuthService.scanQrCode(ticket, authHeader);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"扫码失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 确认登录（需鉴权） ----------
        if ("/api/auth/qrcode/confirm".equals(path)) {
            try {
                String authHeader = request.getHeaders().get("Authorization");
                if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                    response.setStatusCode(401);
                    response.setBody("{\"code\":401,\"message\":\"请先登录\"}");
                    return true;
                }

                if (body == null || body.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"请求体不能为空\"}");
                    return true;
                }
                JsonNode jsonNode = objectMapper.readTree(body);
                String ticket = jsonNode.path("ticket").asText(null);

                if (ticket == null || ticket.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"ticket不能为空\"}");
                    return true;
                }

                String result = qrcodeAuthService.confirmQrCode(ticket, authHeader);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"确认登录失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 登出（需鉴权） ----------
        if ("/api/auth/logout".equals(path)) {
            try {
                String authHeader = request.getHeaders().get("Authorization");
                if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                    response.setStatusCode(401);
                    response.setBody("{\"code\":401,\"message\":\"请先登录\"}");
                    return true;
                }

                String token = authHeader.substring(7);
                Long userId = JwtUtil.getUserIdFromToken(token);
                String result = authService.logout(token, userId);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"登出失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 查询是否已设置密码（需鉴权） ----------
        if ("/api/auth/has_password".equals(path)) {
            try {
                Long userId = validateTokenAndGetUserId(request, response);
                if (userId == null) return true;

                String result = authService.hasPassword(userId);
                response.setStatusCode(200);
                response.setBody(result);
            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"查询失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 更新用户信息（需鉴权） ----------
        if ("/api/user/update".equals(path)) {
            try {
                Long userId = validateTokenAndGetUserId(request, response);
                if (userId == null) return true;

                if (body == null || body.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"请求体不能为空\"}");
                    return true;
                }
                JsonNode jsonNode = objectMapper.readTree(body);

                String nickname = jsonNode.path("nickname").asText(null);
                String avatar = jsonNode.path("avatar").asText(null);
                Integer gender = jsonNode.has("gender") ? jsonNode.get("gender").asInt() : null;

                String result = authService.updateUserInfo(userId, nickname, avatar, gender);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"更新失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 手机号+密码登录（支持国家区号） ----------
        if ("/api/auth/password_login".equals(path)) {
            try {
                if (body == null || body.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"请求体不能为空\"}");
                    return true;
                }
                JsonNode jsonNode = objectMapper.readTree(body);
                String phone = jsonNode.path("phone").asText(null);
                String countryCode = jsonNode.path("country_code").asText("86");
                String password = jsonNode.path("password").asText(null);
                String platform = jsonNode.path("platform").asText("web");

                if (phone == null || phone.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"手机号不能为空\"}");
                    return true;
                }
                if (password == null || password.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"密码不能为空\"}");
                    return true;
                }

                String result = authService.passwordLogin(phone, countryCode, password, platform);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"登录失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 忘记密码 - 发送短信验证码 ----------
        if ("/api/auth/forgot_password/send_code".equals(path)) {
            try {
                if (body == null || body.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"请求体不能为空\"}");
                    return true;
                }
                JsonNode jsonNode = objectMapper.readTree(body);
                String phone = jsonNode.path("phone").asText(null);
                String countryCode = jsonNode.path("country_code").asText("86");

                if (phone == null || phone.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"手机号不能为空\"}");
                    return true;
                }

                String result = authService.forgotPasswordSendCode(phone, countryCode);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"发送验证码失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // ---------- 忘记密码 - 重置密码 ----------
        if ("/api/auth/forgot_password/reset".equals(path)) {
            try {
                if (body == null || body.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"请求体不能为空\"}");
                    return true;
                }
                JsonNode jsonNode = objectMapper.readTree(body);
                String phone = jsonNode.path("phone").asText(null);
                String countryCode = jsonNode.path("country_code").asText("86");
                String smsCode = jsonNode.path("sms_code").asText(null);
                String newPassword = jsonNode.path("new_password").asText(null);

                if (phone == null || phone.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"手机号不能为空\"}");
                    return true;
                }
                if (smsCode == null || smsCode.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"验证码不能为空\"}");
                    return true;
                }
                if (newPassword == null || newPassword.isEmpty()) {
                    response.setStatusCode(400);
                    response.setBody("{\"code\":400,\"message\":\"新密码不能为空\"}");
                    return true;
                }

                String result = authService.forgotPasswordReset(phone, countryCode, smsCode, newPassword);
                response.setStatusCode(200);
                response.setBody(result);

            } catch (Exception e) {
                response.setStatusCode(500);
                response.setBody("{\"code\":500,\"message\":\"重置密码失败: " + e.getMessage() + "\"}");
                e.printStackTrace();
            }
            return true;
        }

        // 未匹配
        return false;
    }

    // ==================== 辅助方法 ====================

    /**
     * 未匹配路由统一返回 404
     *
     * 之前 EventResponse 默认是 200 + "{}"，前端 api.js 会把这种响应当成成功，
     * 拿到一个空 data 却以为调用通了，非常难排查。这里显式返回 404。
     */
    private void writeNotFound(EventResponse response, String path) throws IOException {
        response.setStatusCode(404);
        ObjectNode node = objectMapper.createObjectNode();
        node.put("code", 404);
        node.put("message", "接口不存在: " + path);
        response.setBody(node.toString());
    }

    /**
     * 验证 Authorization 头并返回 userId
     * 如果验证失败，已经向 response 写入了错误响应，返回 null
     */
    private static Long validateTokenAndGetUserId(EventRequest request, EventResponse response)
            throws IOException {
        String authHeader = request.getHeaders().get("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            response.setStatusCode(401);
            response.setBody("{\"code\":401,\"message\":\"请先登录\"}");
            return null;
        }

        String token = authHeader.substring(7);

        // 验证 JWT
        if (JwtUtil.validateToken(token) == null) {
            response.setStatusCode(401);
            response.setBody("{\"code\":401,\"message\":\"Token无效\"}");
            return null;
        }

        if (JwtUtil.isTokenExpired(token)) {
            response.setStatusCode(401);
            response.setBody("{\"code\":401,\"message\":\"Token已过期\"}");
            return null;
        }

        // 检查黑名单
        String checkBlacklistSql = "SELECT COUNT(*) as cnt FROM token_blacklist WHERE token = ?";
        try (java.sql.Connection conn = com.example.fc.mysql.DatabaseManager.getConnection();
             java.sql.PreparedStatement blackStmt = conn.prepareStatement(checkBlacklistSql)) {
            blackStmt.setString(1, token);
            try (java.sql.ResultSet rs = blackStmt.executeQuery()) {
                if (rs.next() && rs.getInt("cnt") > 0) {
                    response.setStatusCode(401);
                    response.setBody("{\"code\":401,\"message\":\"Token已失效\"}");
                    return null;
                }
            }
        } catch (SQLException e) {
            System.err.println("黑名单检查异常: " + e.getMessage());
        }

        Long userId = JwtUtil.getUserIdFromToken(token);
        if (userId == null) {
            response.setStatusCode(401);
            response.setBody("{\"code\":401,\"message\":\"Token解析失败\"}");
            return null;
        }

        // 检查用户是否存在且未被禁用
        User user = userDAO.getUserById(userId);
        if (user == null) {
            response.setStatusCode(401);
            response.setBody("{\"code\":401,\"message\":\"用户不存在\"}");
            return null;
        }

        if (user.getStatus() != null && user.getStatus() == 1) {
            response.setStatusCode(403);
            response.setBody("{\"code\":403,\"message\":\"账号已被禁用\"}");
            return null;
        }

        return userId;
    }


}

// 事件请求包装类
class EventRequest {
    private String method = "GET";
    private String path = "/";
    private Map<String, String> headers = new HashMap<>();
    private Map<String, String> queryParameters = new HashMap<>();
    private String body = "";

    public String getMethod() {
        return method;
    }

    public void setMethod(String method) {
        this.method = method;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public Map<String, String> getHeaders() {
        return headers;
    }

    public void setHeaders(Map<String, String> headers) {
        this.headers = headers;
    }

    public Map<String, String> getQueryParameters() {
        return queryParameters;
    }

    public void setQueryParameters(Map<String, String> queryParameters) {
        this.queryParameters = queryParameters;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }
}

// 事件响应包装类（符合函数计算响应格式）
class EventResponse {
    private int statusCode = 200;
    private Map<String, String> headers = new HashMap<>();
    private String body = "{}";
    private boolean isBase64Encoded = false;

    public int getStatusCode() {
        return statusCode;
    }

    public void setStatusCode(int statusCode) {
        this.statusCode = statusCode;
    }

    public Map<String, String> getHeaders() {
        return headers;
    }

    public void addHeader(String name, String value) {
        this.headers.put(name, value);
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public boolean isBase64Encoded() {
        return isBase64Encoded;
    }

    public void setBase64Encoded(boolean base64Encoded) {
        isBase64Encoded = base64Encoded;
    }
}