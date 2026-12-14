-- ============================================================
-- PDF 文件显示与管理系统  数据库脚本
-- MySQL 8.0 / InnoDB / utf8mb4
-- 用法：mysql -u root -p < sql/pdf_manager.sql
-- 说明：演示账号由后端启动时自动创建（BCrypt 哈希），本脚本只建库、建表与权限矩阵。
-- ============================================================

CREATE DATABASE IF NOT EXISTS pdf_manager
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_general_ci;

USE pdf_manager;

-- 1. 用户表
CREATE TABLE IF NOT EXISTS t_user (
    user_id      INT AUTO_INCREMENT PRIMARY KEY,
    user_name    VARCHAR(50)  NOT NULL COMMENT '登录账号',
    password     VARCHAR(128) NOT NULL COMMENT 'BCrypt 哈希口令',
    real_name    VARCHAR(50)  NULL COMMENT '真实姓名',
    role         VARCHAR(20)  NOT NULL COMMENT 'GeneralUser/DocAdmin/Admin',
    email        VARCHAR(100) NULL,
    phone        VARCHAR(20)  NULL,
    status       INT NOT NULL DEFAULT 1 COMMENT '1 启用 / 0 停用',
    create_time  DATETIME NOT NULL,
    UNIQUE KEY uk_user_name (user_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 2. 文档分类表
CREATE TABLE IF NOT EXISTS t_category (
    cat_id    INT AUTO_INCREMENT PRIMARY KEY,
    cat_name  VARCHAR(100) NOT NULL,
    parent_id INT NULL,
    UNIQUE KEY uk_cat_parent_name (parent_id, cat_name),
    CONSTRAINT fk_cat_parent FOREIGN KEY (parent_id) REFERENCES t_category(cat_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 3. 标签表
CREATE TABLE IF NOT EXISTS t_tag (
    tag_id   INT AUTO_INCREMENT PRIMARY KEY,
    tag_name VARCHAR(50) NOT NULL,
    UNIQUE KEY uniq_tag_name (tag_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 4. 文档信息表（status：1 可用 2 锁定 3 归档 4 已删除 5 异常/损坏）
CREATE TABLE IF NOT EXISTS t_document (
    doc_id       INT AUTO_INCREMENT PRIMARY KEY,
    file_name    VARCHAR(200) NOT NULL,
    file_path    VARCHAR(300) NOT NULL,
    file_size    BIGINT NOT NULL,
    md5          VARCHAR(64) NOT NULL,
    category_id  INT NULL,
    upload_user  INT NOT NULL,
    upload_time  DATETIME NOT NULL,
    page_count   INT NULL,
    status       INT NOT NULL DEFAULT 1 COMMENT '1 可用 2 锁定 3 归档 4 已删除 5 异常',
    meta         TEXT NULL COMMENT 'JSON 原始元数据',
    UNIQUE KEY uniq_md5 (md5),
    KEY idx_category (category_id),
    KEY idx_upload_user (upload_user),
    CONSTRAINT fk_doc_cat FOREIGN KEY (category_id) REFERENCES t_category(cat_id),
    CONSTRAINT fk_doc_user FOREIGN KEY (upload_user) REFERENCES t_user(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 5. 文档—标签关联表
CREATE TABLE IF NOT EXISTS t_doc_tag (
    doc_id INT NOT NULL,
    tag_id INT NOT NULL,
    PRIMARY KEY (doc_id, tag_id),
    CONSTRAINT fk_dt_doc FOREIGN KEY (doc_id) REFERENCES t_document(doc_id),
    CONSTRAINT fk_dt_tag FOREIGN KEY (tag_id) REFERENCES t_tag(tag_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 6. 文档版本表
CREATE TABLE IF NOT EXISTS t_doc_version (
    version_id   INT AUTO_INCREMENT PRIMARY KEY,
    doc_id       INT NOT NULL,
    version_no   INT NOT NULL,
    file_path    VARCHAR(300) NOT NULL,
    change_user  INT NOT NULL,
    change_time  DATETIME NOT NULL,
    change_note  VARCHAR(300) NULL,
    UNIQUE KEY uk_doc_version (doc_id, version_no),
    CONSTRAINT fk_ver_doc FOREIGN KEY (doc_id) REFERENCES t_document(doc_id),
    CONSTRAINT fk_ver_user FOREIGN KEY (change_user) REFERENCES t_user(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 7. 书签表
CREATE TABLE IF NOT EXISTS t_bookmark (
    bookmark_id INT AUTO_INCREMENT PRIMARY KEY,
    user_id     INT NOT NULL,
    doc_id      INT NOT NULL,
    page_no     INT NOT NULL,
    note        VARCHAR(300) NULL,
    UNIQUE KEY uk_bookmark (user_id, doc_id, page_no),
    CONSTRAINT fk_bm_user FOREIGN KEY (user_id) REFERENCES t_user(user_id),
    CONSTRAINT fk_bm_doc FOREIGN KEY (doc_id) REFERENCES t_document(doc_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 8. 批注表
CREATE TABLE IF NOT EXISTS t_annotation (
    anno_id  INT AUTO_INCREMENT PRIMARY KEY,
    user_id  INT NOT NULL,
    doc_id   INT NOT NULL,
    page_no  INT NOT NULL,
    pos_x    FLOAT NULL,
    pos_y    FLOAT NULL,
    content  TEXT NOT NULL,
    CONSTRAINT fk_an_user FOREIGN KEY (user_id) REFERENCES t_user(user_id),
    CONSTRAINT fk_an_doc FOREIGN KEY (doc_id) REFERENCES t_document(doc_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 9. 权限表
CREATE TABLE IF NOT EXISTS t_permission (
    perm_id      INT AUTO_INCREMENT PRIMARY KEY,
    role         VARCHAR(20) NOT NULL,
    can_download BOOLEAN NOT NULL,
    can_print    BOOLEAN NOT NULL,
    can_edit     BOOLEAN NOT NULL,
    UNIQUE KEY uk_role (role)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 10. 操作日志表（业务禁止物理删除）
CREATE TABLE IF NOT EXISTS t_operation_log (
    log_id   BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id  INT NOT NULL,
    action   VARCHAR(50) NOT NULL,
    detail   TEXT NULL,
    ip       VARCHAR(50) NULL,
    `time`   DATETIME NOT NULL,
    KEY idx_log_time (`time`),
    CONSTRAINT fk_log_user FOREIGN KEY (user_id) REFERENCES t_user(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 11. OCR 识别记录表（同时保存文本型 PDF 的逐页抽取文本，供全文检索）
CREATE TABLE IF NOT EXISTS t_ocr_record (
    record_id INT AUTO_INCREMENT PRIMARY KEY,
    doc_id    INT NOT NULL,
    page_no   INT NOT NULL,
    `text`    TEXT NOT NULL,
    ocr_time  DATETIME NOT NULL,
    UNIQUE KEY uk_ocr_page (doc_id, page_no),
    CONSTRAINT fk_ocr_doc FOREIGN KEY (doc_id) REFERENCES t_document(doc_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 初始权限矩阵
INSERT INTO t_permission(role, can_download, can_print, can_edit) VALUES
('Admin',       TRUE,  TRUE,  TRUE),
('DocAdmin',    TRUE,  TRUE,  TRUE),
('GeneralUser', TRUE,  FALSE, FALSE)
ON DUPLICATE KEY UPDATE
 can_download = VALUES(can_download),
 can_print    = VALUES(can_print),
 can_edit     = VALUES(can_edit);
