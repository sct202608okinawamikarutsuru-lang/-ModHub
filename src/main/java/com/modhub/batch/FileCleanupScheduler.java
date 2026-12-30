package com.modhub.batch;

import com.modhub.model.Mod;
import com.modhub.model.UploadRequest;
import com.modhub.repository.ModRepository;
import com.modhub.repository.UploadRequestRepository;
import com.modhub.service.FileStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 夜間バッチ処理 (設計書 3章)。
 * 毎日深夜に次の2つのクリーンアップを行う。
 * 1. cleanupOrphanFiles: DBに存在しない実ファイル (孤児ファイル) を削除する
 * 2. cleanupOrphanModRecords: 実ファイルのない Mod を非公開にする
 *
 * <p>アップロード処理の失敗や手作業でのファイル操作などで、DBと実ファイルの
 * 対応がずれた状態（どちらか一方だけが残る状態）を放置すると、ディスク圧迫や
 * ダウンロード時のエラーにつながるため、利用の少ない深夜帯にまとめて整合させる。</p>
 *
 * <p>どちらの処理も「片方にしか存在しないもの」を削除する破壊的な処理なので、
 * 対象を誤らないよう、削除前に必ずもう一方の存在確認を行っている。</p>
 */
@Component
public class FileCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(FileCleanupScheduler.class);

    private final ModRepository modRepository;
    private final UploadRequestRepository uploadRequestRepository;
    private final FileStorageService fileStorageService;

    @org.springframework.beans.factory.annotation.Value("${app.cleanup.destructive:true}")
    private boolean destructive;

    /**
     * コンストラクタインジェクションで依存を受け取る。
     * フィールドを final にすることで、生成後に差し替えられないことを保証する。
     */
    public FileCleanupScheduler(ModRepository modRepository,
                                UploadRequestRepository uploadRequestRepository,
                                FileStorageService fileStorageService) {
        this.modRepository = modRepository;
        this.uploadRequestRepository = uploadRequestRepository;
        this.fileStorageService = fileStorageService;
    }

    /**
     * 毎日深夜 2時に実行する夜間バッチの入口。
     *
     * <p>cron 式 "0 0 2 * * *" は「毎日 2時0分0秒」の意味。深夜帯を選んでいるのは、
     * アップロードやダウンロードと競合して処理中のファイルを誤って消すリスクを
     * 下げるため。ファイル側の掃除を先に行い、次にレコード側の掃除を行う。</p>
     */
    @Scheduled(cron = "0 0 2 * * *")
    public void nightlyCleanup() {
        if (!destructive) {
            log.info("本番の自動削除を停止しています。保守時に整合性を確認してください。");
            return;
        }
        log.info("夜間クリーンアップを開始します");
        cleanupOrphanFiles();
        cleanupOrphanModRecords();
        log.info("夜間クリーンアップを終了しました");
    }

    /**
     * DBに存在しない実ファイル (孤児ファイル) を削除する。
     *
     * <p>まず全 Mod レコードから「存在してよいファイル名」の集合を作り、
     * 各ディレクトリでその集合に含まれないファイルを孤児として削除する。
     * DB に対しては読み取りしかしないため readOnly トランザクションにしている。</p>
     */
    @Transactional(readOnly = true)
    public void cleanupOrphanFiles() {
        Set<String> knownJarNames = new HashSet<>();
        Set<String> knownThumbnailNames = new HashSet<>();
        for (Mod mod : modRepository.findAll()) {
            knownJarNames.add(mod.getStoredFileName());
            // サムネイルは任意項目なので、未設定 (null) の場合は集合に加えない
            if (mod.getThumbnailName() != null) {
                knownThumbnailNames.add(mod.getThumbnailName());
            }
        }
        deleteUnknownFiles(fileStorageService.getModsDir(), knownJarNames, "jar");
        deleteUnknownFiles(fileStorageService.getThumbnailsDir(), knownThumbnailNames, "サムネイル");
        // 審査待ちディレクトリは、申請レコードが参照しているファイルだけを残す
        // (却下時の削除漏れや、申請レコードが手作業で消えた場合の孤児を回収する)
        Set<String> knownPendingNames = new HashSet<>();
        for (UploadRequest request : uploadRequestRepository.findAll()) {
            knownPendingNames.add(request.getStoredFileName());
            if (request.getThumbnailName() != null) {
                knownPendingNames.add(request.getThumbnailName());
            }
        }
        deleteUnknownFiles(fileStorageService.getPendingDir(), knownPendingNames, "審査待ちファイル");
        // 一時ディレクトリは「残っていてよいファイル」が無いため、空集合を渡して全件を削除対象にする
        // (アップロード途中で放置された一時ファイルの掃除を兼ねる)
        deleteUnknownFiles(fileStorageService.getTmpDir(), Set.of(), "一時ファイル");
    }

    /**
     * 実ファイル (.jar・サムネイル) のない Mod をログ付きで非公開にする。
     *
     * <p>cleanupOrphanFiles とは逆方向の整合性チェック。本体 jar が無い場合はもちろん、
     * サムネイルだけ欠けている場合も表示が壊れるため非公開対象に含める。
     * レコードの公開状態を更新する処理なので、通常の (書き込み可能な) トランザクションにする。</p>
     */
    @Transactional
    public void cleanupOrphanModRecords() {
        List<Mod> mods = modRepository.findAll();
        for (Mod mod : mods) {
            if (mod.isWithdrawn()) continue;
            Path jarPath = fileStorageService.productionPath(mod.getStoredFileName(), false);
            boolean jarMissing = !Files.exists(jarPath);
            // サムネイル未設定の Mod は「欠損」ではないので、設定されている場合だけ存在を確認する
            boolean thumbnailMissing = mod.getThumbnailName() != null
                    && !Files.exists(fileStorageService.productionPath(mod.getThumbnailName(), true));
            if (jarMissing || thumbnailMissing) {
                log.warn("実ファイルのない Mod を非公開にします: id={} title={} jar欠損={} サムネイル欠損={}",
                        mod.getId(), mod.getTitle(), jarMissing, thumbnailMissing);
                modRepository.withdraw(mod.getId(), java.time.LocalDateTime.now(), "実ファイル欠損");
            }
        }
    }

    /**
     * 指定ディレクトリ内の、knownNames に含まれない通常ファイルを削除する共通処理。
     *
     * @param dir        走査対象ディレクトリ。存在しない場合は何もせず正常終了する
     *                   (初回起動直後など、まだディレクトリが作られていないケースを許容するため)
     * @param knownNames 削除してはいけないファイル名の集合
     * @param label      ログ出力用の種別名 (jar / サムネイル / 一時ファイル)
     *
     * <p>1ファイルの削除に失敗してもバッチ全体は止めず、警告ログを残して次のファイルへ進む。
     * ディレクトリの走査自体に失敗した場合も同様に、例外を外へ伝播させない。</p>
     */
    private void deleteUnknownFiles(Path dir, Set<String> knownNames, String label) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(Files::isRegularFile).forEach(path -> {
                if (!knownNames.contains(path.getFileName().toString())) {
                    try {
                        Files.delete(path);
                        log.info("孤児ファイルを削除しました ({}): {}", label, path.getFileName());
                    } catch (IOException e) {
                        log.warn("孤児ファイルの削除に失敗しました ({}): {}", label, path.getFileName(), e);
                    }
                }
            });
        } catch (IOException e) {
            log.warn("孤児ファイルの走査に失敗しました: {}", dir, e);
        }
    }
}
