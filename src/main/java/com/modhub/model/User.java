package com.modhub.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

/**
 * ModHub の利用者アカウントを表すエンティティ。
 *
 * <p>Mod の投稿者や削除申請の申請者として各エンティティから参照される。
 * 権限は {@code role} で表し、管理者かどうかは {@link #isAdmin()} で判定する。</p>
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** ログイン名。重複登録を防ぐため一意。 */
    @Column(nullable = false, unique = true, length = 50)
    private String username;

    /** 認証用パスワード（ハッシュ化された値を保存する想定の長さ）。 */
    @Column(nullable = false, length = 60)
    private String password;

    /** 権限を表す文字列（例: ROLE_ADMIN）。管理者判定は {@link #isAdmin()} を参照。 */
    @Column(nullable = false, length = 20)
    private String role;

    /** アカウント作成日時（作成時に自動設定され、更新しない）。 */
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected User() {
    }

    public User(String username, String password, String role) {
        this.username = username;
        this.password = password;
        this.role = role;
    }

    public Long getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public boolean isAdmin() {
        return "ROLE_ADMIN".equals(role);
    }
}
