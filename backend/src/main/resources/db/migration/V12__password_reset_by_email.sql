-- V12: 账号邮箱与邮箱验证码找回密码。

ALTER TABLE app_user
    ADD COLUMN email VARCHAR(255) NULL AFTER username,
    ADD UNIQUE KEY uk_user_email (email);

-- 已有部署把个人通知邮箱回填为账号找回邮箱；仅在该用户所有工作空间使用同一邮箱时回填，
-- 避免把某个工作空间的私有通知地址误当成账号级邮箱。
UPDATE app_user u
JOIN (
    SELECT user_id, MIN(notify_email) AS notify_email
    FROM user_notification_setting
    WHERE notify_email IS NOT NULL AND notify_email <> ''
    GROUP BY user_id
    HAVING COUNT(DISTINCT notify_email) = 1
) t ON t.user_id = u.id
SET u.email = LOWER(t.notify_email)
WHERE u.email IS NULL;

CREATE TABLE password_reset_code (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    email VARCHAR(255) NOT NULL,
    code_hash VARCHAR(255) NOT NULL,
    request_ip VARCHAR(64) NULL,
    attempts TINYINT UNSIGNED NOT NULL DEFAULT 0,
    expires_at DATETIME(3) NOT NULL,
    used_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    KEY idx_reset_user_created (user_id, created_at),
    KEY idx_reset_ip_created (request_ip, created_at),
    KEY idx_reset_expiry (expires_at),
    CONSTRAINT fk_reset_user FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
