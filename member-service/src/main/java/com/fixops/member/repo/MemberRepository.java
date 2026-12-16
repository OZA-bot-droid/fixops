package com.fixops.member.repo;

import com.fixops.member.model.Member;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MemberRepository extends JpaRepository<Member, Long> {
    java.util.Optional<Member> findByEmail(String email);
    java.util.Optional<Member> findByLoginId(String loginId);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select m from Member m where m.loginId = :loginId and m.accountType = 'PERSONAL'")
    java.util.Optional<Member> lockPersonalByLoginId(@org.springframework.data.repository.query.Param("loginId") String loginId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select m from Member m where m.loginId = :loginId and m.accountType = 'HOUSEHOLD'")
    java.util.Optional<Member> lockHouseholdByLoginId(@org.springframework.data.repository.query.Param("loginId") String loginId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select m from Member m where m.id = :id")
    java.util.Optional<Member> lockById(@org.springframework.data.repository.query.Param("id") Long id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select m from Member m where m.email = :email")
    java.util.Optional<Member> lockByEmail(@org.springframework.data.repository.query.Param("email") String email);
}
