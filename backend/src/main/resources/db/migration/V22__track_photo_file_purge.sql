-- 매물·회원을 삭제하고 90일이 지난 사진 파일의 파기 완료 시각과, 실패했을 때 다시 시도할 시각을 기록한다.
-- 사진 메타데이터는 그대로 남긴다.
ALTER TABLE property_photos
    ADD COLUMN storage_purged_at DATETIME(6) NULL,
    ADD COLUMN storage_purge_next_attempt_at DATETIME(6) NULL;
