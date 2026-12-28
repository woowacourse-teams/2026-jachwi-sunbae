package com.jachwisunbae.member.repository;

import java.time.LocalDateTime;

/** 회원 행을 잠근 트랜잭션 안에서 도메인별로 처리할 소유 데이터 작업. */
public interface MemberDataLifecycle {

    void merge(Long source, Long target, LocalDateTime mergedAt);

    void withdraw(Long memberId, LocalDateTime withdrawnAt);
}
