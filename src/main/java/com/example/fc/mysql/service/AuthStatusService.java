package com.example.fc.mysql.service;

import com.example.fc.mysql.DatabaseManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 首登引导 / 账户认证状态
 *
 * 对应前端 hh_post_logon.html 的 4 步引导：
 *   1. 手机号 + 密码
 *   2. 邮箱
 *   3. 微信
 *   4. 实名认证
 *
 * 返回结构（前端直接消费）：
 * {
 *   "code": 200,
 *   "message": "success",
 *   "data": {
 *     "steps": {
 *       "1": {"status":"done","needsPassword":false,"data":{"phone":"+86 138****5678"}},
 *       "2": {"status":"todo","data":null},
 *       "3": {"status":"done","data":{"channel":"wechat"}},
 *       "4": {"status":"todo","data":null}
 *     }
 *   }
 * }
 *
 * status 取值：done / todo / skipped
 */
public class AuthStatusService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public String getAuthStatus(Long userId) {
        if (userId == null) {
            return "{\"code\":401,\"message\":\"请先登录\"}";
        }

        try (Connection conn = DatabaseManager.getConnection()) {

            // 先尝试完整字段查询；如果数据库还没执行 Phase 0 迁移，
            // 会自动降级到基础字段，保证接口不 500。
            String sqlFull = "SELECT phone, password_hash, email, email_verified, "
                    + "realname_status, wechat_mini_openid, wechat_mp_openid, wechat_unionid "
                    + "FROM users WHERE user_id = ?";

            String sqlBasic = "SELECT phone, password_hash, "
                    + "wechat_mini_openid, wechat_mp_openid, wechat_unionid "
                    + "FROM users WHERE user_id = ?";

            boolean fullSchema = true;
            ResultSet rs = null;
            PreparedStatement stmt = null;

            try {
                stmt = conn.prepareStatement(sqlFull);
                stmt.setLong(1, userId);
                rs = stmt.executeQuery();
            } catch (SQLException e) {
                // 字段不存在 → 降级
                fullSchema = false;
                if (rs != null) { try { rs.close(); } catch (Exception ignore) {} }
                if (stmt != null) { try { stmt.close(); } catch (Exception ignore) {} }

                stmt = conn.prepareStatement(sqlBasic);
                stmt.setLong(1, userId);
                rs = stmt.executeQuery();
            }

            if (rs == null || !rs.next()) {
                return "{\"code\":404,\"message\":\"用户不存在\"}";
            }

            String phone = rs.getString("phone");
            String passwordHash = rs.getString("password_hash");

            String email = null;
            int emailVerified = 0;
            int realnameStatus = 0;

            if (fullSchema) {
                email = rs.getString("email");
                emailVerified = rs.getInt("email_verified");
                realnameStatus = rs.getInt("realname_status");
            }

            String miniOpenid = rs.getString("wechat_mini_openid");
            String mpOpenid = rs.getString("wechat_mp_openid");
            String unionid = rs.getString("wechat_unionid");

            try { rs.close(); } catch (Exception ignore) {}
            try { stmt.close(); } catch (Exception ignore) {}

            ObjectNode root = MAPPER.createObjectNode();
            root.put("code", 200);
            root.put("message", "success");

            ObjectNode data = root.putObject("data");
            ObjectNode steps = data.putObject("steps");

            /* ---------- Step 1：手机号 + 密码 ---------- */
            ObjectNode step1 = steps.putObject("1");
            boolean hasPhone = notEmpty(phone);
            boolean hasPassword = notEmpty(passwordHash);

            if (hasPhone && hasPassword) {
                step1.put("status", "done");
                step1.put("needsPassword", false);
                ObjectNode d1 = step1.putObject("data");
                d1.put("phone", maskPhone(phone));
            } else {
                step1.put("status", "todo");
                step1.put("needsPassword", hasPhone && !hasPassword);
                if (hasPhone) {
                    ObjectNode d1 = step1.putObject("data");
                    d1.put("phone", maskPhone(phone));
                } else {
                    step1.putNull("data");
                }
            }

            /* ---------- Step 2：邮箱 ---------- */
            ObjectNode step2 = steps.putObject("2");
            if (notEmpty(email) && emailVerified == 1) {
                step2.put("status", "done");
                ObjectNode d2 = step2.putObject("data");
                d2.put("email", maskEmail(email));
            } else {
                step2.put("status", "todo");
                step2.putNull("data");
            }

            /* ---------- Step 3：微信 ---------- */
            ObjectNode step3 = steps.putObject("3");
            boolean hasWechat = notEmpty(miniOpenid) || notEmpty(mpOpenid) || notEmpty(unionid);
            if (hasWechat) {
                step3.put("status", "done");
                ObjectNode d3 = step3.putObject("data");
                d3.put("channel", "wechat");
            } else {
                step3.put("status", "todo");
                step3.putNull("data");
            }

            /* ---------- Step 4：实名 ---------- */
            ObjectNode step4 = steps.putObject("4");
            if (realnameStatus == 2) {
                step4.put("status", "done");
                ObjectNode d4 = step4.putObject("data");
                d4.put("verified", true);
            } else {
                step4.put("status", "todo");
                step4.putNull("data");
            }

            return root.toString();

        } catch (SQLException e) {
            System.err.println("getAuthStatus error: " + e.getMessage());
            return "{\"code\":500,\"message\":\"查询认证状态失败\"}";
        } catch (Exception e) {
            System.err.println("getAuthStatus unexpected error: " + e.getMessage());
            return "{\"code\":500,\"message\":\"服务异常\"}";
        }
    }

    /* ===================== 工具方法 ===================== */

    private static boolean notEmpty(String s) {
        return s != null && !s.trim().isEmpty();
    }

    /**
     * 手机号脱敏
     * 13800138000      → 138****8000
     * +85251234567     → +852****4567
     */
    private static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone == null ? "" : phone;
        }

        if (phone.startsWith("+")) {
            // +区号 + 号码
            int idx = phone.indexOf(' ');
            String prefix;
            String number;
            if (idx > 0) {
                prefix = phone.substring(0, idx);
                number = phone.substring(idx + 1);
            } else {
                // 没有空格，按 +852 / +86 粗略拆分
                int split = phone.startsWith("+852") ? 4 : 3;
                prefix = phone.substring(0, split);
                number = phone.substring(split);
            }
            if (number.length() <= 4) {
                return prefix + " " + number;
            }
            return prefix + " " + number.substring(0, 2)
                    + "****" + number.substring(number.length() - 4);
        }

        if (phone.length() == 11) {
            return phone.substring(0, 3) + "****" + phone.substring(7);
        }

        return phone.substring(0, 2) + "****"
                + phone.substring(phone.length() - 4);
    }

    /**
     * 邮箱脱敏
     * zhangsan@example.com → z***@example.com
     */
    private static String maskEmail(String email) {
        if (email == null) {
            return "";
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return email;
        }
        String name = email.substring(0, at);
        String domain = email.substring(at);
        if (name.length() <= 1) {
            return name + "***" + domain;
        }
        return name.charAt(0) + "***" + domain;
    }
}
