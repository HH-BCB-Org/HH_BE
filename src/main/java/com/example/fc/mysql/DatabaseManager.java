package com.example.fc.mysql;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

public class DatabaseManager {
    private static volatile DataSource dataSource = null;

    // 从环境变量获取数据库配置
    public static String getEnv(String key, String defaultValue) {
        String value = System.getenv(key);
        return value != null ? value : defaultValue;
    }

    public static synchronized DataSource getDataSource() {
        if (dataSource == null) {
            // 配置连接池
            HikariConfig config = new HikariConfig();

            // 从环境变量读取配置（建议）
            String host = getEnv("MYSQL_HOST", "rm-wz9g4gc64q1fb58b1.mysql.rds.aliyuncs.com");
            String port = getEnv("MYSQL_PORT", "3306");
            String database = getEnv("MYSQL_DATABASE", "mini_program");
            String username = getEnv("MYSQL_USERNAME", "rds_mini_program_account");
            String password = getEnv("MYSQL_PASSWORD", "Rds_Mysql_365");

            // 构建JDBC URL
            String jdbcUrl = String.format(
                    "jdbc:mysql://%s:%s/%s?useSSL=false&useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai",
                    host, port, database
            );

            config.setJdbcUrl(jdbcUrl);
            config.setUsername(username);
            config.setPassword(password);

            // 连接池配置（针对函数计算优化）
            config.setMaximumPoolSize(5);          // 最大连接数
            config.setMinimumIdle(1);              // 最小空闲连接
            config.setConnectionTimeout(30000);    // 连接超时30秒
            config.setIdleTimeout(600000);         // 空闲连接超时10分钟
            config.setMaxLifetime(1800000);        // 连接最大生命周期30分钟
            config.setConnectionTestQuery("SELECT 1");
            config.setPoolName("FC-MySQL-Pool");

            dataSource = new HikariDataSource(config);
        }
        return dataSource;
    }

    public static Connection getConnection() throws SQLException {
        return getDataSource().getConnection();
    }

    public static void closeDataSource() {
        if (dataSource != null && dataSource instanceof HikariDataSource) {
            ((HikariDataSource) dataSource).close();
            dataSource = null;
        }
    }
}
