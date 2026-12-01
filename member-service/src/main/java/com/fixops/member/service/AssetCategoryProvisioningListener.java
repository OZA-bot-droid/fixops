package com.fixops.member.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** 승인 트랜잭션이 커밋된 뒤 Asset에 기본 카테고리 생성을 요청한다. */
@Component
public class AssetCategoryProvisioningListener {
    private static final Logger log = LoggerFactory.getLogger(AssetCategoryProvisioningListener.class);
    private final AssetCategoryProvisioningClient client;

    public AssetCategoryProvisioningListener(AssetCategoryProvisioningClient client) {
        this.client = client;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrganizationApproved(OrganizationApprovedEvent event) {
        try {
            client.initialize(event.organizationId(), event.industryType());
        } catch (RuntimeException exception) {
            // 승인 완료는 유지하고, Asset 카테고리 조회 시 자동 초기화되도록 둔다.
            log.warn("Could not initialize Asset categories for approved organization {}", event.organizationId(), exception);
        }
    }
}
