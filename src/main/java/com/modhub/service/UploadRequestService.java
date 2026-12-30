package com.modhub.service;

import com.modhub.dto.ModForm;
import com.modhub.exception.DuplicateFileException;
import com.modhub.exception.FileMoveFailedException;
import com.modhub.exception.RateLimitExceededException;
import com.modhub.model.McVersion;
import com.modhub.model.Mod;
import com.modhub.model.ModLoader;
import com.modhub.model.UploadRequest;
import com.modhub.model.UploadStatus;
import com.modhub.model.User;
import com.modhub.repository.McVersionRepository;
import com.modhub.repository.ModLoaderRepository;
import com.modhub.repository.ModRepository;
import com.modhub.repository.UploadRequestRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Mod アップロード申請のサービス。
 *
 * <p>一般ユーザーの投稿は「申請 → 管理者の審査 → 承認で公開」という流れにし、
 * 申請中のファイルは審査待ち領域（隔離領域）に置いて公開しない。
 * 管理者自身の投稿はこのサービスを経由せず、従来通り {@link ModService#createMod}
 * で即時公開される。</p>
 *
 * <p>DB保存とファイル操作の分離方針は {@link ModService} と同じで、
 * DB保存は {@link TransactionTemplate} による短いトランザクション、
 * ファイルの保存・移動・削除はその外で行う。</p>
 */
@Service
public class UploadRequestService {

    private static final Logger log = LoggerFactory.getLogger(UploadRequestService.class);

    private final UploadRequestRepository uploadRequestRepository;
    private final ModRepository modRepository;
    private final McVersionRepository versionRepository;
    private final ModLoaderRepository loaderRepository;
    private final FileStorageService fileStorageService;
    private final RateLimiterService rateLimiterService;
    private final ModService modService;
    private final TransactionTemplate txTemplate;

    public UploadRequestService(UploadRequestRepository uploadRequestRepository,
                                ModRepository modRepository,
                                McVersionRepository versionRepository,
                                ModLoaderRepository loaderRepository,
                                FileStorageService fileStorageService,
                                RateLimiterService rateLimiterService,
                                ModService modService,
                                PlatformTransactionManager transactionManager) {
        this.uploadRequestRepository = uploadRequestRepository;
        this.modRepository = modRepository;
        this.versionRepository = versionRepository;
        this.loaderRepository = loaderRepository;
        this.fileStorageService = fileStorageService;
        this.rateLimiterService = rateLimiterService;
        this.modService = modService;
        this.txTemplate = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------------
    // 申請 (一般ユーザー)
    // ------------------------------------------------------------------

    /**
     * アップロード申請を提出する。
     * 手順は通常投稿 ({@link ModService#createMod}) と同じ順序を踏むが、
     * 保存先が本番ではなく審査待ち領域であり、Mod レコードは作らない点が違う。
     * 1. 検証 (拡張子・サイズ) → 2. レートリミット → 3. ハッシュ重複チェック
     *    (公開済み Mod と、審査中の他申請の両方を対象にする)
     * 4. 審査待ち領域へ保存 → 5. 申請レコードを DB 保存
     * DB保存に失敗した場合は審査待ちファイルを削除して巻き戻す。
     */
    public UploadRequest submitRequest(ModForm form, MultipartFile jarFile, MultipartFile thumbnailFile,
                                       User applicant) throws IOException {
        // 検証ルールは通常投稿と共通 (ModService 側の検証を再利用する)
        modService.validateJarFile(jarFile);
        boolean hasThumbnail = thumbnailFile != null && !thumbnailFile.isEmpty();
        if (hasThumbnail) {
            modService.validateThumbnailFile(thumbnailFile);
        }
        // 申請の連投も投稿レート制限の対象にする (制限超過時に無駄なI/Oをしない)
        if (!rateLimiterService.tryAcquire(applicant.getUsername())) {
            throw new RateLimitExceededException("申請は1時間に10件までです。しばらく待ってから再度お試しください。");
        }

        String fileHash = fileStorageService.computeSha256(jarFile);
        if (modRepository.findByFileHash(fileHash).isPresent()) {
            throw new DuplicateFileException("同じファイルが既に投稿されています。");
        }
        if (uploadRequestRepository.existsByFileHashAndStatus(fileHash, UploadStatus.PENDING)) {
            throw new DuplicateFileException("同じファイルが現在審査中です。審査結果をお待ちください。");
        }

        // バージョン / ローダーは ID から実エンティティを引き直して紐付ける (ModService.applyForm と同じ流儀)
        McVersion version = null;
        if (form.getVersionId() != null) {
            version = versionRepository.findById(form.getVersionId())
                    .orElseThrow(() -> new IllegalArgumentException("指定されたマイクラのバージョンが見つかりません。"));
        }
        ModLoader loader = null;
        if (form.getLoaderId() != null) {
            loader = loaderRepository.findById(form.getLoaderId())
                    .orElseThrow(() -> new IllegalArgumentException("指定されたローダーが見つかりません。"));
        }

        String storedJarName = fileStorageService.generateStoredName(jarFile.getOriginalFilename());
        String storedThumbnailName = hasThumbnail
                ? fileStorageService.generateStoredName(thumbnailFile.getOriginalFilename())
                : null;

        // 審査待ち領域へ保存 (トランザクションの外)。サムネイル保存で失敗したら jar 側も消す
        fileStorageService.savePending(jarFile, storedJarName);
        try {
            if (storedThumbnailName != null) {
                fileStorageService.savePending(thumbnailFile, storedThumbnailName);
            }
        } catch (IOException | RuntimeException e) {
            fileStorageService.deletePending(storedJarName);
            throw e;
        }

        final UploadRequest newRequest = new UploadRequest(applicant, form.getTitle(), form.getDescription(),
                version, loader, jarFile.getOriginalFilename(), storedJarName, storedThumbnailName,
                jarFile.getSize(), fileHash);
        UploadRequest request;
        try {
            request = txTemplate.execute(status -> uploadRequestRepository.save(newRequest));
        } catch (RuntimeException e) {
            fileStorageService.deletePending(storedJarName);
            fileStorageService.deletePending(storedThumbnailName);
            throw e;
        }
        if (request == null) {
            fileStorageService.deletePending(storedJarName);
            fileStorageService.deletePending(storedThumbnailName);
            throw new IllegalStateException("アップロード申請の保存に失敗しました。");
        }
        log.info("アップロード申請を受け付けました: requestId={} title={} user={}",
                request.getId(), request.getTitle(), applicant.getUsername());
        return request;
    }

    /** 申請者本人の申請履歴を取得する (新しい順)。 */
    public List<UploadRequest> findMyRequests(User user) {
        return uploadRequestRepository.findByUserOrderByRequestedAtDesc(user);
    }

    // ------------------------------------------------------------------
    // 審査 (管理者)
    // ------------------------------------------------------------------

    public Optional<UploadRequest> findById(Long id) {
        return uploadRequestRepository.findById(id);
    }

    /** 審査待ちの申請を一覧で取得する (申請日時の古い順 = 先入れ先出し)。 */
    public List<UploadRequest> findPendingRequests() {
        return uploadRequestRepository.findByStatusOrderByRequestedAtAsc(UploadStatus.PENDING);
    }

    /** 処理済みを含む全申請を取得する (新しい順)。 */
    public List<UploadRequest> findAllRequests() {
        return uploadRequestRepository.findAllByOrderByRequestedAtDesc();
    }

    public java.util.Set<Long> publicModIds(java.util.List<UploadRequest> requests) {
        var ids = requests.stream().map(UploadRequest::getPublishedModId).filter(java.util.Objects::nonNull).toList();
        return modRepository.findAllById(ids).stream().filter(m -> !m.isWithdrawn()).map(Mod::getId).collect(java.util.stream.Collectors.toSet());
    }

    /** 未審査 (PENDING) の件数を取得する (ナビゲーションのバッジ表示用)。 */
    public long countPending() {
        return uploadRequestRepository.countByStatus(UploadStatus.PENDING);
    }

    /**
     * 申請を承認し、通常の Mod として公開する。
     * 1. 公開済み Mod とのハッシュ重複を再チェックする
     *    (申請後に管理者が同じファイルを直接投稿している可能性があるため)
     * 2. 申請内容から Mod レコードを作成する (短いトランザクション)
     * 3. 審査待ちファイルを本番へ移動する
     * 4. 申請の状態を APPROVED に更新し、公開先 Mod の ID を記録する
     * 手順3で失敗した場合は補償処理として Mod レコードと移動済みファイルを削除し、
     * 申請は PENDING のまま残す (管理者が再試行できるようにするため)。
     *
     * @param requestId 承認対象の申請ID
     * @return 公開された Mod
     */
    public synchronized Mod approve(Long requestId) {
        UploadRequest request = uploadRequestRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("指定されたアップロード申請が見つかりません。"));
        if (request.getStatus() != UploadStatus.PENDING) {
            throw new IllegalStateException("この申請は既に処理済みです。");
        }
        if (modRepository.findByFileHash(request.getFileHash()).isPresent()) {
            throw new IllegalStateException("同じファイルが既に公開されています。この申請は却下してください。");
        }

        try {
            fileStorageService.validateStoredFile(fileStorageService.pendingPath(request.getStoredFileName()));
            if (request.getThumbnailName() != null) {
                fileStorageService.validateStoredFile(fileStorageService.pendingPath(request.getThumbnailName()));
            }
        } catch (IOException ex) {
            throw new IllegalStateException("審査待ちファイルを検査できません。", ex);
        }

        // 申請のスナップショットから Mod を組み立てる。投稿者は申請者になる
        Mod mod = new Mod();
        mod.setUser(request.getUser());
        mod.setTitle(request.getTitle());
        mod.setDescription(request.getDescription());
        mod.setVersion(request.getVersion());
        mod.setLoader(request.getLoader());
        mod.setFileName(request.getFileName());
        mod.setStoredFileName(request.getStoredFileName());
        mod.setThumbnailName(request.getThumbnailName());
        mod.setFileSize(request.getFileSize());
        mod.setFileHash(request.getFileHash());
        final Mod toSave = mod;
        try {
            mod = txTemplate.execute(status -> modRepository.save(toSave));
        } catch (RuntimeException e) {
            // DB保存に失敗した場合はファイルに触れず、申請も PENDING のままにする
            throw e;
        }
        if (mod == null) {
            throw new IllegalStateException("MODの保存に失敗しました。");
        }

        String jarName = request.getStoredFileName();
        String thumbName = request.getThumbnailName();
        boolean jarMoved = false;
        try {
            fileStorageService.movePendingToProduction(jarName, false);
            jarMoved = true;
            if (thumbName != null) {
                fileStorageService.movePendingToProduction(thumbName, true);
            }
        } catch (IOException e) {
            // 補償処理: 移動済みの本番ファイルを消し、Mod レコードも削除する。
            // 移動できなかったファイルは審査待ち領域に残っているため、申請は PENDING のままで再試行できる
            if (jarMoved) {
                try {
                    java.nio.file.Files.move(fileStorageService.productionPath(jarName, false),
                            fileStorageService.pendingPath(jarName));
                } catch (IOException restoreFailure) {
                    log.error("承認失敗後に審査待ち領域へ戻せませんでした: requestId={}", requestId, restoreFailure);
                }
            }
            Long modId = mod.getId();
            txTemplate.executeWithoutResult(status -> modRepository.deleteById(modId));
            log.error("承認時のファイル移動に失敗したため、補償処理として Mod レコード (id={}) を削除しました", modId, e);
            throw new FileMoveFailedException("ファイルの保存に失敗しました。しばらく待ってから再度お試しください。", e);
        }

        final Long publishedModId = mod.getId();
        txTemplate.executeWithoutResult(status -> {
            UploadRequest saved = uploadRequestRepository.findById(requestId).orElseThrow();
            saved.setStatus(UploadStatus.APPROVED);
            saved.setDecidedAt(LocalDateTime.now());
            saved.setPublishedModId(publishedModId);
            uploadRequestRepository.save(saved);
        });
        log.info("アップロード申請を承認しました: requestId={} modId={} title={}",
                requestId, publishedModId, request.getTitle());
        return mod;
    }

    /**
     * 申請を却下する。状態を REJECTED に更新し、提出ファイルを審査待ち領域から削除する。
     * ファイル削除はトランザクションのコミット後に行う (ロールバック時に
     * 「申請は審査中に戻ったのにファイルだけ消えた」状態にしないため)。
     * 削除に失敗したファイルは夜間バッチが回収する。
     *
     * @param requestId 却下対象の申請ID
     * @param reason 却下理由 (任意。申請者の履歴画面に表示される)
     */
    public synchronized void reject(Long requestId, String reason) {
        UploadRequest request = uploadRequestRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("指定されたアップロード申請が見つかりません。"));
        if (request.getStatus() != UploadStatus.PENDING) {
            throw new IllegalStateException("この申請は既に処理済みです。");
        }
        String jarName = request.getStoredFileName();
        String thumbName = request.getThumbnailName();
        txTemplate.executeWithoutResult(status -> {
            UploadRequest saved = uploadRequestRepository.findById(requestId).orElseThrow();
            saved.setStatus(UploadStatus.REJECTED);
            saved.setDecidedAt(LocalDateTime.now());
            saved.setRejectReason(reason != null && !reason.isBlank() ? reason.trim() : null);
            uploadRequestRepository.save(saved);
        });
        fileStorageService.deletePending(jarName);
        fileStorageService.deletePending(thumbName);
        log.info("アップロード申請を却下しました: requestId={} title={}", requestId, request.getTitle());
    }
}
