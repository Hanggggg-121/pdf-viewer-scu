-- 便携模式（H2 文件数据库）建表脚本，字段与 MySQL 版 11 张表一致
CREATE TABLE IF NOT EXISTS t_user (
    user_id     INT AUTO_INCREMENT PRIMARY KEY,
    user_name   VARCHAR(50) NOT NULL,
    password    VARCHAR(128) NOT NULL,
    real_name   VARCHAR(50),
    role        VARCHAR(20) NOT NULL,
    email       VARCHAR(100),
    phone       VARCHAR(20),
    status      INT NOT NULL DEFAULT 1,
    create_time DATETIME NOT NULL,
    CONSTRAINT uk_user_name UNIQUE (user_name)
);

CREATE TABLE IF NOT EXISTS t_category (
    cat_id    INT AUTO_INCREMENT PRIMARY KEY,
    cat_name  VARCHAR(100) NOT NULL,
    parent_id INT,
    CONSTRAINT uk_cat_parent_name UNIQUE (parent_id, cat_name),
    CONSTRAINT fk_cat_parent FOREIGN KEY (parent_id) REFERENCES t_category(cat_id)
);

CREATE TABLE IF NOT EXISTS t_tag (
    tag_id   INT AUTO_INCREMENT PRIMARY KEY,
    tag_name VARCHAR(50) NOT NULL,
    CONSTRAINT uniq_tag_name UNIQUE (tag_name)
);

CREATE TABLE IF NOT EXISTS t_document (
    doc_id      INT AUTO_INCREMENT PRIMARY KEY,
    file_name   VARCHAR(200) NOT NULL,
    file_path   VARCHAR(300) NOT NULL,
    file_size   BIGINT NOT NULL,
    md5         VARCHAR(64) NOT NULL,
    category_id INT,
    upload_user INT NOT NULL,
    upload_time DATETIME NOT NULL,
    page_count  INT,
    status      INT NOT NULL DEFAULT 1,
    meta        TEXT,
    CONSTRAINT uniq_md5 UNIQUE (md5),
    CONSTRAINT fk_doc_cat FOREIGN KEY (category_id) REFERENCES t_category(cat_id),
    CONSTRAINT fk_doc_user FOREIGN KEY (upload_user) REFERENCES t_user(user_id)
);
CREATE INDEX IF NOT EXISTS idx_category ON t_document(category_id);
CREATE INDEX IF NOT EXISTS idx_upload_user ON t_document(upload_user);

CREATE TABLE IF NOT EXISTS t_doc_tag (
    doc_id INT NOT NULL,
    tag_id INT NOT NULL,
    PRIMARY KEY (doc_id, tag_id),
    CONSTRAINT fk_dt_doc FOREIGN KEY (doc_id) REFERENCES t_document(doc_id),
    CONSTRAINT fk_dt_tag FOREIGN KEY (tag_id) REFERENCES t_tag(tag_id)
);

CREATE TABLE IF NOT EXISTS t_doc_version (
    version_id  INT AUTO_INCREMENT PRIMARY KEY,
    doc_id      INT NOT NULL,
    version_no  INT NOT NULL,
    file_path   VARCHAR(300) NOT NULL,
    change_user INT NOT NULL,
    change_time DATETIME NOT NULL,
    change_note VARCHAR(300),
    CONSTRAINT uk_doc_version UNIQUE (doc_id, version_no),
    CONSTRAINT fk_ver_doc FOREIGN KEY (doc_id) REFERENCES t_document(doc_id),
    CONSTRAINT fk_ver_user FOREIGN KEY (change_user) REFERENCES t_user(user_id)
);

CREATE TABLE IF NOT EXISTS t_bookmark (
    bookmark_id INT AUTO_INCREMENT PRIMARY KEY,
    user_id     INT NOT NULL,
    doc_id      INT NOT NULL,
    page_no     INT NOT NULL,
    note        VARCHAR(300),
    CONSTRAINT uk_bookmark UNIQUE (user_id, doc_id, page_no),
    CONSTRAINT fk_bm_user FOREIGN KEY (user_id) REFERENCES t_user(user_id),
    CONSTRAINT fk_bm_doc FOREIGN KEY (doc_id) REFERENCES t_document(doc_id)
);

CREATE TABLE IF NOT EXISTS t_annotation (
    anno_id INT AUTO_INCREMENT PRIMARY KEY,
    user_id INT NOT NULL,
    doc_id  INT NOT NULL,
    page_no INT NOT NULL,
    pos_x   FLOAT,
    pos_y   FLOAT,
    content TEXT NOT NULL,
    CONSTRAINT fk_an_user FOREIGN KEY (user_id) REFERENCES t_user(user_id),
    CONSTRAINT fk_an_doc FOREIGN KEY (doc_id) REFERENCES t_document(doc_id)
);

CREATE TABLE IF NOT EXISTS t_permission (
    perm_id      INT AUTO_INCREMENT PRIMARY KEY,
    role         VARCHAR(20) NOT NULL,
    can_download BOOLEAN NOT NULL,
    can_print    BOOLEAN NOT NULL,
    can_edit     BOOLEAN NOT NULL,
    CONSTRAINT uk_role UNIQUE (role)
);

CREATE TABLE IF NOT EXISTS t_operation_log (
    log_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id INT NOT NULL,
    action VARCHAR(50) NOT NULL,
    detail TEXT,
    ip     VARCHAR(50),
    time   DATETIME NOT NULL,
    CONSTRAINT fk_log_user FOREIGN KEY (user_id) REFERENCES t_user(user_id)
);
CREATE INDEX IF NOT EXISTS idx_log_time ON t_operation_log(time);

CREATE TABLE IF NOT EXISTS t_ocr_record (
    record_id INT AUTO_INCREMENT PRIMARY KEY,
    doc_id    INT NOT NULL,
    page_no   INT NOT NULL,
    text      TEXT NOT NULL,
    ocr_time  DATETIME NOT NULL,
    CONSTRAINT uk_ocr_page UNIQUE (doc_id, page_no),
    CONSTRAINT fk_ocr_doc FOREIGN KEY (doc_id) REFERENCES t_document(doc_id)
);
