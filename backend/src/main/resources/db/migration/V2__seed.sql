-- =====================================================================
-- 素材工坊 V2：种子数据
-- 演示账号：demo / demo123456，alice / alice123456
-- =====================================================================

INSERT INTO app_user (id, username, password_hash, display_name, created_at, updated_at) VALUES
    (1, 'demo',  '$2a$10$LEMXgjoalL1LMoei.FpqAu/n4HhdoneFE0DZzRf00N4VhepnONGfe', '演示用户', '2026-12-01 10:00:00.000', '2026-12-01 10:00:00.000'),
    (2, 'alice', '$2a$10$hnFeGAyaGpSiZT81FF4uKul4Bhf/DBJJmMcnCwt.TAmwy2XFw910y', 'Alice',    '2026-12-01 10:05:00.000', '2026-12-01 10:05:00.000');

INSERT INTO template (id, title, category, cover_url, description, required_image_count, accepted_mime_types, max_file_size_bytes, result_ratio, estimated_seconds, sort_order, active) VALUES
    ('demo-postcard',       '旅行明信片',     '创意图片', '/demo/covers/demo-postcard.png',       '上传 2 张旅行照片，模拟生成一张复古风格的旅行明信片',        2, 'image/jpeg,image/png', 5242880, '3:2', 10, 1, 1),
    ('demo-xmas-card',      '圣诞贺卡',       '节日贺卡', '/demo/covers/demo-xmas-card.png',      '上传 1 张照片，生成带节日边框的圣诞贺卡',                  1, 'image/jpeg,image/png', 5242880, '3:2', 8,  2, 1),
    ('demo-pet-avatar',     '宠物头像贴纸',   '宠物生活', '/demo/covers/demo-pet-avatar.png',     '上传 1 张宠物照片，生成圆形头像贴纸',                      1, 'image/jpeg,image/png', 2097152, '1:1', 8,  3, 1),
    ('demo-wedding-invite', '婚礼请柬',       '创意图片', '/demo/covers/demo-wedding-invite.png', '上传人物与场景 2 张照片，生成婚礼请柬封面',                2, 'image/jpeg,image/png', 5242880, '3:2', 12, 4, 1),
    ('demo-sea-journal',    '海边旅行相册页', '旅行风景', '/demo/covers/demo-sea-journal.png',    '上传 3 张海边照片，生成一页旅行相册',                      3, 'image/jpeg,image/png', 5242880, '3:2', 14, 5, 1),
    ('demo-couple-frame',   '情侣合影相框',   '宠物生活', '/demo/covers/demo-couple-frame.png',   '上传 2 张合影，生成带文字的情侣相框',                      2, 'image/jpeg,image/png', 5242880, '3:2', 10, 6, 1);

INSERT INTO template_slot (template_id, slot_index, label, hint) VALUES
    ('demo-postcard', 0, '主图（人物或地标）', '建议竖构图，主体居中'),
    ('demo-postcard', 1, '配图（风景）',       '建议横构图，色彩明亮'),
    ('demo-xmas-card', 0, '节日照片',          '建议包含人物或圣诞元素'),
    ('demo-pet-avatar', 0, '宠物正面照',       '正面、光线充足，便于居中裁剪'),
    ('demo-wedding-invite', 0, '人物合影',     '双人正面或侧脸合影'),
    ('demo-wedding-invite', 1, '场景照片',     '婚礼现场或花艺布置'),
    ('demo-sea-journal', 0, '海边主图',        '海天一线或沙滩全景'),
    ('demo-sea-journal', 1, '细节照片',        '贝壳、脚印、饮料等细节'),
    ('demo-sea-journal', 2, '人物照片',        '海边人物或剪影'),
    ('demo-couple-frame', 0, '合影一',         '适合正脸合影'),
    ('demo-couple-frame', 1, '合影二',         '可补充背影或牵手照');

-- 种子历史任务（demo 用户）：3 成功 + 1 失败；不插入伪造的 PROCESSING（避免与启动恢复策略冲突）
INSERT INTO task (id, user_id, template_id, status, current_stage, prompt_text, result_url, failed_stage, failure_code, failure_message, progress, version, created_at, started_at, finished_at, updated_at) VALUES
    (1001, 1, 'demo-xmas-card',  'SUCCEEDED', 'DONE',     '圣诞快乐',     '/demo/results/seed-1001.png', NULL,          NULL,            NULL,                       100, 3, '2026-12-20 10:00:00.000', '2026-12-20 10:00:01.000', '2026-12-20 10:00:10.000', '2026-12-20 10:00:10.000'),
    (1002, 1, 'demo-postcard',   'FAILED',    'GENERATE', '海边的夏天',   NULL,                          'GENERATE',    'MOCK_INJECTED', '模拟生成失败（mock）',      35,  3, '2026-12-20 11:00:00.000', '2026-12-20 11:00:01.000', '2026-12-20 11:00:04.000', '2026-12-20 11:00:04.000'),
    (1003, 1, 'demo-pet-avatar', 'SUCCEEDED', 'DONE',     '我家的小狗',   '/demo/results/seed-1003.png', NULL,          NULL,            NULL,                       100, 3, '2026-12-20 12:00:00.000', '2026-12-20 12:00:01.000', '2026-12-20 12:00:08.000', '2026-12-20 12:00:08.000'),
    (1004, 1, 'demo-sea-journal','SUCCEEDED', 'DONE',     '夏天的海边',   '/demo/results/seed-1004.png', NULL,          NULL,            NULL,                       100, 4, '2026-12-21 09:00:00.000', '2026-12-21 09:00:01.000', '2026-12-21 09:00:14.000', '2026-12-21 09:00:14.000');

-- 种子任务阶段日志（成功任务：三阶段 STARTED/SUCCEEDED；失败任务：ASSET_CHECK 成功、GENERATE 失败）
INSERT INTO task_stage_log (task_id, stage, event, message, duration_ms, created_at) VALUES
    (1001, 'QUEUED',      'CREATED',   '任务已受理，等待处理',  0,    '2026-12-20 10:00:00.000'),
    (1001, 'ASSET_CHECK', 'STARTED',   '开始素材检查',          0,    '2026-12-20 10:00:01.000'),
    (1001, 'ASSET_CHECK', 'SUCCEEDED', '1 个素材均可用',        800,  '2026-12-20 10:00:01.800'),
    (1001, 'GENERATE',    'STARTED',   '开始模拟生成',          0,    '2026-12-20 10:00:01.810'),
    (1001, 'GENERATE',    'SUCCEEDED', '已生成 1200x800 结果图', 7500, '2026-12-20 10:00:09.310'),
    (1001, 'FINALIZE',    'STARTED',   '开始结果整理',          0,    '2026-12-20 10:00:09.320'),
    (1001, 'FINALIZE',    'SUCCEEDED', '结果已就绪',            700,  '2026-12-20 10:00:10.020'),

    (1002, 'QUEUED',      'CREATED',   '任务已受理，等待处理',  0,    '2026-12-20 11:00:00.000'),
    (1002, 'ASSET_CHECK', 'STARTED',   '开始素材检查',          0,    '2026-12-20 11:00:01.000'),
    (1002, 'ASSET_CHECK', 'SUCCEEDED', '2 个素材均可用',        800,  '2026-12-20 11:00:01.800'),
    (1002, 'GENERATE',    'STARTED',   '开始模拟生成',          0,    '2026-12-20 11:00:01.810'),
    (1002, 'GENERATE',    'FAILED',    '模拟生成失败（mock）',  2200, '2026-12-20 11:00:04.010'),

    (1003, 'QUEUED',      'CREATED',   '任务已受理，等待处理',  0,    '2026-12-20 12:00:00.000'),
    (1003, 'ASSET_CHECK', 'STARTED',   '开始素材检查',          0,    '2026-12-20 12:00:01.000'),
    (1003, 'ASSET_CHECK', 'SUCCEEDED', '1 个素材均可用',        800,  '2026-12-20 12:00:01.800'),
    (1003, 'GENERATE',    'STARTED',   '开始模拟生成',          0,    '2026-12-20 12:00:01.810'),
    (1003, 'GENERATE',    'SUCCEEDED', '已生成 1200x800 结果图', 5500, '2026-12-20 12:00:07.310'),
    (1003, 'FINALIZE',    'STARTED',   '开始结果整理',          0,    '2026-12-20 12:00:07.320'),
    (1003, 'FINALIZE',    'SUCCEEDED', '结果已就绪',            700,  '2026-12-20 12:00:08.020'),

    (1004, 'QUEUED',      'CREATED',   '任务已受理，等待处理',  0,    '2026-12-21 09:00:00.000'),
    (1004, 'ASSET_CHECK', 'STARTED',   '开始素材检查',          0,    '2026-12-21 09:00:01.000'),
    (1004, 'ASSET_CHECK', 'SUCCEEDED', '3 个素材均可用',        800,  '2026-12-21 09:00:01.800'),
    (1004, 'GENERATE',    'STARTED',   '开始模拟生成',          0,    '2026-12-21 09:00:01.810'),
    (1004, 'GENERATE',    'SUCCEEDED', '已生成 1200x800 结果图', 11000,'2026-12-21 09:00:12.810'),
    (1004, 'FINALIZE',    'STARTED',   '开始结果整理',          0,    '2026-12-21 09:00:12.820'),
    (1004, 'FINALIZE',    'SUCCEEDED', '结果已就绪',            700,  '2026-12-21 09:00:13.520');
