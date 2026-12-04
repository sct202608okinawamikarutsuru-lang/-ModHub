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

import java.time.LocalDateTime;

/**
 * 一般ユーザーによる Mod のアップロード申請を表すエンティティ。
 *
 * <p>一般ユーザーは Mod を直接公開できず、まずこの申請レコードと共に
 * ファイルを審査待ち領域（隔離領域）へ提出する。管理者が承認すると
 * 申請内容から {@link Mod} が作成されて公開され、却下すると提出ファイルは
 * 削除される。管理者自身の投稿はこの申請を経由しない。</p>
 *
 * <p>申請時点の入力値（タイトル等）は Mod 側ではなくこのレコードに
 * スナップショットとして保持する。公開前の Mod レコードを作らないことで、
 * 「未承認の Mod が一覧や検索に出てしまう」事故を構造的に防ぐためである。</p>
 */
@Entity
@Table(name = "upload_requests")
public class UploadRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 申請者。 */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** 申請された Mod のタイトル（申請時点のスナップショット）。 */
    @Column(nullable = false, length = 200)
    private String title;

    /** 申請された Mod の説明文（任意、長文可）。 */
    @Column(columnDefinition = "TEXT")
    private String description;

    /** 申請された対応 Minecraft バージョン（未設定の場合あり）。 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "version_id")
    private McVersion version;

    /** 申請された対応ローダー（未設定の場合あり）。 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "loader_id")
    private ModLoader loader;

    /** アップロード時にユーザーが付けていた元のファイル名（表示用）。 */
    @Column(name = "file_name", length = 255)
    private String fileName;

    /**
     * 審査待ち領域での保存ファイル名。
     * 承認時にそのまま本番へ移動し、Mod 側の保存名としても引き継ぐため一意。
     */
    @Column(name = "stored_file_name", nullable = false, unique = true, length = 255)
    private String storedFileName;

    /** サムネイル画像の保存ファイル名（未設定の場合は {@code null}）。 */
    @Column(name = "thumbnail_name", length = 255)
    private String thumbnailName;

    /** 提出されたファイルのサイズ（バイト）。 */
    @Column(name = "file_size", nullable = false)
    private long fileSize;

    /**
     * 提出された .jar の SHA-256 ハッシュ (16進数64文字)。
     * 公開済み Mod や審査中の他申請との重複チェックに使う（{@link Mod#getFileHash()} と同じ目的）。
     */
    @Column(name = "file_hash", length = 64)
    private String fileHash;

    /** 審査状態。作成時は {@link UploadStatus#PENDING}、文字列として保存する。 */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UploadStatus status = UploadStatus.PENDING;

    /** 却下理由（任意）。却下時に管理者が記入した場合のみ入る。 */
    @Column(name = "reject_reason", columnDefinition = "TEXT")
    private String rejectReason;

    /**
     * 承認によって公開された Mod の ID。未承認の間は {@code null}。
     * 外部キーではなく単なる ID 保持にしているのは、公開後にその Mod が
     * 削除されても申請履歴側の表示が壊れないようにするため。
     */
    @Column(name = "published_mod_id")
    private Long publishedModId;

    /** 申請日時（作成時に自動設定され、更新しない）。 */
    @CreationTimestamp
    @Column(name = "requested_at", nullable = false, updatable = false)
    private LocalDateTime requestedAt;

    /** 管理者が承認／却下を判断した日時。未判断の間は {@code null}。 */
    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    protected UploadRequest() {
    }

    public UploadRequest(User user, String title, String description,
                         McVersion version, ModLoader loader,
                         String fileName, String storedFileName, String thumbnailName,
                         long fileSize, String fileHash) {
        this.user = user;
        this.title = title;
        this.description = description;
        this.version = version;
        this.loader = loader;
        this.fileName = fileName;
        this.storedFileName = storedFileName;
        this.thumbnailName = thumbnailName;
        this.fileSize = fileSize;
        this.fileHash = fileHash;
        this.status = UploadStatus.PENDING;
    }

    public Long getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public McVersion getVersion() {
        return version;
    }

    public ModLoader getLoader() {
        return loader;
    }

    public String getFileName() {
        return fileName;
    }

    public String getStoredFileName() {
        return storedFileName;
    }

    public String getThumbnailName() {
        return thumbnailName;
    }

    public long getFileSize() {
        return fileSize;
    }

    public String getFileHash() {
        return fileHash;
    }

    public UploadStatus getStatus() {
        return status;
    }

    public void setStatus(UploadStatus status) {
        this.status = status;
    }

    public String getRejectReason() {
        return rejectReason;
    }

    public void setRejectReason(String rejectReason) {
        this.rejectReason = rejectReason;
    }

    public Long getPublishedModId() {
        return publishedModId;
    }

    public void setPublishedModId(Long publishedModId) {
        this.publishedModId = publishedModId;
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
