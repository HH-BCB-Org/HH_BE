package com.example.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.bouncycastle.jce.provider.BouncyCastleProvider;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.Security;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

public class WechatDecryptUtil {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    static {
        try {
            // 确保 BouncyCastle 被正确注册
            if (Security.getProvider("BC") == null) {
                Security.addProvider(new BouncyCastleProvider());
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * 解密微信用户信息
     * @param encryptedData 加密的用户信息
     * @param iv 加密算法的初始向量
     * @param sessionKey 微信会话密钥
     * @return 解密后的用户信息
     * @throws Exception 解密失败异常
     */
    public static Map<String, Object> decryptUserInfo(String encryptedData, String iv, String sessionKey) throws Exception {
        try {
            // 1. 验证输入参数
            if (encryptedData == null || encryptedData.trim().isEmpty()) {
                throw new IllegalArgumentException("encryptedData 为空");
            }
            if (iv == null || iv.trim().isEmpty()) {
                throw new IllegalArgumentException("iv 为空");
            }
            if (sessionKey == null || sessionKey.trim().isEmpty()) {
                throw new IllegalArgumentException("sessionKey 为空");
            }

            // 2. Base64 解码
            byte[] encryptedDataBytes = null;
            byte[] keyBytes = null;
            byte[] ivBytes = null;

            try {
                encryptedDataBytes = Base64.getDecoder().decode(encryptedData.trim());
                keyBytes = Base64.getDecoder().decode(sessionKey.trim());
                ivBytes = Base64.getDecoder().decode(iv.trim());
            } catch (IllegalArgumentException e) {
                // 尝试 URL 安全的 Base64 解码
                try {
                    encryptedDataBytes = Base64.getUrlDecoder().decode(encryptedData.trim());
                    keyBytes = Base64.getUrlDecoder().decode(sessionKey.trim());
                    ivBytes = Base64.getUrlDecoder().decode(iv.trim());
                } catch (IllegalArgumentException e2) {
                    throw new Exception("Base64 解码失败: " + e.getMessage() + " 和 " + e2.getMessage());
                }
            }

            // 3. 验证解码后的数据长度
            /*if (keyBytes.length != 24) { // 微信使用 AES-192-CBC
                throw new Exception("sessionKey 长度不正确，期望 24 字节，实际 " + keyBytes.length + " 字节");
            }

            if (ivBytes.length != 16) {
                throw new Exception("iv 长度不正确，期望 16 字节，实际 " + ivBytes.length + " 字节");
            }

            if (encryptedDataBytes.length % 16 != 0) {
                throw new Exception("encryptedData 长度不是 16 的倍数，实际 " + encryptedDataBytes.length + " 字节");
            }*/

            // 验证长度：解码后应该是 16 字节（AES-128）
            if (keyBytes.length != 16) {
                throw new IllegalArgumentException("session_key 解码后长度应为 16 字节，实际为 " + keyBytes.length + " 字节");
            }

            // 4. 创建 Cipher 实例
            Cipher cipher = null;
            try {
                cipher = Cipher.getInstance("AES/CBC/PKCS7Padding", "BC");
            } catch (Exception e) {
                // 如果 BC 不可用，尝试使用 Java 自带的
                cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            }

            // 5. 设置密钥和初始化向量
            SecretKeySpec keySpec = new SecretKeySpec(keyBytes, "AES");
            IvParameterSpec ivSpec = new IvParameterSpec(ivBytes);

            // 6. 解密
            cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec);
            byte[] decryptedBytes = cipher.doFinal(encryptedDataBytes);

            // 7. 转换为字符串
            String decryptedText = new String(decryptedBytes, StandardCharsets.UTF_8);

            // 8. 解析 JSON
            return objectMapper.readValue(decryptedText, HashMap.class);

        } catch (Exception e) {
            // 添加详细错误信息
            String errorMsg = "解密用户信息失败: " + e.getMessage() +
                    "\nencryptedData 长度: " + (encryptedData != null ? encryptedData.length() : 0) +
                    "\niv 长度: " + (iv != null ? iv.length() : 0) +
                    "\nsessionKey 长度: " + (sessionKey != null ? sessionKey.length() : 0);
            throw new Exception(errorMsg, e);
        }
    }

    /**
     * 验证微信水印
     * @param decryptedInfo 解密后的信息
     * @param appId 小程序 AppID
     * @return 是否验证通过
     */
    public static boolean validateWatermark(Map<String, Object> decryptedInfo, String appId) {
        if (decryptedInfo == null || !decryptedInfo.containsKey("watermark")) {
            return false;
        }

        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> watermark = (Map<String, Object>) decryptedInfo.get("watermark");
            if (watermark == null) {
                return false;
            }

            String watermarkAppId = (String) watermark.get("appid");
            Long timestamp = (Long) watermark.get("timestamp");

            if (!appId.equals(watermarkAppId)) {
                return false;
            }

            // 可选：验证时间戳是否在合理范围内（24小时内）
            long currentTime = System.currentTimeMillis() / 1000;
            if (Math.abs(currentTime - timestamp) > 24 * 60 * 60) {
                System.out.println("警告：用户信息时间戳过期");
            }

            return true;
        } catch (Exception e) {
            return false;
        }
    }
}