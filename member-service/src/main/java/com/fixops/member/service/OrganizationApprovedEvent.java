package com.fixops.member.service;

/** 조직 승인 커밋 이후 Asset이 기본 분류를 준비하도록 전달하는 이벤트. */
public record OrganizationApprovedEvent(long organizationId, String industryType) {}
