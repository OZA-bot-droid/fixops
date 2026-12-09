package com.fixops.member.model;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "members")
public class Member {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(unique = true)
    public String email;
    @Column(name = "account_type", nullable = false, length = 16)
    public String accountType = "PERSONAL";
    @Column(name = "login_id", unique = true, length = 100)
    public String loginId;
    @Column(name = "must_change_password", nullable = false)
    public boolean mustChangePassword;

    public boolean isPersonal() { return "PERSONAL".equals(accountType); }
    @Column(name = "password_hash", nullable = false)
    public String passwordHash;
    @Column(name = "display_name", nullable = false)
    public String displayName;
    @Column(name = "email_verified", nullable = false)
    public boolean emailVerified;
    @Column(name = "platform_admin", nullable = false)
    public boolean platformAdmin;
    @Column(name = "created_at", nullable = false)
    public Instant createdAt = Instant.now();

    protected Member() {
    }

    public Member(String email, String passwordHash, String displayName, boolean emailVerified) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.displayName = displayName;
        this.emailVerified = emailVerified;
    }
}
