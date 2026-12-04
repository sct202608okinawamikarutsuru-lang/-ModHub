package com.modhub.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

/**
 * Mod の削除申請を表すエンティティ。
 *
 * <p>ユーザーが他者（または自分）の Mod の削除を求める際の申請レコードで、
 * 管理者が {@link DeletionStatus} を承認／却下することで処理される。
 * 対象 Mod と申請者はどちらも必須の関連として保持する。</p>
 */
@Entity
@Table(name = "deletion_requests")
public class DeletionRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * ON DELETE CASCADE: Mod 削除時にその削除申請も一緒に削除される (設計書 2 章)。
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "mod_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Mod mod;

    /** 申請を行ったユーザー。 */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** 申請者が記入した削除理由（任意、長文可）。 */
    @Column(columnDefinition = "TEXT")
    private String reason;

    /** 審査状態。作成時は {@link DeletionStatus#PENDING}、文字列として保存する。 */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DeletionStatus status = DeletionStatus.PENDING;

    /** 申請日時（作成時に自動設定され、更新しない）。 */
    @CreationTimestamp
    @Column(name = "requested_at", nullable = false, updatable = false)
    private LocalDateTime requestedAt;

    /** 管理者が承認／却下を判断した日時。未判断の間は {@code null}。 */
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    protected DeletionRequest() {
    }

    public DeletionRequest(Mod mod, User user, String reason) {
        this.mod = mod;
        this.user = user;
        this.reason = reason;
        this.status = DeletionStatus.PENDING;
    }

    public Long getId() {
        return id;
    }

    public Mod getMod() {
        return mod;
    }

    public User getUser() {
        return user;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public DeletionStatus getStatus() {
        return status;
    }

    public void setStatus(DeletionStatus status) {
        this.status = status;
    }

    public LocalDateTime getRequestedAt() {
        return requestedAt;
    }

    public LocalDateTime getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(LocalDateTime decidedAt) {
        this.decidedAt = decidedAt;
    }
}
