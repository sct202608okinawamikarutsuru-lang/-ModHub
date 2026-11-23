package com.modhub.batch;

import com.modhub.model.Mod;
import com.modhub.repository.ModRepository;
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
 * 2. cleanupOrphanModRecords: 実ファイルのない Mod レコードを削除する
 */
@Component
public class FileCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(FileCleanupScheduler.class);

    private final ModRepository modRepository;
    private final FileStorageService fileStorageService;

    public FileCleanupScheduler(ModRepository modRepository, FileStorageService fileStorageService) {
        this.modRepository = modRepository;
        this.fileStorageService = fileStorageService;
    }

    /** 毎日深夜 2時に実行する。 */
    @Scheduled(cron = "0 0 2 * * *")
    public void nightlyCleanup() {
        log.info("夜間クリーンアップを開始します");
        cleanupOrphanFiles();
        cleanupOrphanModRecords();
        log.info("夜間クリーンアップを終了しました");
    }

    /** DBに存在しない実ファイル (孤児ファイル) を削除する。 */
    @Transactional(readOnly = true)
    public void cleanupOrphanFiles() {
        Set<String> knownJarNames = new HashSet<>();
        Set<String> knownThumbnailNames = new HashSet<>();
        for (Mod mod : modRepository.findAll()) {
            knownJarNames.add(mod.getStoredFileName());
            if (mod.getThumbnailName() != null) {
                knownThumbnailNames.add(mod.getThumbnailName());
            }
        }
        deleteUnknownFiles(fileStorageService.getModsDir(), knownJarNames, "jar");
        deleteUnknownFiles(fileStorageService.getThumbnailsDir(), knownThumbnailNames, "サムネイル");
        deleteUnknownFiles(fileStorageService.getTmpDir(), Set.of(), "一時ファイル");
    }

    /** 実ファイル (.jar・サムネイル) のない Mod レコードをログ付きで削除する。 */
    @Transactional
    public void cleanupOrphanModRecords() {
        List<Mod> mods = modRepository.findAll();
        for (Mod mod : mods) {
            Path jarPath = fileStorageService.productionPath(mod.getStoredFileName(), false);
            boolean jarMissing = !Files.exists(jarPath);
            boolean thumbnailMissing = mod.getThumbnailName() != null
                    && !Files.exists(fileStorageService.productionPath(mod.getThumbnailName(), true));
            if (jarMissing || thumbnailMissing) {
                log.warn("実ファイルのない Mod レコードを削除します: id={} title={} jar欠損={} サムネイル欠損={}",
                        mod.getId(), mod.getTitle(), jarMissing, thumbnailMissing);
                modRepository.delete(mod);
            }
        }
    }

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
