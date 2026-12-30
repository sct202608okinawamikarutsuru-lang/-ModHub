package com.modhub.model;

import jakarta.persistence.*;
import java.time.Instant;

/** 通報内容は管理者のみに表示する。Mod削除後も記録を残せるようIDを保持する。 */
@Entity
@Table(name = "content_reports", indexes = @Index(name = "idx_reports_handled", columnList = "handled,created_at"))
public class ContentReport {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long modId;
    @Column(nullable = false, length = 200) private String modTitle;
    @Column(length = 64) private String modHash;
    @Column(nullable = false, length = 30) private String category;
    @Column(nullable = false, length = 2000) private String details;
    @Column(length = 254) private String contact;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(nullable = false) private boolean handled;
    private Instant handledAt;

    protected ContentReport() {}
    public ContentReport(Mod mod, String category, String details, String contact) {
        this.modId = mod.getId();
        this.modTitle = mod.getTitle();
        this.modHash = mod.getFileHash();
        this.category = category;
        this.details = details;
        this.contact = contact;
        this.createdAt = Instant.now();
    }
    public Long getId() { return id; }
    public Long getModId() { return modId; }
    public String getModTitle() { return modTitle; }
    public String getModHash() { return modHash; }
    public String getCategory() { return category; }
    public String getDetails() { return details; }
    public String getContact() { return contact; }
    public Instant getCreatedAt() { return createdAt; }
    public boolean isHandled() { return handled; }
    public Instant getHandledAt() { return handledAt; }
    public void markHandled() { handled = true; handledAt = Instant.now(); }
}
