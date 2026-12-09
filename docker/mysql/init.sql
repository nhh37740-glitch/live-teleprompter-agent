SET NAMES utf8mb4;
SET CHARACTER SET utf8mb4;

CREATE DATABASE IF NOT EXISTS teleprompter
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_0900_ai_ci;

USE teleprompter;

-- 1. 直播商品表
CREATE TABLE IF NOT EXISTS products (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    sku_id VARCHAR(64) NOT NULL,
    name VARCHAR(128) NOT NULL,
    spec VARCHAR(64) NOT NULL,
    price DECIMAL(10, 2) NOT NULL,
    ingredients JSON NOT NULL,
    benefits JSON NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_products_sku_id (sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 2. 广告法违禁词及合规替换表
CREATE TABLE IF NOT EXISTS banned_words (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    word VARCHAR(64) NOT NULL,
    replacement VARCHAR(64) NOT NULL,
    category VARCHAR(32) NOT NULL DEFAULT 'GENERAL',
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_banned_words_word (word)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 3. 提词历史落库表
CREATE TABLE IF NOT EXISTS prompt_history (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    room_id VARCHAR(64) NOT NULL,
    event_id VARCHAR(64) NOT NULL,
    seq BIGINT NOT NULL,
    priority VARCHAR(16) NOT NULL,
    final_script TEXT NOT NULL,
    action_advice VARCHAR(255) NOT NULL,
    trigger_reason VARCHAR(255) NOT NULL,
    compliance_status VARCHAR(32) NOT NULL,
    hit_banned_words JSON NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_prompt_history_room_event (room_id, event_id),
    KEY idx_prompt_history_room_seq (room_id, seq),
    KEY idx_prompt_history_room_created (room_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 初始商品 Mock 数据
INSERT IGNORE INTO products (sku_id, name, spec, price, ingredients, benefits) VALUES
('12345', '控油修护精华液', '30ml', 199.00,
 JSON_ARRAY('水杨酸', '烟酰胺', '透明质酸'),
 JSON_ARRAY('控油', '修护', '保湿')),
('12346', '氨基酸净透洁面乳', '150g', 79.00,
 JSON_ARRAY('椰油酰甘氨酸钠', '神经酰胺', '泛醇'),
 JSON_ARRAY('温和清洁', '舒缓', '保湿不紧绷')),
('12347', '清透防晒隔离乳', '50ml', 129.00,
 JSON_ARRAY('二氧化钛', '积雪草提取物', '维生素E'),
 JSON_ARRAY('防晒', '隔离', '轻薄贴肤')),
('12348', '玻色因紧致修护面霜', '50g', 269.00,
 JSON_ARRAY('羟丙基四氢吡喃三醇', '角鲨烷', '胜肽'),
 JSON_ARRAY('紧致', '修护屏障', '深层保湿')),
('12349', '积雪草舒缓修护面膜', '10片/盒', 99.00,
 JSON_ARRAY('积雪草苷', '透明质酸钠', '马齿苋提取物'),
 JSON_ARRAY('舒缓泛红', '补水', '晒后修护'));

-- 初始广告法违禁词及合规替代词（共 110 条）
INSERT IGNORE INTO banned_words (word, replacement, category) VALUES
-- 绝对化/极限用语 (35)
('最强', '专注', 'ABSOLUTE'),
('最好', '优质', 'ABSOLUTE'),
('最佳', '优选', 'ABSOLUTE'),
('最优', '精选', 'ABSOLUTE'),
('最大', '大容量', 'ABSOLUTE'),
('最小', '小巧', 'ABSOLUTE'),
('最高', '高标准', 'ABSOLUTE'),
('最低', '亲民', 'ABSOLUTE'),
('最便宜', '高性价比', 'ABSOLUTE'),
('最划算', '超值', 'ABSOLUTE'),
('最先进', '前沿', 'ABSOLUTE'),
('最科学', '科学配比', 'ABSOLUTE'),
('最有效', '口碑不错', 'ABSOLUTE'),
('最安全', '温和安心', 'ABSOLUTE'),
('最权威', '专业认可', 'ABSOLUTE'),
('最优秀', '出色', 'ABSOLUTE'),
('最顶级', '高品质', 'ABSOLUTE'),
('最受欢迎', '人气口碑', 'ABSOLUTE'),
('第一', '热销', 'ABSOLUTE'),
('NO.1', '人气款', 'ABSOLUTE'),
('TOP1', '人气款', 'ABSOLUTE'),
('唯一', '特色', 'ABSOLUTE'),
('独一无二', '别具特色', 'ABSOLUTE'),
('绝对', '非常', 'ABSOLUTE'),
('极致', '细腻', 'ABSOLUTE'),
('顶级', '高阶', 'ABSOLUTE'),
('顶尖', '出众', 'ABSOLUTE'),
('终极', '进阶', 'ABSOLUTE'),
('极品', '甄选', 'ABSOLUTE'),
('天花板', '口碑之选', 'ABSOLUTE'),
('史上最', '口碑很', 'ABSOLUTE'),
('全网最', '直播间热门', 'ABSOLUTE'),
('全网最低', '直播间专享价', 'ABSOLUTE'),
('全国第一', '人气热销', 'ABSOLUTE'),
('行业第一', '行业口碑款', 'ABSOLUTE'),

-- 医疗/药效宣称用语 (30)
('根治', '改善', 'MEDICAL'),
('治愈', '舒缓改善', 'MEDICAL'),
('治疗', '护理改善', 'MEDICAL'),
('疗效', '护肤表现', 'MEDICAL'),
('药效', '护理体验', 'MEDICAL'),
('消炎', '舒缓', 'MEDICAL'),
('杀菌', '净澈清洁', 'MEDICAL'),
('抑菌', '洁净护理', 'MEDICAL'),
('抗菌', '日常防护', 'MEDICAL'),
('抗病毒', '日常洁净', 'MEDICAL'),
('祛痘根源', '改善油痘肌状态', 'MEDICAL'),
('永不复发', '帮助维持稳定状态', 'MEDICAL'),
('医美级', '院线护理体验', 'MEDICAL'),
('药妆', '功效型护肤', 'MEDICAL'),
('处方级', '专研配方', 'MEDICAL'),
('医疗级', '温和护理级', 'MEDICAL'),
('防癌', '日常呵护', 'MEDICAL'),
('抗癌', '健康生活', 'MEDICAL'),
('降血压', '日常养护', 'MEDICAL'),
('降血糖', '轻负担饮食', 'MEDICAL'),
('预防疾病', '日常健康呵护', 'MEDICAL'),
('临床治愈', '温和修护', 'MEDICAL'),
('无任何副作用', '配方温和', 'MEDICAL'),
('零副作用', '温和亲肤', 'MEDICAL'),
('替代药物', '日常护肤辅助', 'MEDICAL'),
('去病根', '调理肌肤状态', 'MEDICAL'),
('活血化瘀', '舒缓放松', 'MEDICAL'),
('排毒养颜', '净透焕亮', 'MEDICAL'),
('修复受损细胞', '修护肌肤屏障', 'MEDICAL'),
('再生肌肤', '帮助改善肤质', 'MEDICAL'),

-- 夸大功效/承诺用语 (25)
('立竿见影', '较快感受变化', 'EXAGGERATED'),
('立刻见效', '使用后体感舒适', 'EXAGGERATED'),
('马上见效', '坚持使用更明显', 'EXAGGERATED'),
('秒变白', '提亮肤色', 'EXAGGERATED'),
('一夜回春', '改善熬夜暗沉', 'EXAGGERATED'),
('7天换肤', '持续温和护理', 'EXAGGERATED'),
('永久有效', '持久呵护', 'EXAGGERATED'),
('永不反弹', '帮助保持状态', 'EXAGGERATED'),
('百分之百有效', '口碑反馈不错', 'EXAGGERATED'),
('100%有效', '多数用户反馈不错', 'EXAGGERATED'),
('100%安全', '温和配方测试', 'EXAGGERATED'),
('100%纯天然', '甄选植萃成分', 'EXAGGERATED'),
('零过敏', '温和低刺激', 'EXAGGERATED'),
('绝不过敏', '建议敏感肌先耳后试用', 'EXAGGERATED'),
('零添加', '精简配方', 'EXAGGERATED'),
('纯天然无添加', '精简植萃配方', 'EXAGGERATED'),
('包治百病', '多效呵护', 'EXAGGERATED'),
('万能', '多场景适用', 'EXAGGERATED'),
('神器', '好物', 'EXAGGERATED'),
('逆龄', '淡纹紧致', 'EXAGGERATED'),
('返老还童', '改善肌肤状态', 'EXAGGERATED'),
('永葆青春', '呵护年轻肌态', 'EXAGGERATED'),
('换头级', '妆感服帖自然', 'EXAGGERATED'),
('彻底消除', '帮助淡化改善', 'EXAGGERATED'),
('完全去除', '有助于改善', 'EXAGGERATED'),

-- 虚假权威/诱导促销用语 (20)
('国家级', '高标准', 'AUTHORITY'),
('世界级', '国际视野', 'AUTHORITY'),
('皇家', '典雅', 'AUTHORITY'),
('御用', '经典', 'AUTHORITY'),
('特供', '甄选专享', 'AUTHORITY'),
('专供', '专享', 'AUTHORITY'),
('老字号唯一', '经典品牌', 'AUTHORITY'),
('免检产品', '品质严选', 'AUTHORITY'),
('国家免检', '严控质检', 'AUTHORITY'),
('专家一致推荐', '深受护肤爱好者喜爱', 'AUTHORITY'),
('全网首发唯一', '新品上线', 'PROMOTION'),
('错过再无', '本场福利有限', 'PROMOTION'),
('史上最低价', '本场直播间福利价', 'PROMOTION'),
('亏本清仓', '直播间让利福利', 'PROMOTION'),
('赔本甩卖', '直播间专享优惠', 'PROMOTION'),
('假一赔万', '正品保障', 'PROMOTION'),
('绝对保真', '官方正品渠道', 'PROMOTION'),
('买到就是赚到', '性价比很不错', 'PROMOTION'),
('不买后悔', '有需要可以冲', 'PROMOTION'),
('秒杀全网', '本场超值福利', 'PROMOTION');
