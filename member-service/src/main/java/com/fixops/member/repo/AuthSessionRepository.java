package com.fixops.member.repo;

import com.fixops.member.model.AuthSession;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AuthSessionRepository extends JpaRepository<AuthSession, UUID> {
    List<AuthSession> findByMemberIdAndRevokedFalseAndExpiresAtAfterOrderByCreatedAtDescIdAsc(
            Long memberId, Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from AuthSession s where s.id = :id")
    Optional<AuthSession> lockById(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from AuthSession s where s.memberId = :memberId and s.revoked = false order by s.id")
    List<AuthSession> lockActiveByMemberId(@Param("memberId") Long memberId);

    @org.springframework.data.jpa.repository.Query("select s.memberId from AuthSession s where s.id = :sid")
    java.util.Optional<Long> findOwnerId(@org.springframework.data.repository.query.Param("sid") java.util.UUID sid);
    @org.springframework.data.jpa.repository.Query("select s.occupancyVersion from AuthSession s where s.id=:sid and s.occupancyVersion is not null")
    java.util.Optional<Long> findOccupancyVersion(@org.springframework.data.repository.query.Param("sid") java.util.UUID sid);
}
