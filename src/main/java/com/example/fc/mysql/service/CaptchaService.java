package com.example.fc.mysql.service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.*;

/**
 * 图片验证码服务
 * 
 * 功能：
 * 1. 生成随机4位字母数字验证码
 * 2. 生成带干扰线的验证码图片（Base64编码）
 * 3. 内存缓存验证码，5分钟过期
 * 
 * 当前前端为纯前端验证码校验，此服务为后续服务端校验预留。
 */
public class CaptchaService {

    // 验证码缓存：captchaId -> CaptchaEntry
    private static final Map<String, CaptchaEntry> captchaCache = new HashMap<>();
    private static final long CAPTCHA_TTL_MS = 5 * 60 * 1000L; // 5分钟
    private static final Random RANDOM = new Random();

    private static final String CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // 去掉易混淆字符 0/1/I/O
    private static final int CAPTCHA_LENGTH = 4;
    private static final int IMG_WIDTH = 120;
    private static final int IMG_HEIGHT = 40;

    /**
     * 生成验证码
     * @return JSON: {captcha_id, captcha_image(base64), expire_seconds}
     */
    public String generateCaptcha() {
        // 清理过期缓存
        cleanExpired();

        // 生成随机验证码文本
        String captchaText = generateRandomText();
        String captchaId = UUID.randomUUID().toString().replace("-", "");

        // 缓存验证码
        captchaCache.put(captchaId, new CaptchaEntry(captchaText, System.currentTimeMillis() + CAPTCHA_TTL_MS));

        // 生成图片
        String base64Image = generateCaptchaImage(captchaText);

        StringBuilder json = new StringBuilder();
        json.append("{");
        json.append("\"success\":true,");
        json.append("\"captcha_id\":\"").append(captchaId).append("\",");
        json.append("\"captcha_image\":\"data:image/png;base64,").append(base64Image).append("\",");
        json.append("\"expire_seconds\":300");
        json.append("}");

        return json.toString();
    }

    /**
     * 验证验证码
     * @param captchaId 验证码ID
     * @param userInput 用户输入
     * @return true/false
     */
    public boolean verifyCaptcha(String captchaId, String userInput) {
        if (captchaId == null || userInput == null) {
            return false;
        }

        CaptchaEntry entry = captchaCache.get(captchaId);
        if (entry == null) {
            return false;
        }

        // 检查是否过期
        if (System.currentTimeMillis() > entry.expireTime) {
            captchaCache.remove(captchaId);
            return false;
        }

        // 验证后删除（一次性使用）
        captchaCache.remove(captchaId);

        // 不区分大小写比较
        return entry.text.equalsIgnoreCase(userInput);
    }

    /**
     * 生成随机验证码文本
     */
    private String generateRandomText() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < CAPTCHA_LENGTH; i++) {
            sb.append(CHARS.charAt(RANDOM.nextInt(CHARS.length())));
        }
        return sb.toString();
    }

    /**
     * 生成验证码图片并转为 Base64
     */
    private String generateCaptchaImage(String text) {
        BufferedImage image = new BufferedImage(IMG_WIDTH, IMG_HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2d = image.createGraphics();

        // 抗锯齿
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // 背景 - 浅粉色（与主题一致）
        g2d.setColor(new Color(255, 245, 245));
        g2d.fillRect(0, 0, IMG_WIDTH, IMG_HEIGHT);

        // 绘制干扰线
        for (int i = 0; i < 6; i++) {
            g2d.setColor(randomLightColor());
            int x1 = RANDOM.nextInt(IMG_WIDTH);
            int y1 = RANDOM.nextInt(IMG_HEIGHT);
            int x2 = RANDOM.nextInt(IMG_WIDTH);
            int y2 = RANDOM.nextInt(IMG_HEIGHT);
            g2d.drawLine(x1, y1, x2, y2);
        }

        // 绘制干扰点
        for (int i = 0; i < 30; i++) {
            g2d.setColor(randomLightColor());
            g2d.fillOval(RANDOM.nextInt(IMG_WIDTH), RANDOM.nextInt(IMG_HEIGHT), 2, 2);
        }

        // 绘制验证码字符
        Font font = new Font("Arial", Font.BOLD, 28);
        g2d.setFont(font);
        for (int i = 0; i < text.length(); i++) {
            g2d.setColor(randomDarkColor());
            // 添加随机旋转
            double theta = Math.toRadians(RANDOM.nextInt(30) - 15);
            int x = 10 + i * 26;
            int y = 28 + RANDOM.nextInt(8) - 4;
            g2d.rotate(theta, x, y);
            g2d.drawString(String.valueOf(text.charAt(i)), x, y);
            g2d.rotate(-theta, x, y);
        }

        g2d.dispose();

        // 转为 Base64
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(image, "png", baos);
            return Base64.getEncoder().encodeToString(baos.toByteArray());
        } catch (Exception e) {
            System.err.println("generateCaptchaImage error: " + e.getMessage());
            return "";
        }
    }

    private Color randomLightColor() {
        return new Color(150 + RANDOM.nextInt(100), 150 + RANDOM.nextInt(100), 150 + RANDOM.nextInt(100));
    }

    private Color randomDarkColor() {
        return new Color(RANDOM.nextInt(100), RANDOM.nextInt(100), RANDOM.nextInt(100));
    }

    /**
     * 清理过期缓存
     */
    private void cleanExpired() {
        long now = System.currentTimeMillis();
        captchaCache.entrySet().removeIf(entry -> now > entry.getValue().expireTime);
    }

    /**
     * 验证码缓存条目
     */
    private static class CaptchaEntry {
        final String text;
        final long expireTime;

        CaptchaEntry(String text, long expireTime) {
            this.text = text;
            this.expireTime = expireTime;
        }
    }
}
