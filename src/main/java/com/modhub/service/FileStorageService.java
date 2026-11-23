package com.modhub.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * ファイル保存を担当するサービス。
 * 設計書の「トランザクションとI/Oの分離」に従い、ファイル操作はすべて
 * トランザクション境界の外で行う。
 *
 * 配置:
 *   {app.storage.dir}/tmp/         一時ディレクトリ (投稿時の受け取り用)
 *   {app.storage.dir}/mods/        本番ディレクトリ (.jar)
 *   {app.storage.dir}/thumbnails/  本番ディレクトリ (サムネイル)
 * 保存ファイル名はシステム採番の UUID + 拡張子のみ (ディレクトリトラバーサル対策)。
 */
@Service
public class FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);

    private final Path baseDir;
    private final Path tmpDir;
    private final Path modsDir;
    private final Path thumbnailsDir;

    public FileStorageService(@Value("${app.storage.dir:./uploads}") String storageDir) {
        this.baseDir = Path.of(storageDir);
        this.tmpDir = baseDir.resolve("tmp");
        this.modsDir = baseDir.resolve("mods");
        this.thumbnailsDir = baseDir.resolve("thumbnails");
    }

    @PostConstruct
    public void init() throws IOException {
        Files.createDirectories(tmpDir);
        Files.createDirectories(modsDir);
        Files.createDirectories(thumbnailsDir);
        log.info("ファイル保存先を初期化しました: {}", baseDir.toAbsolutePath());
    }

    /** 元のファイル名から拡張子を抽出する (小文字化)。 */
    public static String extensionOf(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        return dot >= 0 ? filename.substring(dot).toLowerCase() : "";
    }

    /** 保存用のファイル名を UUID で採番する。 */
    public String generateStoredName(String originalFilename) {
        return UUID.randomUUID() + extensionOf(originalFilename);
    }

    /** アップロードされたファイルの SHA-256 ハッシュ (16進数64文字) を計算する。 */
    public String computeSha256(MultipartFile file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(file.getInputStream(), digest)) {
                in.readAllBytes();
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 が利用できません", e);
        }
    }

    /** 一時ディレクトリへ保存する。 */
    public void saveTemp(MultipartFile file, String storedName, boolean thumbnail) throws IOException {
        Path target = tmpDir.resolve(storedName);
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        log.debug("一時保存: {} ({} bytes)", target, file.getSize());
    }

    /** 一時ファイルを本番ディレクトリへ移動する。移動失敗時は例外を送出する。 */
    public void moveTempToProduction(String storedName, boolean thumbnail) throws IOException {
        Path source = tmpDir.resolve(storedName);
        Path target = productionPath(storedName, thumbnail);
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        log.debug("本番へ移動: {} -> {}", source, target);
    }

    /** 本番ディレクトリのファイルを削除する (存在しなくてもよい)。 */
    public void deleteProduction(String storedName, boolean thumbnail) {
        if (storedName == null) {
            return;
        }
        try {
            Files.deleteIfExists(productionPath(storedName, thumbnail));
        } catch (IOException e) {
            log.warn("本番ファイルの削除に失敗しました (夜間バッチで回収します): {}", storedName, e);
        }
    }

    /** 一時ファイルを削除する (存在しなくてもよい)。 */
    public void deleteTemp(String storedName) {
        if (storedName == null) {
            return;
        }
        try {
            Files.deleteIfExists(tmpDir.resolve(storedName));
        } catch (IOException e) {
            log.warn("一時ファイルの削除に失敗しました: {}", storedName, e);
        }
    }

    /** 本番ファイルのパスを返す。 */
    public Path productionPath(String storedName, boolean thumbnail) {
        return (thumbnail ? thumbnailsDir : modsDir).resolve(storedName);
    }

    public Path getModsDir() {
        return modsDir;
    }

    public Path getThumbnailsDir() {
        return thumbnailsDir;
    }

    public Path getTmpDir() {
        return tmpDir;
    }
}
