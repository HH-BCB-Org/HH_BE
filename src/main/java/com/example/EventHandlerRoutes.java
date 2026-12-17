package com.example;

import com.example.fc.mysql.service.AuthService_v2;
import com.example.fc.mysql.service.QrcodeAuthService;
import com.example.fc.mysql.service.SmsAuthService;
import com.example.fc.mysql.service.SmsService;
import com.example.fc.mysql.dao.UserDAO;
import com.example.fc.mysql.model.User;
import com.example.util.JwtUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.sql.SQLException;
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
 * 
 * 新增 POST 路由:
 * - /api/auth/login       用户名密码登录
 * - /api/auth/register    注册
 * - /api/auth/wechat      微信登录
 * - /api/sms/send         发送验证码
 * - /api/sms/login        验证码登录
 * - /api/auth/qrcode      生成登录二维码
 * - /api/auth/qrcode/scan 手机扫码（需鉴权）
 * - /api/auth/qrcode/confirm 确认登录（需鉴权）
 * - /api/auth/logout      登出（需鉴权）
 * - /api/user/update      更新用户信息（需鉴权）
 */
public class EventHandlerRoutes {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    private static final AuthService_v2 authService = new AuthService_v2();
    private static final QrcodeAuthService qrcodeAuthService = new QrcodeAuthService();
    private static final SmsService smsService = new SmsService();
    private static final SmsAuthService smsAuthService = new SmsAuthService();
    private static final UserDAO userDAO = new UserDAO();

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

        // 未匹配
        return false;
    }

    // ==================== 辅助方法 ====================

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
