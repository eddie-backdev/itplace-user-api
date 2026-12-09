-- Restore source labels and categories from the complete official SKT brand/category snapshot captured 2026-11-02.
-- Official tabs: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/list-tab1.do?pageNum=0
-- Official filtered listings: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/brandList.do
-- Snapshot is the 181 unique official numeric brand IDs and their explicit category-tab labels.
-- Partner identity is matched only by active SKT policy sourceKey ID + official detail URL brandId; names are not used.
-- 24 reviewed per-brand mappings below are supported by official detail pages; FujiFilmMall (6002) intentionally remains uncategorized.
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '60s';

CREATE TEMPORARY TABLE official_skt_brand_category (source_brand_id varchar(20) PRIMARY KEY, source_category varchar(100) NOT NULL) ON COMMIT DROP;
INSERT INTO official_skt_brand_category (source_brand_id, source_category) VALUES
    ('1053', '베이커리'),
    ('1084', '베이커리'),
    ('1121', '베이커리'),
    ('1151', '베이커리'),
    ('62', '베이커리'),
    ('1097', '베이커리'),
    ('1173', '외식'),
    ('1094', '외식'),
    ('918', '외식'),
    ('5279', '외식'),
    ('5461', '외식'),
    ('5525', '외식'),
    ('124', '외식'),
    ('5778', '외식'),
    ('5242', '외식'),
    ('5780', '외식'),
    ('5246', '외식'),
    ('5779', '외식'),
    ('5968', '외식'),
    ('998', '카페/아이스크림'),
    ('771', '카페/아이스크림'),
    ('67', '카페/아이스크림'),
    ('992', '카페/아이스크림'),
    ('5393', '카페/아이스크림'),
    ('887', '카페/아이스크림'),
    ('5763', '카페/아이스크림'),
    ('5051', '카페/아이스크림'),
    ('5614', '카페/아이스크림'),
    ('5569', '카페/아이스크림'),
    ('5408', '카페/아이스크림'),
    ('1093', '카페/아이스크림'),
    ('14', '피자/치킨'),
    ('888', '피자/치킨'),
    ('329', '피자/치킨'),
    ('5814', '피자/치킨'),
    ('5216', '피자/치킨'),
    ('5497', '피자/치킨'),
    ('5543', '피자/치킨'),
    ('5818', '피자/치킨'),
    ('1182', '교통'),
    ('5260', '교통'),
    ('5259', '교통'),
    ('5667', '교통'),
    ('5140', '금융/통신'),
    ('5088', '금융/통신'),
    ('5396', '금융/통신'),
    ('763', '금융/통신'),
    ('5086', '금융/통신'),
    ('997', '금융/통신'),
    ('5087', '금융/통신'),
    ('5210', '반려동물'),
    ('5082', '반려동물'),
    ('5367', '반려동물'),
    ('5355', '반려동물'),
    ('5357', '반려동물'),
    ('5358', '반려동물'),
    ('5364', '반려동물'),
    ('5057', '생활/건강'),
    ('5273', '생활/건강'),
    ('5209', '생활/건강'),
    ('970', '생활/건강'),
    ('5085', '생활/건강'),
    ('5611', '생활/건강'),
    ('5918', '생활/건강'),
    ('6002', '생활/건강'),
    ('6011', '생활/건강'),
    ('72', '쇼핑'),
    ('1083', '쇼핑'),
    ('923', '쇼핑'),
    ('5252', '쇼핑'),
    ('3696', '쇼핑'),
    ('4987', '쇼핑'),
    ('5243', '쇼핑'),
    ('5223', '쇼핑'),
    ('5495', '쇼핑'),
    ('5715', '쇼핑'),
    ('5366', '쇼핑'),
    ('5394', '쇼핑'),
    ('5204', '쇼핑'),
    ('5772', '쇼핑'),
    ('5640', '쇼핑'),
    ('5264', '쇼핑'),
    ('5621', '쇼핑'),
    ('5552', '쇼핑'),
    ('5448', '쇼핑'),
    ('5427', '쇼핑'),
    ('5601', '쇼핑'),
    ('5664', '쇼핑'),
    ('6054', '쇼핑'),
    ('5302', '패션/뷰티'),
    ('5257', '패션/뷰티'),
    ('1060', '패션/뷰티'),
    ('5045', '패션/뷰티'),
    ('5643', '패션/뷰티'),
    ('5916', '패션/뷰티'),
    ('5927', '패션/뷰티'),
    ('5899', '패션/뷰티'),
    ('5796', '패션/뷰티'),
    ('5340', '패션/뷰티'),
    ('5582', '패션/뷰티'),
    ('5602', '패션/뷰티'),
    ('772', '패션/뷰티'),
    ('5979', '패션/뷰티'),
    ('5504', '패션/뷰티'),
    ('146', '편의점'),
    ('924', '편의점'),
    ('5321', '편의점'),
    ('247', '교육'),
    ('5428', '교육'),
    ('5426', '교육'),
    ('5537', '교육'),
    ('5277', '교육'),
    ('5290', '교육'),
    ('6012', '교육'),
    ('5758', '교육'),
    ('160', '여행'),
    ('1045', '여행'),
    ('5053', '여행'),
    ('755', '여행'),
    ('5092', '여행'),
    ('217', '여행'),
    ('5129', '여행'),
    ('1054', '여행'),
    ('5047', '여행'),
    ('5414', '여행'),
    ('5306', '여행'),
    ('1068', '여행'),
    ('5253', '여행'),
    ('5517', '여행'),
    ('5291', '여행'),
    ('4611', '여행'),
    ('5307', '여행'),
    ('5938', '여행'),
    ('973', '영화/공연/전시'),
    ('968', '영화/공연/전시'),
    ('1020', '영화/공연/전시'),
    ('5416', '영화/공연/전시'),
    ('5957', '영화/공연/전시'),
    ('6013', '영화/공연/전시'),
    ('6053', '영화/공연/전시'),
    ('774', '콘텐츠'),
    ('1213', '콘텐츠'),
    ('310', '콘텐츠'),
    ('5083', '콘텐츠'),
    ('5195', '콘텐츠'),
    ('927', '키즈(ZEM)'),
    ('5540', '키즈(ZEM)'),
    ('5630', '키즈(ZEM)'),
    ('5017', '키즈(ZEM)'),
    ('5631', '키즈(ZEM)'),
    ('5629', '키즈(ZEM)'),
    ('152', '키즈(ZEM)'),
    ('5633', '키즈(ZEM)'),
    ('5589', '키즈(ZEM)'),
    ('5628', '키즈(ZEM)'),
    ('996', '테마파크'),
    ('73', '테마파크'),
    ('5244', '테마파크'),
    ('1052', '테마파크'),
    ('5037', '테마파크'),
    ('311', '테마파크'),
    ('1136', '테마파크'),
    ('5503', '테마파크'),
    ('1177', '테마파크'),
    ('1023', '테마파크'),
    ('5225', '테마파크'),
    ('1067', '테마파크'),
    ('1099', '테마파크'),
    ('5325', '테마파크'),
    ('1156', '테마파크'),
    ('5755', '테마파크'),
    ('5405', '테마파크'),
    ('5337', '테마파크'),
    ('5972', '테마파크'),
    ('5192', '테마파크'),
    ('5155', '테마파크'),
    ('5802', '테마파크'),
    ('5756', '테마파크'),
    ('5717', '테마파크'),
    ('5973', '테마파크'),
    ('2518', '테마파크');

CREATE TEMPORARY TABLE official_skt_partner_category_override (source_brand_id varchar(20) PRIMARY KEY, category_code varchar(50) NOT NULL) ON COMMIT DROP;
INSERT INTO official_skt_partner_category_override (source_brand_id, category_code) VALUES
    -- Official ID 772, 아이피아: 아이피아 안경 매장 혜택 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=772
    ('772', '뷰티/건강'),
    -- Official ID 927, 키자니아: 키자니아 반일권 입장 할인 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=927
    ('927', '엑티비티'),
    -- Official ID 970, 스코피: 사진 인화 및 포토북 구매 혜택 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=970
    ('970', '생활/편의'),
    -- Official ID 1060, 제오헤어: 커트·펌·염색 시술 혜택 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=1060
    ('1060', '뷰티/건강'),
    -- Official ID 5017, 타요키즈카페: 타요키즈카페 현장 이용권 할인 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5017
    ('5017', '엑티비티'),
    -- Official ID 5045, 안경매니저: 안경 매장 혜택; SKT detail excludes some product items Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5045
    ('5045', '뷰티/건강'),
    -- Official ID 5057, 퍼블로그: 사진 인화와 포토북 주문 혜택 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5057
    ('5057', '생활/편의'),
    -- Official ID 5085, 리바이북: 포토북 편집 및 주문, 사진책 서비스 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5085
    ('5085', '생활/편의'),
    -- Official ID 5257, 이니스프리: 리필 전용 리스테이 상품 쿠폰; official tab is 패션/뷰티 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5257
    ('5257', '뷰티/건강'),
    -- Official ID 5302, 이랜드몰: 상시 5만원 이상 구매 쿠폰; 이랜드몰 온라인 구매 과정이 상세에 기재됨 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5302
    ('5302', '쇼핑'),
    -- Official ID 5340, 에필로우: SKT 상세 상단 소개가 기능성 클린·비건 뷰티로 명시; 피부·뷰티 제품 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5340
    ('5340', '뷰티/건강'),
    -- Official ID 5504, 아이러브탠: 아이러브탠 지점 이용 쿠폰; 태닝 서비스 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5504
    ('5504', '뷰티/건강'),
    -- Official ID 5582, VOG Hair: 헤어 시술 및 헤어 클리닉 혜택 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5582
    ('5582', '뷰티/건강'),
    -- Official ID 5589, 엘리하이/엠베스트: 유아·초등·중등 학습 상품 무료 체험 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5589
    ('5589', '교육'),
    -- Official ID 5602, 컨티뉴: 온라인몰 전 제품 구매 쿠폰과 알루미늄 카드홀더 1+1 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5602
    ('5602', '쇼핑'),
    -- Official ID 5611, 런드리고: 런드리고 세탁·수선 쿠폰 및 수거 신청 흐름 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5611
    ('5611', '생활/편의'),
    -- Official ID 5628, 코드모스: 유아·유치·초등·중등 대상 코딩·디지털 학습 콘텐츠 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5628
    ('5628', '교육'),
    -- Official ID 5631, 티니핑월드 인 판교: 티니핑월드 입장권 할인 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5631
    ('5631', '엑티비티'),
    -- Official ID 5796, 셀퓨전씨: 공식 패션/뷰티 탭 소속; 상세 혜택은 상품 전반 할인으로만 기재 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5796
    ('5796', '뷰티/건강'),
    -- Official ID 5899, 헉슬리: 공식 패션/뷰티 탭 소속; 상세 혜택은 제품 전반 할인으로만 기재 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5899
    ('5899', '뷰티/건강'),
    -- Official ID 5916, 아떼: 공식 패션/뷰티 탭 소속; 상세 혜택은 제품 전반 할인으로만 기재 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5916
    ('5916', '뷰티/건강'),
    -- Official ID 5918, 어떠케어: 건강검진 예약 할인 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5918
    ('5918', '뷰티/건강'),
    -- Official ID 5927, 아로마티카: 리필 제품 및 전제품 쿠폰; official tab is 패션/뷰티 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=5927
    ('5927', '뷰티/건강'),
    -- Official ID 6011, 오붓: SKT 상세 상단 소개가 요가·필라테스·헬스 자유이용권을 명시 Evidence: https://sktmembership.tworld.co.kr/mps/pc-bff/benefitbrand/detail.do?brandId=6011
    ('6011', '엑티비티');

-- Fill missing source labels only where policy and official URL independently agree on a listed source ID.
UPDATE benefitCarrierPolicy p
SET sourceCategory = o.source_category
FROM benefit b, partner partner, official_skt_brand_category o
WHERE p.benefitId = b.benefitId
  AND partner.partnerId = b.partnerId AND partner.category IS NULL
  AND p.carrier = 'SKT' AND p.active AND b.active
  AND (p.sourceCategory IS NULL OR btrim(p.sourceCategory) = '')
  AND p.sourceKey ~ '^SKT:[0-9]+'
  AND substring(p.sourceKey from '^SKT:([0-9]+)') = o.source_brand_id
  AND p.sourceUrl ~ '^https://sktmembership[.]tworld[.]co[.]kr/mps/pc-bff/benefitbrand/detail[.]do[?]brandId=[0-9]+$'
  AND substring(p.sourceUrl from '[?]brandId=([0-9]+)$') = o.source_brand_id;

-- Apply exact-ID reviewed overrides first, then only direct canonical or unambiguous active alias mappings.
WITH candidates AS (
    SELECT b.partnerId AS partner_id, override.category_code
    FROM benefit b
    JOIN benefitCarrierPolicy p ON p.benefitId = b.benefitId AND p.carrier = 'SKT' AND p.active
    JOIN partner partner ON partner.partnerId = b.partnerId AND partner.category IS NULL
    JOIN official_skt_partner_category_override override
      ON override.source_brand_id = substring(p.sourceKey from '^SKT:([0-9]+)')
     AND p.sourceUrl ~ '^https://sktmembership[.]tworld[.]co[.]kr/mps/pc-bff/benefitbrand/detail[.]do[?]brandId=[0-9]+$'
     AND substring(p.sourceUrl from '[?]brandId=([0-9]+)$') = override.source_brand_id
    WHERE b.active
), mapped_categories AS (
    SELECT c.partner_id, c.category_code
    FROM candidates c
    JOIN partner_category category ON category.code = c.category_code AND category.active
    UNION
    SELECT b.partnerId AS partner_id, category.code AS category_code
    FROM benefit b
    JOIN benefitCarrierPolicy p ON p.benefitId = b.benefitId AND p.carrier = 'SKT' AND p.active
    JOIN partner partner ON partner.partnerId = b.partnerId AND partner.category IS NULL
    JOIN partner_category category ON category.code = btrim(p.sourceCategory) AND category.active
    WHERE b.active AND p.sourceCategory IS NOT NULL AND btrim(p.sourceCategory) <> ''
      AND NOT EXISTS (SELECT 1 FROM official_skt_partner_category_override o
                      WHERE o.source_brand_id = substring(p.sourceKey from '^SKT:([0-9]+)')
                        AND p.sourceUrl ~ '^https://sktmembership[.]tworld[.]co[.]kr/mps/pc-bff/benefitbrand/detail[.]do[?]brandId=[0-9]+$'
                        AND substring(p.sourceUrl from '[?]brandId=([0-9]+)$') = o.source_brand_id)
    UNION
    SELECT b.partnerId AS partner_id, alias.category_code
    FROM benefit b
    JOIN benefitCarrierPolicy p ON p.benefitId = b.benefitId AND p.carrier = 'SKT' AND p.active
    JOIN partner partner ON partner.partnerId = b.partnerId AND partner.category IS NULL
    JOIN partner_category_alias alias ON alias.carrier_code = p.carrier
      AND upper(btrim(alias.source_label)) = upper(btrim(p.sourceCategory))
    JOIN partner_category category ON category.code = alias.category_code AND category.active
    WHERE b.active AND p.sourceCategory IS NOT NULL AND btrim(p.sourceCategory) <> ''
      AND NOT EXISTS (SELECT 1 FROM official_skt_partner_category_override o
                      WHERE o.source_brand_id = substring(p.sourceKey from '^SKT:([0-9]+)')
                        AND p.sourceUrl ~ '^https://sktmembership[.]tworld[.]co[.]kr/mps/pc-bff/benefitbrand/detail[.]do[?]brandId=[0-9]+$'
                        AND substring(p.sourceUrl from '[?]brandId=([0-9]+)$') = o.source_brand_id)
), unambiguous AS (
    SELECT partner_id, min(category_code) AS category_code
    FROM mapped_categories
    GROUP BY partner_id
    HAVING count(*) = 1
)
UPDATE partner p
SET category = u.category_code
FROM unambiguous u
WHERE p.partnerId = u.partner_id AND p.category IS NULL;
