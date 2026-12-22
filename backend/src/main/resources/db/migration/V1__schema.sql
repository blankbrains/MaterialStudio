-- =====================================================================
-- 素材工坊 V1：表结构
-- MySQL 8.4 / utf8mb4 / InnoDB
-- =====================================================================

CREATE TABLE app_user (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    username      VARCHAR(32)  NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    display_name  VARCHAR(64)  NOT NULL,
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_username (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE template (
    id                   VARCHAR(64)  NOT NULL,
    title                VARCHAR(100) NOT NULL,
    category             VARCHAR(32)  NOT NULL,
    cover_url            VARCHAR(255) NOT NULL,
    description          VARCHAR(500) NOT NULL,
    required_image_count INT          NOT NULL,
    accepted_mime_types  VARCHAR(255) NOT NULL,
    max_file_size_bytes  BIGINT       NOT NULL,
    result_ratio         VARCHAR(16)  NOT NULL DEFAULT '3:2',
    estimated_seconds    INT          NOT NULL DEFAULT 10,
    sort_order           INT          NOT NULL DEFAULT 0,
    active               TINYINT(1)   NOT NULL DEFAULT 1,
    created_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_template_category (category, sort_order)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE template_slot (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    template_id VARCHAR(64)  NOT NULL,
    slot_index  INT          NOT NULL,
    label       VARCHAR(64)  NOT NULL,
    hint        VARCHAR(255) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_slot_tpl_index (template_id, slot_index),
    CONSTRAINT fk_slot_template FOREIGN KEY (template_id) REFERENCES template (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE asset (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    user_id       BIGINT       NOT NULL,
    template_id   VARCHAR(64)  NOT NULL,
    slot_index    INT          NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    stored_path   VARCHAR(255) NOT NULL,
    mime_type     VARCHAR(64)  NOT NULL,
    size_bytes    BIGINT       NOT NULL,
    status        VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE',
    created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_asset_user (user_id, created_at),
    KEY idx_asset_template (template_id, user_id),
    CONSTRAINT fk_asset_user FOREIGN KEY (user_id) REFERENCES app_user (id),
    CONSTRAINT fk_asset_template FOREIGN KEY (template_id) REFERENCES template (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE task (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    user_id         BIGINT       NOT NULL,
    template_id     VARCHAR(64)  NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    current_stage   VARCHAR(16)  NOT NULL DEFAULT 'QUEUED',
    prompt_text     VARCHAR(200) NULL,
    result_url      VARCHAR(255) NULL,
    failed_stage    VARCHAR(16)  NULL,
    failure_code    VARCHAR(48)  NULL,
    failure_message VARCHAR(255) NULL,
    progress        INT          NOT NULL DEFAULT 0,
    version         INT          NOT NULL DEFAULT 0,
    created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    started_at      DATETIME(3)  NULL,
    finished_at     DATETIME(3)  NULL,
    updated_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_task_user_created (user_id, created_at),
    KEY idx_task_status (status),
    CONSTRAINT fk_task_user FOREIGN KEY (user_id) REFERENCES app_user (id),
    CONSTRAINT fk_task_template FOREIGN KEY (template_id) REFERENCES template (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE task_asset (
    id         BIGINT NOT NULL AUTO_INCREMENT,
    task_id    BIGINT NOT NULL,
    asset_id   BIGINT NOT NULL,
    slot_index INT    NOT NULL,
    sort_order INT    NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_task_slot (task_id, slot_index),
    UNIQUE KEY uk_task_asset (task_id, asset_id),
    KEY idx_task_asset_asset (asset_id),
    CONSTRAINT fk_ta_task FOREIGN KEY (task_id) REFERENCES task (id) ON DELETE CASCADE,
    CONSTRAINT fk_ta_asset FOREIGN KEY (asset_id) REFERENCES asset (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE task_stage_log (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    task_id     BIGINT       NOT NULL,
    stage       VARCHAR(16)  NOT NULL,
    event       VARCHAR(16)  NOT NULL,
    message     VARCHAR(255) NULL,
    duration_ms BIGINT       NOT NULL DEFAULT 0,
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_stage_log_task (task_id, id),
    CONSTRAINT fk_log_task FOREIGN KEY (task_id) REFERENCES task (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
