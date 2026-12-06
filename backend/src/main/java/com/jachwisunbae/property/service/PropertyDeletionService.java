package com.jachwisunbae.property.service;

import com.jachwisunbae.common.exception.client.ResourceNotFoundException;
import com.jachwisunbae.common.exception.errorcode.ErrorCode;
import com.jachwisunbae.property.repository.PropertyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 매물은 삭제 시각만 기록한다. 사진 파일은 삭제한 날부터 90일 보관한 뒤 PhotoPurgeService가 파기한다(POL-AUTH-016).
@Service
public class PropertyDeletionService {
    private final PropertyRepository propertyRepository;

    public PropertyDeletionService(final PropertyRepository propertyRepository) {
        this.propertyRepository = propertyRepository;
    }

    @Transactional
    public void delete(final Long memberId, final Long propertyId) {
        propertyRepository.findByIdAndMemberIdForUpdate(propertyId, memberId)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PROPERTY_NOT_FOUND,
                        "매물을 찾을 수 없습니다."));
        propertyRepository.deleteById(propertyId);
    }
}
