package com.modhub.service;

import com.modhub.dto.ModForm;
import com.modhub.exception.DuplicateFileException;
import com.modhub.exception.FileMoveFailedException;
import com.modhub.exception.RateLimitExceededException;
import com.modhub.model.DeletionRequest;
import com.modhub.model.DeletionStatus;
import com.modhub.model.McVersion;
import com.modhub.model.Mod;
import com.modhub.model.ModLoader;
import com.modhub.model.User;
import com.modhub.repository.DeletionRequestRepository;
import com.modhub.repository.McVersionRepository;
import com.modhub.repository.ModLoaderRepository;
import com.modhub.repository.ModRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * MOD管理の中心となるサービス (設計書 3章)。
 * 設計思想「トランザクションとI/Oの分離」に従い、DB保存は
 * TransactionTemplate による短いトランザクションで行い、重いファイル操作は
 * その外で行う。
 */
@Service
public class ModService {

    private static final Logger log = LoggerFactory.getLogger(ModService.class);

    public static final long MAX_JAR_SIZE = 50L * 1024 * 1024;
    public static final long MAX_THUMBNAIL_SIZE = 5L * 1024 * 1024;

    private final ModRepository modRepository;
    private final McVersionRepository versionRepository;
    private final ModLoaderRepository loaderRepository;
    private final DeletionRequestRepository deletionRequestRepository;
    private final FileStorageService fileStorageService;
    private final RateLimiterService rateLimiterService;
    private final TransactionTemplate txTemplate;

    public ModService(ModRepository modRepository,
                      McVersionRepository versionRepository,
                      ModLoaderRepository loaderRepository,
                      DeletionRequestRepository deletionRequestRepository,
                      FileStorageService fileStorageService,
                      RateLimiterService rateLimiterService,
                      PlatformTransactionManager transactionManager) {
        this.modRepository = modRepository;
        this.versionRepository = versionRepository;
        this.loaderRepository = loaderRepository;
        this.deletionRequestRepository = deletionRequestRepository;
        this.fileStorageService = fileStorageService;
        this.rateLimiterService = rateLimiterService;
        this.txTemplate = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------------
    // 検索・取得
    // ------------------------------------------------------------------

    /**
     * 絞り込み検索と一覧取得 (20件/ページのページネーションは呼び出し側で指定)。
     * 条件は指定されたものだけを Specification に積み増す方式で、
     * 「条件なし = 全件」を自然に表す。キーワードはタイトルへの部分一致で、
     * 大文字小文字を区別しないよう両辺を小文字化して比較する。
     *
     * @param keyword タイトル検索キーワード (null / 空白なら条件なし)
     * @param versionId MinecraftバージョンID (null なら条件なし)
     * @param loaderId ModローダーID (null なら条件なし)
     * @param pageable ページ番号・件数・ソート (呼び出し側が決める)
     * @return 条件に一致する Mod のページ
     */
    public Page<Mod> findMods(String keyword, Long versionId, Long loaderId, Pageable pageable) {
        Specification<Mod> spec = (root, query, cb) -> cb.isNull(root.get("withdrawnAt"));
        if (keyword != null && !keyword.isBlank()) {
            // LIKE のワイルドカード % で前後を囲み部分一致にする。前後の空白は除去する
            String kw = "%" + keyword.trim().toLowerCase() + "%";
            spec = spec.and((root, query, cb) ->
                    cb.like(cb.lower(root.get("title")), kw));
        }
        if (versionId != null) {
            spec = spec.and((root, query, cb) ->
                    cb.equal(root.get("version").get("id"), versionId));
        }
        if (loaderId != null) {
            spec = spec.and((root, query, cb) ->
                    cb.equal(root.get("loader").get("id"), loaderId));
        }
        return modRepository.findAll(spec, pageable);
    }

    public Optional<Mod> findById(Long id) {
        return modRepository.findByIdAndWithdrawnAtIsNull(id);
    }

    public boolean isPublicThumbnail(String name) {
        return modRepository.existsByThumbnailNameAndWithdrawnAtIsNull(name);
    }

    public List<McVersion> findAllVersions() {
        return versionRepository.findAll();
    }

    public List<ModLoader> findAllLoaders() {
        return loaderRepository.findAll();
    }

    public boolean hasPendingDeletionRequest(Mod mod) {
        return deletionRequestRepository.existsByModAndStatus(mod, DeletionStatus.PENDING);
    }

    public Optional<DeletionRequest> findPendingDeletionRequest(Mod mod) {
        return deletionRequestRepository.findByModAndStatus(mod, DeletionStatus.PENDING);
    }

    // ------------------------------------------------------------------
    // 投稿
    // ------------------------------------------------------------------

    /**
     * MODを投稿する。手順は投稿フロー (設計書 4.1) どおり。
     * 1. 検証 (拡張子・サイズ) → 2. レートリミット → 3. ハッシュ重複チェック
     * 4. 一時ディレクトリへ保存 → 5. DB保存 (短いトランザクション)
     * 6. コミット成功後に本番ディレクトリへ移動
     * 移動失敗時は補償処理として Mod レコードを削除し、ログに記録する。
     * DB保存失敗時はトランザクションがロールバックされ、一時ファイルを削除する。
     */
    public Mod createMod(ModForm form, MultipartFile jarFile, MultipartFile thumbnailFile, User owner) throws IOException {
        // 軽い検証を先に行い、不正な投稿でハッシュ計算やファイル保存まで進ませない
        validateJarFile(jarFile);
        if (thumbnailFile != null && !thumbnailFile.isEmpty()) {
            validateThumbnailFile(thumbnailFile);
        }
        // レート制限はファイル処理より前に判定する (制限超過時に無駄なI/Oをしない)。
        // なお tryAcquire は許可した時点で1件として記録されるため、
        // この後に重複チェック等で失敗した投稿も件数に数えられる点に注意。
        if (!rateLimiterService.tryAcquire(owner.getUsername())) {
            throw new RateLimitExceededException("投稿は1時間に10件までです。しばらく待ってから再度お試しください。");
        }

        String fileHash = fileStorageService.computeSha256(jarFile);
        if (modRepository.findByFileHash(fileHash).isPresent()) {
            throw new DuplicateFileException("同じファイルが既に投稿されています。");
        }

        String storedJarName = fileStorageService.generateStoredName(jarFile.getOriginalFilename());
        String storedThumbnailName = null;
        if (thumbnailFile != null && !thumbnailFile.isEmpty()) {
            storedThumbnailName = fileStorageService.generateStoredName(thumbnailFile.getOriginalFilename());
        }

        // 4. 一時ディレクトリへ保存 (トランザクションの外)
        fileStorageService.saveTemp(jarFile, storedJarName, false);
        try {
            if (storedThumbnailName != null) fileStorageService.saveTemp(thumbnailFile, storedThumbnailName, true);
        } catch (IOException | RuntimeException ex) {
            fileStorageService.deleteTemp(storedJarName);
            throw ex;
        }

        // 5. DB保存 (短いトランザクション)
        final Mod toSave = buildMod(form, owner, jarFile, storedJarName, storedThumbnailName, fileHash);
        final String thumbName = storedThumbnailName;
        Mod mod;
        try {
            mod = txTemplate.execute(status -> modRepository.save(toSave));
        } catch (RuntimeException e) {
            fileStorageService.deleteTemp(storedJarName);
            fileStorageService.deleteTemp(thumbName);
            throw e;
        }
        if (mod == null) {
            fileStorageService.deleteTemp(storedJarName);
            fileStorageService.deleteTemp(thumbName);
            throw new IllegalStateException("MODの保存に失敗しました。");
        }

        // 6. コミット成功後に本番ディレクトリへ移動
        // movedJar / movedThumb は「どこまで移動が済んだか」の記録。
        // 途中で失敗したとき、移動済みのものだけを補償処理で消すために使う
        List<String> movedJar = new ArrayList<>();
        List<String> movedThumb = new ArrayList<>();
        try {
            fileStorageService.moveTempToProduction(storedJarName, false);
            movedJar.add(storedJarName);
            if (thumbName != null) {
                fileStorageService.moveTempToProduction(thumbName, true);
                movedThumb.add(thumbName);
            }
        } catch (IOException e) {
            // 補償処理: 移動済みの本番ファイルを削除し、Mod レコードを削除する
            movedJar.forEach(name -> fileStorageService.deleteProduction(name, false));
            movedThumb.forEach(name -> fileStorageService.deleteProduction(name, true));
            fileStorageService.deleteTemp(storedJarName);
            fileStorageService.deleteTemp(thumbName);
            Long modId = mod.getId();
            txTemplate.executeWithoutResult(status -> modRepository.deleteById(modId));
            log.error("投稿のファイル移動に失敗したため、補償処理として Mod レコード (id={}) を削除しました", modId, e);
            throw new FileMoveFailedException("ファイルの保存に失敗しました。しばらく待ってから再度お試しください。", e);
        }
        log.info("MODを投稿しました: id={} title={} user={}", mod.getId(), mod.getTitle(), owner.getUsername());
        return mod;
    }

    // ------------------------------------------------------------------
    // 編集
    // ------------------------------------------------------------------

    /**
     * 自身のMODを編集する (所有権チェック付き)。
     * 新しい .jar / サムネイルが指定された場合は差し替える。
     * ファイル移動に失敗した場合は DB の内容を元に戻し、一時ファイルを削除する。
     */
    public Mod updateMod(Long modId, ModForm form, MultipartFile jarFile, MultipartFile thumbnailFile, User owner) throws IOException {
        Mod mod = modRepository.findByIdAndWithdrawnAtIsNull(modId)
                .orElseThrow(() -> new IllegalArgumentException("指定されたMODが見つかりません。"));
        requireOwner(mod, owner);

        boolean replaceJar = jarFile != null && !jarFile.isEmpty();
        boolean replaceThumbnail = thumbnailFile != null && !thumbnailFile.isEmpty();
        if (!owner.isAdmin() && (replaceJar || replaceThumbnail)) {
            throw new IllegalArgumentException("公開済みファイルの差し替えには新しいアップロード申請が必要です。");
        }
        if ((replaceJar || replaceThumbnail) && !rateLimiterService.tryAcquire(owner.getUsername())) {
            throw new IllegalArgumentException("投稿・差し替えは1時間に10件までです。");
        }
        if (replaceJar) {
            validateJarFile(jarFile);
        }
        if (replaceThumbnail) {
            validateThumbnailFile(thumbnailFile);
        }

        String newHash = null;
        String newJarName = null;
        String newThumbnailName = null;
        if (replaceJar) {
            newHash = fileStorageService.computeSha256(jarFile);
            Optional<Mod> dup = modRepository.findByFileHash(newHash);
            // 重複チェックでは「自分自身」は除外する (同じ .jar での再保存を許すため)。
            // 投稿時 (createMod) と違い、ここは自分以外の Mod と衝突した場合のみ弾く
            if (dup.isPresent() && !dup.get().getId().equals(modId)) {
                throw new DuplicateFileException("同じファイルが既に投稿されています。");
            }
            newJarName = fileStorageService.generateStoredName(jarFile.getOriginalFilename());
            fileStorageService.saveTemp(jarFile, newJarName, false);
        }
        if (replaceThumbnail) {
            newThumbnailName = fileStorageService.generateStoredName(thumbnailFile.getOriginalFilename());
            try {
                fileStorageService.saveTemp(thumbnailFile, newThumbnailName, true);
            } catch (IOException | RuntimeException ex) {
                fileStorageService.deleteTemp(newJarName);
                throw ex;
            }
        }

        // 差し替え前の値を保持 (移動失敗時の復旧用)
        String oldJarName = mod.getStoredFileName();
        String oldThumbnailName = mod.getThumbnailName();
        String oldHash = mod.getFileHash();
        long oldSize = mod.getFileSize();
        String oldFileName = mod.getFileName();

        applyForm(mod, form);
        if (replaceJar) {
            mod.setFileName(jarFile.getOriginalFilename());
            mod.setStoredFileName(newJarName);
            mod.setFileSize(jarFile.getSize());
            mod.setFileHash(newHash);
        }
        if (replaceThumbnail) {
            mod.setThumbnailName(newThumbnailName);
        }
        final String finalNewJarName = newJarName;
        final String finalNewThumbnailName = newThumbnailName;
        final Mod toUpdate = mod;
        try {
            mod = txTemplate.execute(status -> modRepository.save(toUpdate));
        } catch (RuntimeException e) {
            fileStorageService.deleteTemp(finalNewJarName);
            fileStorageService.deleteTemp(finalNewThumbnailName);
            throw e;
        }

        try {
            if (replaceJar) {
                fileStorageService.moveTempToProduction(finalNewJarName, false);
            }
            if (replaceThumbnail) {
                fileStorageService.moveTempToProduction(finalNewThumbnailName, true);
            }
        } catch (IOException e) {
            // 補償処理: DB を元の内容に戻し、移動済みファイルを削除する
            Long id = mod.getId();
            txTemplate.executeWithoutResult(status -> {
                Mod saved = modRepository.findById(id).orElseThrow();
                saved.setFileName(oldFileName);
                saved.setStoredFileName(oldJarName);
                saved.setThumbnailName(oldThumbnailName);
                saved.setFileSize(oldSize);
                saved.setFileHash(oldHash);
                modRepository.save(saved);
            });
            if (replaceJar) {
                fileStorageService.deleteProduction(finalNewJarName, false);
            }
            if (replaceThumbnail) {
                fileStorageService.deleteProduction(finalNewThumbnailName, true);
            }
            fileStorageService.deleteTemp(finalNewJarName);
            fileStorageService.deleteTemp(finalNewThumbnailName);
            log.error("MOD編集のファイル移動に失敗したため、DBを元の内容に戻しました: id={}", id, e);
            throw new FileMoveFailedException("ファイルの保存に失敗しました。しばらく待ってから再度お試しください。", e);
        }

        // 旧ファイルの削除は、新ファイルの移動が全て成功した後にだけ行う。
        // 先に消すと、移動失敗時に DB が指す旧ファイルまで失われてしまう
        if (replaceJar) {
            fileStorageService.deleteProduction(oldJarName, false);
        }
        if (replaceThumbnail) {
            fileStorageService.deleteProduction(oldThumbnailName, true);
        }
        log.info("MODを編集しました: id={} title={} user={}", mod.getId(), mod.getTitle(), owner.getUsername());
        return mod;
    }

    // ------------------------------------------------------------------
    // 削除申請
    // ------------------------------------------------------------------

    /** 削除申請を作成する (status = PENDING)。本人のMODのみ申請できる。 */
    public DeletionRequest requestDeletion(Long modId, String reason, User user) {
        Mod mod = modRepository.findByIdAndWithdrawnAtIsNull(modId)
                .orElseThrow(() -> new IllegalArgumentException("指定されたMODが見つかりません。"));
        requireOwner(mod, user);
        if (deletionRequestRepository.existsByModAndStatus(mod, DeletionStatus.PENDING)) {
            throw new IllegalStateException("このMODは既に削除申請中です。");
        }
        DeletionRequest request = new DeletionRequest(mod, user, reason);
        return deletionRequestRepository.save(request);
    }

    /** 補償処理用: Mod レコードを削除する。 */
    public void deleteModRecord(Long modId) {
        txTemplate.executeWithoutResult(status -> modRepository.deleteById(modId));
    }

    /**
     * 所有権チェック。自分のMODでなければ例外を送出する。
     * 比較はオブジェクトの同一性ではなくユーザーIDで行う
     * (取得経路が異なる User インスタンスでも同一ユーザーと判定するため)。
     * 編集・削除申請など破壊的操作の入口で必ず呼ぶこと。
     *
     * @throws SecurityException 所有者でない場合、または所有者情報が欠けている場合
     */
    public void requireOwner(Mod mod, User user) {
        if (mod.isWithdrawn() || mod.getUser() == null || user == null || !mod.getUser().getId().equals(user.getId())) {
            throw new SecurityException("自分のMODのみ操作できます。");
        }
    }

    // ------------------------------------------------------------------
    // 検証・組立
    // ------------------------------------------------------------------

    // アップロード申請 (UploadRequestService) でも同じ検証ルールを共有するため、
    // この2メソッドは private ではなくパッケージプライベートにしている
    void validateJarFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("MODファイル (.jar) を選択してください。");
        }
        if (!".jar".equals(FileStorageService.extensionOf(file.getOriginalFilename()))) {
            throw new IllegalArgumentException("MODファイルは .jar 形式のみアップロードできます。");
        }
        if (file.getSize() > MAX_JAR_SIZE) {
            throw new IllegalArgumentException(".jar ファイルは最大50MBまでです。");
        }
    }

    void validateThumbnailFile(MultipartFile file) {
        String ext = FileStorageService.extensionOf(file.getOriginalFilename());
        if (!".png".equals(ext) && !".jpg".equals(ext) && !".jpeg".equals(ext)) {
            throw new IllegalArgumentException("サムネイルは .png / .jpg 形式のみアップロードできます。");
        }
        if (file.getSize() > MAX_THUMBNAIL_SIZE) {
            throw new IllegalArgumentException("サムネイルは最大5MBまでです。");
        }
    }

    private Mod buildMod(ModForm form, User owner, MultipartFile jarFile,
                        String storedJarName, String storedThumbnailName, String fileHash) {
        Mod mod = new Mod();
        applyForm(mod, form);
        mod.setUser(owner);
        mod.setFileName(jarFile.getOriginalFilename());
        mod.setStoredFileName(storedJarName);
        mod.setThumbnailName(storedThumbnailName);
        mod.setFileSize(jarFile.getSize());
        mod.setFileHash(fileHash);
        return mod;
    }

    /**
     * フォームの入力値を Mod エンティティへ反映する (投稿・編集の共通処理)。
     * バージョン / ローダーは ID から実エンティティを引き直して紐付ける。
     * ID が null の場合は紐付けを解除する (「未選択」を表す)。
     */
    private void applyForm(Mod mod, ModForm form) {
        mod.setTitle(form.getTitle());
        mod.setDescription(form.getDescription());
        if (form.getVersionId() != null) {
            McVersion version = versionRepository.findById(form.getVersionId())
                    .orElseThrow(() -> new IllegalArgumentException("指定されたマイクラのバージョンが見つかりません。"));
            mod.setVersion(version);
        } else {
            mod.setVersion(null);
        }
        if (form.getLoaderId() != null) {
            ModLoader loader = loaderRepository.findById(form.getLoaderId())
                    .orElseThrow(() -> new IllegalArgumentException("指定されたローダーが見つかりません。"));
            mod.setLoader(loader);
        } else {
            mod.setLoader(null);
        }
    }
}
