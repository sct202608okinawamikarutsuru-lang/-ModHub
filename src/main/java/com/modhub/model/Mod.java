package com.modhub.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * 投稿された Mod を表す、ModHub の中心エンティティ。
 *
 * <p>投稿者（{@link User}）、対応する Minecraft バージョン（{@link McVersion}）と
 * Mod ローダー（{@link ModLoader}）を持ち、アップロードされたファイルの
 * 元ファイル名・保存用ファイル名・サイズ・ハッシュなどのメタ情報も保持する。
 * 一覧・検索で多用されるタイトル、投稿者、バージョン＋ローダーの組み合わせには
 * インデックスを張っている。</p>
 */
@Entity
@Table(name = "mods", indexes = {
        @Index(name = "idx_mods_title", columnList = "title"),
        @Index(name = "idx_mods_user", columnList = "user_id"),
        @Index(name = "idx_mods_version_loader", columnList = "version_id, loader_id")
})
public class Mod {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 投稿者。Mod には必ず投稿者が紐づく。 */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** Mod のタイトル（表示名・検索対象）。 */
    @Column(nullable = false, length = 200)
    private String title;

    /** Mod の説明文（任意、長文可）。 */
    @Column(columnDefinition = "TEXT")
    private String description;

    /** 対応する Minecraft バージョン（未設定の場合あり）。 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "version_id")
    private McVersion version;

    /** 動作前提の Mod ローダー（未設定の場合あり）。 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "loader_id")
    private ModLoader loader;

    /** アップロード時にユーザーが付けていた元のファイル名（表示用）。 */
    @Column(name = "file_name", length = 255)
    private String fileName;

    /**
     * サーバー側で実際に保存するファイル名。
     * 元名との衝突や重複を避けるため一意であり、ダウンロード時はこの名前で実ファイルを引く。
     */
    @Column(name = "stored_file_name", nullable = false, unique = true, length = 255)
    private String storedFileName;

    /** サムネイル画像の保存ファイル名（未設定の場合は {@code null}）。 */
    @Column(name = "thumbnail_name", length = 255)
    private String thumbnailName;

    /** アップロードされたファイルのサイズ（バイト）。 */
    @Column(name = "file_size", nullable = false)
    private long fileSize;

    /**
     * アップロードされた .jar の SHA-256 ハッシュ (16進数64文字)。
     * 同一ファイルの重複投稿を抑止するために使用する。
     * 設計書 v2.2 にはないカラムだが、要件定義書 3.2 の「ハッシュ計算による
     * 重複抑止」を実現するために追加した (実装メモ参照)。
     */
    @Column(name = "file_hash", length = 64)
    private String fileHash;

    /** 投稿日時（作成時に自動設定され、更新しない）。 */
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** 最終更新日時（更新のたびに自動で再設定される）。 */
    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /** null の場合のみ公開。既存DBへの追加時は既存行もnullになる。 */
    @Column(name = "withdrawn_at", updatable = false)
    private LocalDateTime withdrawnAt;

    @Column(name = "withdrawn_reason", length = 100, updatable = false)
    private String withdrawnReason;

    public LocalDateTime getWithdrawnAt() { return withdrawnAt; }
    public String getWithdrawnReason() { return withdrawnReason; }
    public boolean isWithdrawn() { return withdrawnAt != null; }

    public Mod() {
    }

    public Long getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public McVersion getVersion() {
        return version;
    }

    public void setVersion(McVersion version) {
        this.version = version;
    }

    public ModLoader getLoader() {
        return loader;
    }

    public void setLoader(ModLoader loader) {
        this.loader = loader;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getStoredFileName() {
        return storedFileName;
    }

    public void setStoredFileName(String storedFileName) {
        this.storedFileName = storedFileName;
    }

    public String getThumbnailName() {
        return thumbnailName;
    }

    public void setThumbnailName(String thumbnailName) {
        this.thumbnailName = thumbnailName;
    }

    public long getFileSize() {
        return fileSize;
    }

    public void setFileSize(long fileSize) {
        this.fileSize = fileSize;
    }

    public String getFileHash() {
        return fileHash;
    }

    public void setFileHash(String fileHash) {
        this.fileHash = fileHash;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
