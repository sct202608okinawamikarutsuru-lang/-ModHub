package com.modhub.service;

import com.modhub.model.DeletionRequest;
import com.modhub.model.DeletionStatus;
import com.modhub.model.McVersion;
import com.modhub.model.Mod;
import com.modhub.model.ModLoader;
import com.modhub.repository.DeletionRequestRepository;
import com.modhub.repository.McVersionRepository;
import com.modhub.repository.ModLoaderRepository;
import com.modhub.repository.ModRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理者機能のサービス (設計書 3章)。
 */
@Service
public class AdminService {

    private static final Logger log = LoggerFactory.getLogger(AdminService.class);

    private final DeletionRequestRepository deletionRequestRepository;
    private final ModRepository modRepository;
    private final McVersionRepository versionRepository;
    private final ModLoaderRepository loaderRepository;
    private final FileStorageService fileStorageService;

    public AdminService(DeletionRequestRepository deletionRequestRepository,
                        ModRepository modRepository,
                        McVersionRepository versionRepository,
                        ModLoaderRepository loaderRepository,
                        FileStorageService fileStorageService) {
        this.deletionRequestRepository = deletionRequestRepository;
        this.modRepository = modRepository;
        this.versionRepository = versionRepository;
        this.loaderRepository = loaderRepository;
        this.fileStorageService = fileStorageService;
    }

    /** 承認待ちの削除申請を一覧で取得する。 */
    public List<DeletionRequest> findPendingRequests() {
        return deletionRequestRepository.findByStatusOrderByRequestedAtAsc(DeletionStatus.PENDING);
    }

    /** 却下済みを含む全ての削除申請を取得する。 */
    public List<DeletionRequest> findAllRequests() {
        return deletionRequestRepository.findAll();
    }

    /**
     * 削除申請を承認する (設計書 4.2)。
     * 1. 申請の status を APPROVED に更新する
     * 2. Mod とその削除申請を一緒に削除する (ON DELETE CASCADE)
     * 3. コミット成功後に .jar とサムネイルの実ファイルを削除する
     *    (失敗時はログを残し、夜間バッチで回収する)
     */
    @Transactional
    public void approveDeletion(Long requestId) {
        DeletionRequest request = deletionRequestRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("指定された削除申請が見つかりません。"));
        if (request.getStatus() != DeletionStatus.PENDING) {
            throw new IllegalStateException("この削除申請は既に処理済みです。");
        }
        Mod mod = request.getMod();
        String storedJarName = mod.getStoredFileName();
        String storedThumbnailName = mod.getThumbnailName();
        Long modId = mod.getId();

        request.setStatus(DeletionStatus.APPROVED);
        request.setDecidedAt(LocalDateTime.now());
        deletionRequestRepository.save(request);
        // Mod の削除に伴い、ON DELETE CASCADE で削除申請も一緒に削除される
        modRepository.delete(mod);
        modRepository.flush();
        log.info("削除申請を承認しました: requestId={} modId={} title={}", requestId, modId, mod.getTitle());

        // コミット成功後に実ファイルを削除する (設計書 4.2)。
        // トランザクションがロールバックした場合はファイル削除を行わない。
        // 削除に失敗したファイルは夜間バッチで回収する。
        Runnable deleteFiles = () -> {
            fileStorageService.deleteProduction(storedJarName, false);
            fileStorageService.deleteProduction(storedThumbnailName, true);
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deleteFiles.run();
                }
            });
        } else {
            deleteFiles.run();
        }
    }

    /**
     * 削除申請を却下する。status を REJECTED に更新する。Mod は変更しない。
     */
    @Transactional
    public void rejectDeletion(Long requestId) {
        DeletionRequest request = deletionRequestRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("指定された削除申請が見つかりません。"));
        if (request.getStatus() != DeletionStatus.PENDING) {
            throw new IllegalStateException("この削除申請は既に処理済みです。");
        }
        request.setStatus(DeletionStatus.REJECTED);
        request.setDecidedAt(LocalDateTime.now());
        deletionRequestRepository.save(request);
        log.info("削除申請を却下しました: requestId={} modId={}", requestId, request.getMod().getId());
    }

    /** マイクラのバージョンを追加する。 */
    public McVersion addVersion(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("バージョン名を入力してください。");
        }
        if (versionRepository.existsByName(trimmed)) {
            throw new IllegalArgumentException("そのバージョンは既に登録されています。");
        }
        return versionRepository.save(new McVersion(trimmed));
    }

    /** ローダーを追加する。 */
    public ModLoader addLoader(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("ローダー名を入力してください。");
        }
        if (loaderRepository.existsByName(trimmed)) {
            throw new IllegalArgumentException("そのローダーは既に登録されています。");
        }
        return loaderRepository.save(new ModLoader(trimmed));
    }
}
