package com.example.fc.mysql.service;

import com.aliyun.dypnsapi20170525.Client;
import com.aliyun.dypnsapi20170525.models.SendSmsVerifyCodeRequest;
import com.aliyun.dypnsapi20170525.models.SendSmsVerifyCodeResponse;
import com.aliyun.dypnsapi20170525.models.CheckSmsVerifyCodeRequest;
import com.aliyun.dypnsapi20170525.models.CheckSmsVerifyCodeResponse;
import com.aliyun.teaopenapi.models.Config;
import com.aliyun.teautil.models.RuntimeOptions;
import com.example.fc.mysql.DatabaseManager;

import java.sql.*;
import java.util.HashMap;
import java.util.Map;

/**
 * 短信验证码服务 —— 使用阿里云「号码认证服务」(dypnsapi)
 *
 * 【重要】不是 dysmsapi（传统短信服务），是 dypnsapi（号码认证服务）。
 * 个人认证账号可直接使用，无需企业资质、无需签名报备。
 * 验证码由阿里云平台自动生成和校验，本地只负责频率控制。
 *
 * 依赖：阿里云号码认证 SDK（dypnsapi20170525）
 * Maven:
 *   <dependency>
 *     <groupId>com.aliyun</groupId>
 *     <artifactId>dypnsapi20170525</artifactId>
 *     <version>最新版本</version>
 *   </dependency>
 *
 * 环境变量：
 *   ALIBABA_CLOUD_ACCESS_KEY_ID
 *   ALIBABA_CLOUD_ACCESS_KEY_SECRET
 *   SMS_SIGN_NAME       （可选，默认「阿里云」，你的签名是「恒创联众」）
 *   SMS_TEMPLATE_CODE    （可选，默认「100001」）
 *
 * 数据库表（仅用于频率控制，不存验证码）：
 *   sms_send_log (phone VARCHAR, sent_at DATETIME)
 */
public class SmsService {

    private static final int CODE_EXPIRE_SECONDS = 5 * 60; // 验证码有效期 5 分钟
    private static final int SEND_INTERVAL_SECONDS = 60;   // 同一号码两次发送间隔
    private static final int DAILY_SEND_LIMIT = 10;        // 同一号码每日发送上限

    // ==================== 公开方法 ====================

    /**
     * 发送短信验证码
     * 被 EventHandlerStream 的 /api/sms/send 路由调用
     *
     * @param phone 手机号（大陆11位）
     * @return JSON 字符串 {"code":200,"message":"验证码已发送"} 等
     */
    public String sendSmsCode(String phone) {
        Map<String, Object> result = new HashMap<>();

        try {
            // 1. 校验手机号格式
            if (!isValidPhone(phone)) {
                result.put("code", 400);
                result.put("message", "手机号格式不正确");
                return toJson(result);
            }

            // 2. 检查发送频率限制（60秒内不能重复发送）
            if (isWithinSendInterval(phone)) {
                result.put("code", 429);
                result.put("message", "发送过于频繁，请60秒后再试");
                return toJson(result);
            }

            // 3. 检查每日发送上限
            if (isExceedDailyLimit(phone)) {
                result.put("code", 429);
                result.put("message", "今日发送次数已达上限");
                return toJson(result);
            }

            // 4. 调用阿里云号码认证服务发送验证码
            boolean sendSuccess = sendSmsVerifyCode(phone);

            if (sendSuccess) {
                // 记录发送次数（仅用于频率控制）
                recordSendAttempt(phone);
                result.put("code", 200);
                result.put("message", "验证码已发送");
            } else {
                result.put("code", 500);
                result.put("message", "短信发送失败，请稍后重试");
            }

        } catch (SQLException e) {
            result.put("code", 500);
            result.put("message", "数据库错误: " + e.getMessage());
        } catch (Exception e) {
            result.put("code", 500);
            result.put("message", "系统错误: " + e.getMessage());
        }

        return toJson(result);
    }

    /**
     * 校验短信验证码
     * 委托阿里云号码认证服务校验，验证码由平台管理
     *
     * @param phone 手机号
     * @param code  用户输入的验证码
     * @return true-验证通过，false-验证失败
     */
    public boolean verifySmsCode(String phone, String code) {
        try {
            Client client = createDypnsClient();

            CheckSmsVerifyCodeRequest request = new CheckSmsVerifyCodeRequest()
                    .setPhoneNumber(phone)
                    .setVerifyCode(code);

            CheckSmsVerifyCodeResponse response = client.checkSmsVerifyCodeWithOptions(
                    request, new RuntimeOptions());

            String responseCode = response.getBody().getCode();
            if ("OK".equals(responseCode)) {
                System.out.println("[SmsService] 验证码校验通过: " + phone);
                return true;
            } else {
                System.err.println("[SmsService] 验证码校验失败: " + responseCode
                        + " - " + response.getBody().getMessage());
                return false;
            }

        } catch (Exception e) {
            System.err.println("[SmsService] 验证码校验异常: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }

    // ==================== 核心：调用阿里云 dypnsapi ====================

    /**
     * 发送验证码（使用 dypnsapi 的 SendSmsVerifyCode API）
     * 验证码由阿里云自动生成，不需要本地生成和存储
     */
    private boolean sendSmsVerifyCode(String phone) {
        try {
            Client client = createDypnsClient();

            String signName = System.getenv("SMS_SIGN_NAME");
            if (signName == null || signName.isEmpty()) {
                signName = "阿里云";
            }
            String templateCode = System.getenv("SMS_TEMPLATE_CODE");
            if (templateCode == null || templateCode.isEmpty()) {
                templateCode = "100001";
            }

            System.out.println("[SmsService] 发送验证码 - phone: " + phone
                    + ", signName: " + signName + ", templateCode: " + templateCode);

            SendSmsVerifyCodeRequest request = new SendSmsVerifyCodeRequest()
                    .setPhoneNumber(phone)
                    .setSignName(signName)
                    .setTemplateCode(templateCode)
                    .setTemplateParam("{\"code\":\"##code##\",\"min\":\"" + (CODE_EXPIRE_SECONDS / 60) + "\"}")
                    .setValidTime((long) CODE_EXPIRE_SECONDS);

            SendSmsVerifyCodeResponse response = client.sendSmsVerifyCodeWithOptions(
                    request, new RuntimeOptions());

            String responseCode = response.getBody().getCode();
            if ("OK".equals(responseCode)) {
                System.out.println("[SmsService] 验证码发送成功: " + phone);
                return true;
            } else {
                System.err.println("[SmsService] 验证码发送失败: " + responseCode
                        + " - " + response.getBody().getMessage());
                return false;
            }

        } catch (Exception e) {
            System.err.println("[SmsService] 验证码发送异常: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }

    /**
     * 创建 dypnsapi Client（号码认证服务）
     * 【注意】endpoint 是 dypnsapi.aliyuncs.com，不是 dysmsapi.aliyuncs.com
     */
    private Client createDypnsClient() throws Exception {
        String accessKeyId = System.getenv("ALIBABA_CLOUD_ACCESS_KEY_ID");
        String accessKeySecret = System.getenv("ALIBABA_CLOUD_ACCESS_KEY_SECRET");

        if (accessKeyId == null || accessKeySecret == null) {
            throw new RuntimeException("阿里云凭证未配置：请检查环境变量 ALIBABA_CLOUD_ACCESS_KEY_ID 和 ALIBABA_CLOUD_ACCESS_KEY_SECRET");
        }

        Config config = new Config()
                .setAccessKeyId(accessKeyId)
                .setAccessKeySecret(accessKeySecret)
                .setEndpoint("dypnsapi.aliyuncs.com");

        return new Client(config);
    }

    // ==================== 频率控制（仅记录发送次数，不存验证码） ====================

    private void recordSendAttempt(String phone) {
        String sql = "INSERT INTO sms_send_log (phone, sent_at) VALUES (?, NOW())";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, phone);
            stmt.executeUpdate();
        } catch (SQLException e) {
            System.err.println("[SmsService] 记录发送次数失败: " + e.getMessage());
        }
    }

    private boolean isWithinSendInterval(String phone) throws SQLException {
        String sql = "SELECT COUNT(*) as cnt FROM sms_send_log " +
                     "WHERE phone = ? AND sent_at > DATE_SUB(NOW(), INTERVAL ? SECOND)";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, phone);
            stmt.setInt(2, SEND_INTERVAL_SECONDS);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("cnt") > 0;
                }
            }
        }
        return false;
    }

    private boolean isExceedDailyLimit(String phone) throws SQLException {
        String sql = "SELECT COUNT(*) as cnt FROM sms_send_log " +
                     "WHERE phone = ? AND sent_at > DATE_SUB(NOW(), INTERVAL 1 DAY)";
        try (Connection conn = DatabaseManager.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, phone);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("cnt") >= DAILY_SEND_LIMIT;
                }
            }
        }
        return false;
    }

    // ==================== 工具方法 ====================

    private boolean isValidPhone(String phone) {
        if (phone == null || phone.isEmpty()) {
            return false;
        }
        return phone.matches("^1[3-9]\\d{9}$");
    }

    private String toJson(Map<String, Object> map) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            if (!first) sb.append(",");
            sb.append("\"").append(entry.getKey()).append("\":");
            Object value = entry.getValue();
            if (value instanceof String) {
                sb.append("\"").append(value).append("\"");
            } else {
                sb.append(value);
            }
            first = false;
        }
        sb.append("}");
        return sb.toString();
    }
}
