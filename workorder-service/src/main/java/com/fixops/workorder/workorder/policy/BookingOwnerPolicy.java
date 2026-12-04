package com.fixops.workorder.workorder.policy;

import com.fixops.workorder.common.client.AssetLocationClient;
import com.fixops.workorder.common.response.BusinessException;
import com.fixops.workorder.common.response.ErrorCode;
import com.fixops.workorder.workorder.domain.BookingOwnerRole;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BookingOwnerPolicy {

    private final AssetLocationClient assetLocationClient;


    // 작업지시 생성 시 예약 주체 결정
    public BookingOwnerRole resolve(String bearer, Long organizationId, Long complexId, Long locationId,
                                    boolean reportBased) {

        // 실제 장소 확인
        AssetLocationClient.LocationData location = assetLocationClient.findLocation(bearer, organizationId, complexId,
                                                                                     locationId);


        // 비활성 장소는 신규 작업지시 생성 불가
        if (!"ACTIVE".equals(location.status())) {

            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }


        // 관리자 직접 생성 작업
        if (!reportBased) {

            return BookingOwnerRole.ADMIN;
        }


        // 장소 유형 확인
        if (location.locationType() == null) {

            throw new BusinessException(ErrorCode.DEPENDENCY_UNAVAILABLE);
        }


        return switch (location.locationType()) {

            // 개인 세대는 신고자가 예약
            case "UNIT" -> BookingOwnerRole.USER;


            // 공용시설 및 공장 관련 장소
            case "COMPLEX", "BUILDING", "COMMON_AREA", "FACTORY", "AREA", "LINE", "EQUIPMENT_LOCATION" ->
                    BookingOwnerRole.TECHNICIAN;


            // 정의되지 않은 장소 유형은 허용하지 않음
            default -> throw new BusinessException(ErrorCode.INVALID_INPUT);
        };
    }
}