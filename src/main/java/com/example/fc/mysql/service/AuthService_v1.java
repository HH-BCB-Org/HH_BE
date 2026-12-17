package com.example.fc.mysql.service;

import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyuncs.DefaultAcsClient;
import com.aliyuncs.IAcsClient;
import com.aliyuncs.auth.sts.AssumeRoleRequest;
import com.aliyuncs.auth.sts.AssumeRoleResponse;
import com.aliyuncs.profile.DefaultProfile;
import com.example.fc.mysql.DatabaseManager;
import com.example.util.WechatDecryptUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.*;

public class AuthService_v1 {
    private static final ObjectMapper objectMapper = new ObjectMapper();
    private static final String WX_APP_ID = DatabaseManager.getEnv("WX_APP_ID", "wx0937a9f5f811d3c4");
    private static final String WX_APP_SECRET = DatabaseManager.getEnv("WX_APP_SECRET", "097d40709a5f9cb9434fa1fc015e3879");
    private static final String JWT_SECRET = DatabaseManager.getEnv("JWT_SECRET", "");
    private static final long JWT_EXPIRATION = 30L * 24 * 60 * 60 * 1000; // 30天

    // ===== 新增：获取微信 access_token =====
    private static String cachedAccessToken = null;
    private static long accessTokenExpireTime = 0;

    private static final DataSource dataSource = DatabaseManager.getDataSource();

    static {
//        // 初始化数据库连接池
//        HikariConfig config = new HikariConfig();
//        config.setJdbcUrl(System.getenv("DB_URL"));
//        config.setUsername(System.getenv("DB_USERNAME"));
//        config.setPassword(System.getenv("DB_PASSWORD"));
//        config.setDriverClassName("com.mysql.cj.jdbc.Driver");
//        config.setMaximumPoolSize(10);
//        config.setMinimumIdle(2);
//        config.setConnectionTimeout(30000);
//        config.setIdleTimeout(600000);
//        config.setMaxLifetime(1800000);
//
//        dataSource = new HikariDataSource(config);
//
        // 添加加密提供者
//        try {
//            if (Security.getProvider("BC") == null) {
//                Security.addProvider(new BouncyCastleProvider());
//                System.out.println("✅ BouncyCastle provider registered successfully.");
//            }
//
//            // 打印所有可用的安全提供者用于调试
//            System.out.println("🔍 Available security providers:");
//            Provider[] providers = Security.getProviders();
//            for (Provider p : providers) {
//                System.out.println("  - " + p.getName() + " v" + p.getVersion());
//            }
//        } catch (Exception e) {
//            System.err.println("❌ Failed to register BouncyCastle: " + e.getMessage());
//        }
    }

    // 替换 AuthService.java 中的 login 方法（第 95-166 行）
    public Map<String, Object> login(String code, JsonNode requestNode) throws Exception {
        Map<String, Object> response = new HashMap<>();

        try {
            // 1. 获取 session_key 和 openid
            System.out.println("🔄 调用微信登录接口，code: " + code.substring(0, Math.min(20, code.length())) + "...");
            Map<String, Object> wxResult = callWxLogin(code);
            String openid = (String) wxResult.get("openid");
            String sessionKey = (String) wxResult.get("session_key");

            if (openid == null || sessionKey == null) {
                String errmsg = (String) wxResult.get("errmsg");
                String errcode = String.valueOf(wxResult.get("errcode"));
                throw new RuntimeException("微信登录失败: " + errcode + " - " + errmsg);
            }

            System.out.println("✅ 获取到openid: " + openid);
            System.out.println("✅ 获取到sessionKey: " + sessionKey.substring(0, Math.min(20, sessionKey.length())) + "...");

            // 2. 检查用户是否存在
            boolean isNewUser = !userExists(openid);

            if (isNewUser) {
                // 创建新用户
                createUser(openid, sessionKey);
                System.out.println("👤 创建新用户: " + openid);
            } else {
                // 更新session_key
                updateSessionKey(openid, sessionKey);
                System.out.println("🔄 更新用户sessionKey: " + openid);
            }

            // 3. 获取前端传递的用户信息
            Map<String, Object> userInfo = new HashMap<>();

            if (requestNode.has("userInfo")) {
                JsonNode userInfoNode = requestNode.path("userInfo");
                String nickName = userInfoNode.path("nickName").asText();
                String avatarUrl = userInfoNode.path("avatarUrl").asText();

                // 只保存昵称到数据库，avatarUrl 是微信临时路径(wxfile://)，不是真正的头像URL
                // 真正的 OSS 头像 URL 会在上传成功后由 /api/update-avatar 写入
                if (nickName != null && !nickName.isEmpty()) {
                    userInfo.put("openid", openid);
                    userInfo.put("nickName", nickName);
                    // 传给前端做即时显示（临时路径）
                    userInfo.put("avatarUrl", avatarUrl);
                    // 只保存昵称
                    saveOrUpdateNickName(openid, nickName);
                }
            }

            // 5. 生成JWT token
            String token = generateToken(openid);

            // 6. 保存会话
            createUserSession(openid, sessionKey, token);

            // 7. 返回结果
            response.put("code", 0);
            response.put("message", "登录成功");

            Map<String, Object> data = new HashMap<>();
            data.put("token", token);
            data.put("openid", openid);
            data.put("userInfo", userInfo);
            data.put("isNewUser", isNewUser);

            response.put("data", data);

            return response;

        } catch (Exception e) {
            e.printStackTrace();

            response.put("code", 500);
            response.put("message", "登录失败: " + e.getMessage());
            response.put("stackTrace", e.getStackTrace());
            return response;
        }
    }

    // 保存或更新用户昵称（avatarUrl 在 OSS 上传成功后由 /api/update-avatar 单独写入）
    private void saveOrUpdateNickName(String openid, String nickName) throws SQLException {
        String sql = "INSERT INTO user_info (openid, nick_name, created_at) " +
                "VALUES (?, ?, NOW()) " +
                "ON DUPLICATE KEY UPDATE " +
                "nick_name = VALUES(nick_name), " +
                "updated_at = NOW()";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, openid);
            stmt.setString(2, nickName);
            stmt.executeUpdate();
        }
    }

    // 在 AuthService.java 中添加以下方法
    public Map<String, Object> decryptPhoneNumber(String encryptedData, String iv, String sessionKey) throws Exception {
        Map<String, Object> result = new HashMap<>();

        try {
            // 解密手机号
            Map<String, Object> decryptedInfo = WechatDecryptUtil.decryptUserInfo(encryptedData, iv, sessionKey);

            // 验证水印
            if (!WechatDecryptUtil.validateWatermark(decryptedInfo, WX_APP_ID)) {
                result.put("code", 401);
                result.put("message", "水印验证失败");
                return result;
            }

            String phoneNumber = (String) decryptedInfo.get("phoneNumber");
            String purePhoneNumber = (String) decryptedInfo.get("purePhoneNumber");
            String countryCode = (String) decryptedInfo.get("countryCode");

            result.put("code", 0);
            result.put("message", "手机号解密成功");
            result.put("data", Map.of(
                    "phoneNumber", phoneNumber,
                    "purePhoneNumber", purePhoneNumber,
                    "countryCode", countryCode
            ));

        } catch (Exception e) {
            result.put("code", 400);
            result.put("message", "手机号解密失败: " + e.getMessage());
        }

        return result;
    }

    // 在 AuthService.java 中添加以下方法
    public Map<String, Object> uploadAvatar(String openid, InputStream fileStream, String originalFilename) throws Exception {
        Map<String, Object> response = new HashMap<>();

        try {
            // 1. 验证用户存在
            if (!userExists(openid)) {
                response.put("code", 404);
                response.put("message", "用户不存在");
                return response;
            }

            // 2. 验证文件类型
            String fileExtension = getFileExtension(originalFilename);
            if (!isValidImageExtension(fileExtension)) {
                response.put("code", 400);
                response.put("message", "不支持的文件类型，仅支持 JPG, PNG, GIF 格式");
                return response;
            }

            // 3. 生成唯一文件名
            String fileName = generateUniqueFileName(openid, fileExtension);

            // 4. 文件大小限制（例如 2MB）
            byte[] fileData = readInputStream(fileStream);
            if (fileData.length > 2 * 1024 * 1024) { // 2MB
                response.put("code", 400);
                response.put("message", "文件大小不能超过 2MB");
                return response;
            }

            // 5. 保存到阿里云 OSS（推荐）或本地文件系统
            String fileUrl = saveToStorage(fileData, fileName);

            // 6. 更新数据库中的用户头像URL
            updateUserAvatar(openid, fileUrl);

            // 7. 返回结果
            response.put("code", 0);
            response.put("message", "头像上传成功");

            Map<String, Object> data = new HashMap<>();
            data.put("url", fileUrl);
            data.put("fileName", fileName);
            data.put("size", fileData.length);

            response.put("data", data);

            return response;

        } catch (Exception e) {
            e.printStackTrace();
            response.put("code", 500);
            response.put("message", "头像上传失败: " + e.getMessage());
            return response;
        }
    }

    // 辅助方法：获取文件扩展名
    private String getFileExtension(String filename) {
        if (filename == null || filename.lastIndexOf(".") == -1) {
            return "";
        }
        return filename.substring(filename.lastIndexOf(".") + 1).toLowerCase();
    }

    // 辅助方法：验证图片扩展名
    private boolean isValidImageExtension(String extension) {
        return Arrays.asList("jpg", "jpeg", "png", "gif").contains(extension);
    }

    // 辅助方法：生成唯一文件名
    private String generateUniqueFileName(String openid, String extension) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMddHHmmss");
        String timestamp = sdf.format(new Date());
        String random = String.valueOf((int)(Math.random() * 10000));
        return String.format("avatars/%s_%s_%s.%s",
                openid.substring(Math.max(0, openid.length() - 8)),
                timestamp, random, extension);
    }

    // 辅助方法：读取输入流
    private byte[] readInputStream(InputStream inputStream) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int nRead;
        byte[] data = new byte[4096];
        while ((nRead = inputStream.read(data, 0, data.length)) != -1) {
            buffer.write(data, 0, nRead);
        }
        buffer.flush();
        return buffer.toByteArray();
    }

    // 辅助方法：保存到阿里云 OSS（推荐）
    private String saveToStorage(byte[] fileData, String fileName) throws Exception {
        // 这里以阿里云 OSS 为例
        // 在实际项目中，您需要配置 OSS 客户端

        // 方案1: 使用阿里云 OSS
        String endpoint = "oss-cn-shenzhen.aliyuncs.com"; // 修改为您的 外网endpoint
        String accessKeyId = System.getenv("OSS_ACCESS_KEY_ID");
        String accessKeySecret = System.getenv("OSS_ACCESS_KEY_SECRET");
        String bucketName = System.getenv("OSS_BUCKET_NAME");

        System.out.println("OSS_ACCESS_KEY_ID: " + accessKeyId + "; OSS_BUCKET_NAME: " + bucketName);

        if (accessKeyId == null || accessKeySecret == null || bucketName == null) {
            // 方案2: 保存到本地文件系统（开发环境使用）
            return saveToLocal(fileData, fileName);
        }

        // 创建 OSS 客户端
        OSS ossClient = new OSSClientBuilder().build(endpoint, accessKeyId, accessKeySecret);

        try {
            // 上传到 OSS
            ossClient.putObject(bucketName, fileName,
                    new ByteArrayInputStream(fileData));

            // 生成访问 URL
            String url = String.format("https://%s.%s/%s",
                    bucketName, endpoint, fileName);

            return url;
        } finally {
            if (ossClient != null) {
                ossClient.shutdown();
            }
        }
    }

    // 在类中添加以下方法
    // 替换 AuthService.java 中的 generateSTSToken 方法
    public Map<String, Object> generateSTSToken(String openid) {
        Map<String, Object> response = new HashMap<>();

        try {
            // 1. 验证用户
            if (!userExists(openid)) {
                response.put("code", 404);
                response.put("message", "用户不存在");
                return response;
            }

            // 2. 获取配置
            String accessKeyId = System.getenv("ALIBABA_CLOUD_ACCESS_KEY_ID");
            String accessKeySecret = System.getenv("ALIBABA_CLOUD_ACCESS_KEY_SECRET");
            String roleArn = System.getenv("OSS_STS_ROLE_ARN");
            String bucketName = System.getenv("OSS_BUCKET_NAME");
            String region = "cn-shenzhen";

            if (accessKeyId == null || accessKeySecret == null || roleArn == null || bucketName == null) {
                response.put("code", 500);
                response.put("message", "STS配置不完整，请检查环境变量");
                return response;
            }

            // 3. 生成用户特定的 Policy（限制只能上传到自己的 avatars 目录）
            String userPrefix = openid.substring(Math.max(0, openid.length() - 8));
            String stsPolicy = String.format(
                    "{\"Version\": \"1\", \"Statement\": [{" +
                            "\"Effect\": \"Allow\"," +
                            "\"Action\": [\"oss:PutObject\"]," +
                            "\"Resource\": [\"acs:oss:*:*:%s/avatars/%s_*\"]" +
                            "}]}",
                    bucketName, userPrefix
            );

            // 4. 调用 STS AssumeRole 获取临时凭证
            DefaultProfile profile = DefaultProfile.getProfile(region, accessKeyId, accessKeySecret);
            IAcsClient client = new DefaultAcsClient(profile);

            AssumeRoleRequest request = new AssumeRoleRequest();
            request.setRoleArn(roleArn);
            request.setRoleSessionName("wechat-avatar-" + userPrefix);
            request.setPolicy(stsPolicy);
            request.setDurationSeconds(3600L);

            AssumeRoleResponse stsResponse = client.getAcsResponse(request);
            AssumeRoleResponse.Credentials credentials = stsResponse.getCredentials();

            String stsAccessKeyId = credentials.getAccessKeyId();
            String stsAccessKeySecret = credentials.getAccessKeySecret();
            String securityToken = credentials.getSecurityToken();

            // 5. 固定 objectKey（同一用户覆盖同一文件，避免 OSS 孤立文件堆积）
            String objectKey = String.format("avatars/%s_avatar.jpg", userPrefix);

            // 6. 使用 V4 签名算法计算 PostObject 所需的 policy 和 signature
            long now = System.currentTimeMillis() / 1000;
            java.time.ZonedDateTime dtObj = java.time.ZonedDateTime.ofInstant(
                    java.time.Instant.ofEpochSecond(now), java.time.ZoneId.of("UTC"));
            java.time.ZonedDateTime dtObjPlus1h = dtObj.plusHours(1);

            java.time.format.DateTimeFormatter timeFormatter =
                    java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
            java.time.format.DateTimeFormatter dateFormatter =
                    java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd");
            java.time.format.DateTimeFormatter expirationFormatter =
                    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");

            String xOssDate = dtObj.format(timeFormatter);
            String datePart = dtObj.format(dateFormatter);
            String expirationTime = dtObjPlus1h.format(expirationFormatter);

            // 构建 policy JSON
            Map<String, Object> policyMap = new LinkedHashMap<>();
            policyMap.put("expiration", expirationTime);

            List<Object> conditions = new ArrayList<>();
            // 必填 conditions
            conditions.add(Collections.singletonMap("bucket", bucketName));
            conditions.add(Collections.singletonMap("x-oss-signature-version", "OSS4-HMAC-SHA256"));
            conditions.add(Collections.singletonMap("x-oss-credential",
                    stsAccessKeyId + "/" + datePart + "/" + region + "/oss/aliyun_v4_request"));
            conditions.add(Collections.singletonMap("x-oss-security-token", securityToken));
            conditions.add(Collections.singletonMap("x-oss-date", xOssDate));
            conditions.add(Collections.singletonMap("key", objectKey));
            // 限制文件大小 0~10MB
            conditions.add(Arrays.asList("content-length-range", 0, 10485760));

            policyMap.put("conditions", conditions);

            String jsonPolicy = objectMapper.writeValueAsString(policyMap);

            // 构造 StringToSign = Base64(policy)
            String encodedPolicy = java.util.Base64.getEncoder().encodeToString(
                    jsonPolicy.getBytes(StandardCharsets.UTF_8));

            // 计算 SigningKey（V4 签名派生链）
            byte[] dateKey = hmacSha256(("aliyun_v4" + stsAccessKeySecret).getBytes(StandardCharsets.UTF_8), datePart);
            byte[] dateRegionKey = hmacSha256(dateKey, region);
            byte[] dateRegionServiceKey = hmacSha256(dateRegionKey, "oss");
            byte[] signingKey = hmacSha256(dateRegionServiceKey, "aliyun_v4_request");

            // 计算 Signature
            byte[] signatureBytes = hmacSha256(signingKey, encodedPolicy);
            String signature = bytesToHex(signatureBytes);

            // 7. 组装返回给前端的完整表单数据
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("host", "https://" + bucketName + ".oss-" + region + ".aliyuncs.com");
            data.put("key", objectKey);
            data.put("policy", encodedPolicy);
            data.put("xOssSignatureVersion", "OSS4-HMAC-SHA256");
            data.put("xOssCredential", stsAccessKeyId + "/" + datePart + "/" + region + "/oss/aliyun_v4_request");
            data.put("xOssDate", xOssDate);
            data.put("xOssSignature", signature);
            data.put("xOssSecurityToken", securityToken);
            data.put("bucket", bucketName);
            data.put("region", region);

            response.put("code", 0);
            response.put("message", "success");
            response.put("data", data);

            System.out.println("✅ STS + V4签名生成成功，objectKey: " + objectKey);

        } catch (Exception e) {
            System.err.println("❌ 生成STS凭证失败: " + e.getMessage());
            response.put("code", 500);
            response.put("message", "获取STS凭证失败: " + e.getMessage());
        }

        return response;
    }

    public String getAccessToken() {
        // 检查缓存是否有效（提前5分钟过期）
        if (cachedAccessToken != null && System.currentTimeMillis() < accessTokenExpireTime) {
            return cachedAccessToken;
        }

        try {
            String url = String.format(
                    "https://api.weixin.qq.com/cgi-bin/token?grant_type=client_credential&appid=%s&secret=%s",
                    WX_APP_ID, WX_APP_SECRET);

            CloseableHttpClient httpClient = HttpClients.createDefault();
            HttpGet httpGet = new HttpGet(url);
            CloseableHttpResponse response = httpClient.execute(httpGet);
            String responseBody = EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
            httpClient.close();

            System.out.println("🔄 获取access_token响应: " + responseBody);

            JsonNode jsonNode = objectMapper.readTree(responseBody);

            if (jsonNode.has("access_token")) {
                cachedAccessToken = jsonNode.get("access_token").asText();
                int expiresIn = jsonNode.has("expires_in") ? jsonNode.get("expires_in").asInt() : 7200;
                // 提前5分钟过期
                accessTokenExpireTime = System.currentTimeMillis() + (expiresIn - 300) * 1000L;
                System.out.println("✅ access_token 获取成功，有效期: " + expiresIn + "秒");
                return cachedAccessToken;
            } else {
                System.err.println("❌ 获取access_token失败: " + responseBody);
                return null;
            }
        } catch (Exception e) {
            System.err.println("❌ 获取access_token异常: " + e.getMessage());
            return null;
        }
    }

    // ===== 新增：通过 code 调用微信接口获取手机号 =====
    public Map<String, Object> getPhoneNumberByCode(String phoneCode, String openid) {
        Map<String, Object> response = new HashMap<>();

        try {
            // 1. 获取 access_token
            String accessToken = getAccessToken();
            if (accessToken == null) {
                response.put("code", 500);
                response.put("message", "获取access_token失败");
                return response;
            }

            // 2. 调用微信接口
            String url = "https://api.weixin.qq.com/wxa/business/getuserphonenumber?access_token=" + accessToken;

            Map<String, String> requestBody = new HashMap<>();
            requestBody.put("code", phoneCode);
            String jsonBody = objectMapper.writeValueAsString(requestBody);

            CloseableHttpClient httpClient = HttpClients.createDefault();
            org.apache.http.client.methods.HttpPost httpPost = new org.apache.http.client.methods.HttpPost(url);
            httpPost.setHeader("Content-Type", "application/json");
            httpPost.setEntity(new org.apache.http.entity.StringEntity(jsonBody, StandardCharsets.UTF_8));

            CloseableHttpResponse httpResponse = httpClient.execute(httpPost);
            String responseBody = EntityUtils.toString(httpResponse.getEntity(), StandardCharsets.UTF_8);
            httpClient.close();

            System.out.println("🔄 微信手机号接口响应: " + responseBody);

            JsonNode jsonNode = objectMapper.readTree(responseBody);
            int errcode = jsonNode.path("errcode").asInt(-1);

            if (errcode != 0) {
                String errmsg = jsonNode.path("errmsg").asText("unknown error");
                System.err.println("❌ 微信手机号接口错误: errcode=" + errcode + ", errmsg=" + errmsg);
                response.put("code", 500);
                response.put("message", "微信接口返回错误: " + errmsg);
                return response;
            }

            // 3. 解析手机号信息
            JsonNode phoneInfo = jsonNode.path("phone_info");
            String phoneNumber = phoneInfo.path("phoneNumber").asText(null);
            String purePhoneNumber = phoneInfo.path("purePhoneNumber").asText(null);
            String countryCode = phoneInfo.path("countryCode").asText("86");

            if (phoneNumber == null) {
                response.put("code", 500);
                response.put("message", "微信返回的手机号为空");
                return response;
            }

            System.out.println("✅ 获取手机号成功: " + purePhoneNumber);

            // 4. 更新到数据库
            if (openid != null) {
                new com.example.fc.mysql.dao.UserInfoDAO().updatePhoneNumber(openid, phoneNumber, countryCode);
                System.out.println("✅ 手机号已保存到数据库");
            }

            // 5. 返回结果
            response.put("code", 0);
            response.put("message", "获取手机号成功");
            response.put("phoneNumber", phoneNumber);
            response.put("purePhoneNumber", purePhoneNumber);
            response.put("countryCode", countryCode);

        } catch (Exception e) {
            System.err.println("❌ 获取手机号异常: " + e.getMessage());
            e.printStackTrace();
            response.put("code", 500);
            response.put("message", "获取手机号失败: " + e.getMessage());
        }

        return response;
    }



// ===== 新增两个辅助方法，加在 AuthService 类底部 =====

    private static byte[] hmacSha256(byte[] key, String data) {
        try {
            javax.crypto.spec.SecretKeySpec spec = new javax.crypto.spec.SecretKeySpec(key, "HmacSHA256");
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(spec);
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new RuntimeException("HMAC-SHA256 计算失败", e);
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    // 辅助方法：保存到本地文件系统（开发环境）
    private String saveToLocal(byte[] fileData, String fileName) throws IOException {
        // 创建目录
        File uploadDir = new File("/tmp/uploads");
        if (!uploadDir.exists()) {
            uploadDir.mkdirs();
        }

        // 保存文件
        File file = new File(uploadDir, fileName);
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(fileData);
        }

        // 返回相对路径
        return "/uploads/" + fileName;
    }

    // 辅助方法：更新用户头像URL
    public void updateUserAvatar(String openid, String avatarUrl) throws SQLException {
        String sql = "UPDATE user_info SET avatar_url = ?, updated_at = NOW() WHERE openid = ?";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, avatarUrl);
            stmt.setString(2, openid);
            stmt.executeUpdate();
        }
    }


    // 确保 generateToken 和 validateToken 使用完全相同的密钥生成逻辑
    private String generateToken(String openid) {
        try {
            // 使用固定的密钥生成方法
            byte[] secretBytes = getFixedJwtSecretBytes();

            System.out.println("🔐 生成 JWT Token，密钥长度: " + (secretBytes.length * 8) + " 位");

            return Jwts.builder()
                    .setSubject(openid)
                    .setIssuedAt(new Date())
                    .setExpiration(new Date(System.currentTimeMillis() + JWT_EXPIRATION))
                    .signWith(Keys.hmacShaKeyFor(secretBytes), SignatureAlgorithm.HS256)
                    .compact();

        } catch (Exception e) {
            System.err.println("❌ 生成 Token 失败: " + e.getMessage());
            throw new RuntimeException("生成 Token 失败", e);
        }
    }

    // 验证 Token
    public String validateToken(String token) {
        try {
            // 必须使用完全相同的密钥生成逻辑
            byte[] secretBytes = getFixedJwtSecretBytes();

            System.out.println("🔍 验证 Token，密钥长度: " + (secretBytes.length * 8) + " 位");

            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(Keys.hmacShaKeyFor(secretBytes))
                    .build()
                    .parseClaimsJws(token)
                    .getBody();

            String openid = claims.getSubject();
            System.out.println("✅ Token 验证成功，openid: " + openid);
            return openid;
        } catch (ExpiredJwtException e) {
            System.err.println("❌ Token 已过期: " + e.getMessage());
            return null;
        } catch (Exception e) {
            System.err.println("❌ 验证 Token 失败: " + e.getMessage());
            return null;
        }
    }

    // 统一的密钥生成方法
    private byte[] getFixedJwtSecretBytes() {
        String secret = JWT_SECRET;

        // 如果环境变量为空，使用固定的默认密钥（仅用于测试）
        if (secret == null || secret.trim().isEmpty()) {
            System.err.println("⚠️ 警告: JWT_SECRET 未设置，使用固定密钥");
            // 这是一个固定的测试密钥，生产环境必须设置环境变量
            secret = "ThisIsAFixedSecretKeyForTesting1234567890";
        }

        // 确保密钥长度至少 32 字节（256 位）
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);

        if (secretBytes.length < 32) {
            // 填充到 32 字节
            byte[] padded = new byte[32];
            System.arraycopy(secretBytes, 0, padded, 0, Math.min(secretBytes.length, 32));
            return padded;
        }

        return secretBytes;
    }

    // 添加根据token获取sessionKey的方法
    public String getSessionKeyByToken(String token) throws SQLException {
        String sql = "SELECT session_key FROM user_sessions WHERE token = ? AND is_valid = 1 AND expires_at > NOW()";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, token);
            ResultSet rs = stmt.executeQuery();

            if (rs.next()) {
                return rs.getString("session_key");
            }
        }
        return null;
    }

    public Map<String, Object> checkSession(String token) {
        try {
            // 验证token
            String openid = validateToken(token);
            if (openid == null) {
                Map<String, Object> response = new HashMap<>();
                response.put("code", 401);
                response.put("message", "登录已过期");
                return response;
            }

            // 检查会话是否有效
            if (!isSessionValid(token)) {
                Map<String, Object> response = new HashMap<>();
                response.put("code", 401);
                response.put("message", "会话已失效");
                return response;
            }

            // 获取用户信息
            Map<String, Object> user = getUserByOpenid(openid);
            if (user == null) {
                Map<String, Object> response = new HashMap<>();
                response.put("code", 404);
                response.put("message", "用户不存在");
                return response;
            }

            // 更新最后登录时间
            updateLastLogin(openid);

            // 构建返回的用户信息
            Map<String, Object> userInfo = new HashMap<>();
            userInfo.put("openid", openid);
            userInfo.put("nickName", user.get("nickname"));
            userInfo.put("avatarUrl", user.get("avatar_url"));
            userInfo.put("gender", user.get("gender"));
            userInfo.put("country", user.get("country"));
            userInfo.put("province", user.get("province"));
            userInfo.put("city", user.get("city"));

            Map<String, Object> response = new HashMap<>();
            response.put("code", 0);
            response.put("message", "登录态有效");

            Map<String, Object> data = new HashMap<>();
            data.put("openid", openid);
            data.put("userInfo", userInfo);

            response.put("data", data);

            return response;

        } catch (Exception e) {
            e.printStackTrace();

            Map<String, Object> response = new HashMap<>();
            response.put("code", 500);
            response.put("message", "检查会话失败: " + e.getMessage());
            return response;
        }
    }

    public Map<String, Object> updateUserInfo(String token, JsonNode requestNode) {
        try {
            // 验证token
            String openid = validateToken(token);
            if (openid == null) {
                Map<String, Object> response = new HashMap<>();
                response.put("code", 401);
                response.put("message", "登录已过期");
                return response;
            }

            String encryptedData = requestNode.path("encryptedData").asText();
            String iv = requestNode.path("iv").asText();

            if (encryptedData.isEmpty() || iv.isEmpty()) {
                Map<String, Object> response = new HashMap<>();
                response.put("code", 400);
                response.put("message", "缺少加密数据");
                return response;
            }

            // 获取session key
            String sessionKey = getSessionKey(token);
            if (sessionKey == null) {
                Map<String, Object> response = new HashMap<>();
                response.put("code", 401);
                response.put("message", "会话信息不存在");
                return response;
            }

            // 解密用户信息
            Map<String, Object> decryptedInfo = decryptUserInfo(encryptedData, iv, sessionKey);

            // 更新用户信息
            updateUserInfo(openid, decryptedInfo);

            // 构建返回的用户信息
            Map<String, Object> userInfo = new HashMap<>();
            userInfo.put("openid", decryptedInfo.get("openId"));
            userInfo.put("nickName", decryptedInfo.get("nickName"));
            userInfo.put("avatarUrl", decryptedInfo.get("avatarUrl"));
            userInfo.put("gender", decryptedInfo.get("gender"));
            userInfo.put("country", decryptedInfo.get("country"));
            userInfo.put("province", decryptedInfo.get("province"));
            userInfo.put("city", decryptedInfo.get("city"));

            Map<String, Object> response = new HashMap<>();
            response.put("code", 0);
            response.put("message", "用户信息更新成功");
            response.put("data", userInfo);

            return response;

        } catch (Exception e) {
            e.printStackTrace();

            Map<String, Object> response = new HashMap<>();
            response.put("code", 500);
            response.put("message", "更新用户信息失败: " + e.getMessage());
            return response;
        }
    }

    private Map<String, Object> callWxLogin(String code) throws Exception {
        String url = String.format("https://api.weixin.qq.com/sns/jscode2session?appid=%s&secret=%s&js_code=%s&grant_type=authorization_code",
                WX_APP_ID, WX_APP_SECRET, code);

        try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
            HttpGet request = new HttpGet(url);

            try (CloseableHttpResponse response = httpClient.execute(request)) {
                String responseBody = EntityUtils.toString(response.getEntity());
                return objectMapper.readValue(responseBody, HashMap.class);
            }
        }
    }

    private Map<String, Object> decryptUserInfo(String encryptedData, String iv, String sessionKey) throws Exception {
        byte[] data = Base64.getDecoder().decode(encryptedData);
        byte[] key = Base64.getDecoder().decode(sessionKey);
        byte[] ivBytes = Base64.getDecoder().decode(iv);

        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS7Padding", "BC");
        SecretKeySpec keySpec = new SecretKeySpec(key, "AES");
        IvParameterSpec ivSpec = new IvParameterSpec(ivBytes);

        cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec);
        byte[] result = cipher.doFinal(data);

        String decryptedText = new String(result, StandardCharsets.UTF_8);
        return objectMapper.readValue(decryptedText, HashMap.class);
    }

    // 数据库操作方法
    private boolean userExists(String openid) throws SQLException {
        String sql = "SELECT COUNT(*) as count FROM user_info WHERE openid = ? AND status = 1";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, openid);
            ResultSet rs = stmt.executeQuery();

            if (rs.next()) {
                return rs.getInt("count") > 0;
            }
            return false;
        }
    }

    private void createUser(String openid, String sessionKey) throws SQLException {
        String sql = "INSERT INTO user_info (openid, session_key) VALUES (?, ?)";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, openid);
            stmt.setString(2, sessionKey);
            stmt.executeUpdate();
        }
    }

    private void updateSessionKey(String openid, String sessionKey) throws SQLException {
        String sql = "UPDATE user_info SET session_key = ?, updated_at = NOW() WHERE openid = ?";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, sessionKey);
            stmt.setString(2, openid);
            stmt.executeUpdate();
        }
    }

    private void udpateNickNameAndAvatarUrl(String openid, Map<String, Object> userInfo) throws SQLException {
        String sql = "UPDATE user_info SET nick_name = ?, avatar_url = ?, updated_at = NOW() WHERE openid = ?";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, (String) userInfo.get("nickName"));
            stmt.setString(2, (String) userInfo.get("avatarUrl"));
            stmt.setString(3, openid);
            stmt.executeUpdate();
        }
    }

    private void updateUserInfo(String openid, Map<String, Object> userInfo) throws SQLException {
        String sql = "UPDATE user_info SET nick_name = ?, avatar_url = ?, gender = ?, " +
                "country = ?, province = ?, city = ?, updated_at = NOW() WHERE openid = ?";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, (String) userInfo.get("nickName"));
            stmt.setString(2, (String) userInfo.get("avatarUrl"));
            stmt.setInt(3, (Integer) userInfo.getOrDefault("gender", 0));
            stmt.setString(4, (String) userInfo.get("country"));
            stmt.setString(5, (String) userInfo.get("province"));
            stmt.setString(6, (String) userInfo.get("city"));
            stmt.setString(7, openid);
            stmt.executeUpdate();
        }
    }

    private void updateLastLogin(String openid) throws SQLException {
        String sql = "UPDATE users SET last_login = NOW() WHERE openid = ?";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, openid);
            stmt.executeUpdate();
        }
    }

    private Map<String, Object> getUserByOpenid(String openid) throws SQLException {
        String sql = "SELECT * FROM users WHERE openid = ? AND status = 1";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, openid);
            ResultSet rs = stmt.executeQuery();

            if (rs.next()) {
                Map<String, Object> user = new HashMap<>();
                user.put("openid", rs.getString("openid"));
                user.put("nickname", rs.getString("nickname"));
                user.put("avatar_url", rs.getString("avatar_url"));
                user.put("gender", rs.getInt("gender"));
                user.put("country", rs.getString("country"));
                user.put("province", rs.getString("province"));
                user.put("city", rs.getString("city"));
                return user;
            }
            return null;
        }
    }

    private void createUserSession(String openid, String sessionKey, String token) throws SQLException {
        String sql = "INSERT INTO user_sessions (openid, session_key, token, expires_at) VALUES (?, ?, ?, ?)";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, openid);
            stmt.setString(2, sessionKey);
            stmt.setString(3, token);

            // 设置过期时间（30天后）
            LocalDateTime expiresAt = LocalDateTime.now().plusDays(30);
            stmt.setTimestamp(4, Timestamp.valueOf(expiresAt));

            stmt.executeUpdate();
        }
    }

    private boolean isSessionValid(String token) throws SQLException {
        String sql = "SELECT COUNT(*) as count FROM user_sessions WHERE token = ? AND is_valid = 1 AND expires_at > NOW()";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, token);
            ResultSet rs = stmt.executeQuery();

            if (rs.next()) {
                return rs.getInt("count") > 0;
            }
            return false;
        }
    }

    private String getSessionKey(String token) throws SQLException {
        String sql = "SELECT session_key FROM user_sessions WHERE token = ? AND is_valid = 1 AND expires_at > NOW()";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, token);
            ResultSet rs = stmt.executeQuery();

            if (rs.next()) {
                return rs.getString("session_key");
            }
            return null;
        }
    }
}