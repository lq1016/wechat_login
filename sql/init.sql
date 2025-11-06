-- 创建数据库
CREATE DATABASE IF NOT EXISTS wechat_auth CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

USE wechat_auth;

-- 用户表
CREATE TABLE IF NOT EXISTS users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    open_id VARCHAR(64) NOT NULL UNIQUE COMMENT '微信OpenID',
    union_id VARCHAR(64) COMMENT '微信UnionID',
    nickname VARCHAR(100) COMMENT '用户昵称',
    avatar_url VARCHAR(500) COMMENT '头像URL',
    sex INT COMMENT '性别：1男性，2女性，0未知',
    country VARCHAR(50) COMMENT '国家',
    province VARCHAR(50) COMMENT '省份',
    city VARCHAR(50) COMMENT '城市',
    language VARCHAR(20) COMMENT '语言',
    keycloak_user_id VARCHAR(100) UNIQUE COMMENT 'Keycloak用户ID',
    is_subscribed BOOLEAN DEFAULT FALSE COMMENT '是否关注公众号',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_open_id (open_id),
    INDEX idx_keycloak_user_id (keycloak_user_id),
    INDEX idx_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表';

-- 插入测试数据（可选）
-- INSERT INTO users (open_id, nickname, avatar_url, sex, country, province, city, language, is_subscribed) 
-- VALUES ('test_openid_001', '测试用户', 'https://example.com/avatar.jpg', 1, '中国', '广东', '深圳', 'zh_CN', TRUE);