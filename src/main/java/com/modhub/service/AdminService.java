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
 *
 * <p>一般ユーザーには開放しない操作をここに集約する:</p>
 * <ul>
 *   <li>MOD削除申請の一覧取得・承認・却下</li>
 *   <li>マスタデータ (Minecraftバージョン / Modローダー) の追加</li>
 * </ul>
 * <p>特に削除承認は「DBの削除」と「実ファイルの削除」を伴うため、
 * トランザクションのコミット成否とファイル削除のタイミングを
 * 厳密に切り分けている (詳細は {@link #approveDeletion(Long)} を参照)。</p>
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

    /**
     * 承認待ちの削除申請を一覧で取得する。
     * 管理画面の処理待ちキューとして使うため、申請日時が古い順 (先入れ先出し) に並べる。
     *
     * @return ステータスが PENDING の削除申請 (申請日時の昇順)
     */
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
        // Mod の削除に伴い、ON DELETE CASCADE で削除申請も一緒に削除される。
        // なおファイル名・Mod ID は削除前にローカル変数へ退避済み:
        // 削除後はエンティティ経由で安全に辿れなくなるため、コミット後の
        // ファイル削除では退避した値だけを使う。
        modRepository.delete(mod);
        // flush で削除SQLをこの場で発行し、CASCADE の成否をトランザクション内に確定させる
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
     * 承認と違い実ファイルには一切触れないため、コミット後の後処理は不要。
     * 却下済みの申請を履歴として残すことで、同じ Mod への再申請時に
     * 過去の判断を参照できる。
     *
     * @param requestId 却下対象の削除申請ID
     * @throws IllegalArgumentException 申請が存在しない場合
     * @throws IllegalStateException 申請が既に処理済み (PENDING でない) の場合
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

    /**
     * マイクラのバージョンを追加する。
     * 前後の空白を取り除いたうえで、空文字と重複登録を弾く
     * ({@link #addLoader(String)} と共通のマスタ追加ルール)。
     *
     * @param name 追加するバージョン名 (例: "1.20.1")
     * @return 保存されたバージョン
     * @throws IllegalArgumentException 空文字、または同名が登録済みの場合
     */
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

    /**
     * ローダーを追加する。検証ルールは {@link #addVersion(String)} と同じ
     * (前後空白の除去、空文字・重複の禁止)。
     *
     * @param name 追加するローダー名 (例: "Forge", "Fabric")
     * @return 保存されたローダー
     * @throws IllegalArgumentException 空文字、または同名が登録済みの場合
     */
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
