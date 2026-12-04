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
 *   {app.storage.dir}/pending/     審査待ちディレクトリ (アップロード申請の隔離領域)
 *   {app.storage.dir}/mods/        本番ディレクトリ (.jar)
 *   {app.storage.dir}/thumbnails/  本番ディレクトリ (サムネイル)
 * 保存ファイル名はシステム採番の UUID + 拡張子のみ (ディレクトリトラバーサル対策)。
 */
@Service
public class FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);

    private final Path baseDir;
    private final Path tmpDir;
    private final Path pendingDir;
    private final Path modsDir;
    private final Path thumbnailsDir;

    public FileStorageService(@Value("${app.storage.dir:./uploads}") String storageDir) {
        this.baseDir = Path.of(storageDir);
        this.tmpDir = baseDir.resolve("tmp");
        this.pendingDir = baseDir.resolve("pending");
        this.modsDir = baseDir.resolve("mods");
        this.thumbnailsDir = baseDir.resolve("thumbnails");
    }

    /**
     * 起動時に保存用ディレクトリ一式を作成する。
     * 保存処理のたびに存在確認するのではなく、起動時に一度だけ用意することで、
     * 設定ミス (書き込み不可など) をアプリ起動時点で検出できるようにしている。
     */
    @PostConstruct
    public void init() throws IOException {
        Files.createDirectories(tmpDir);
        Files.createDirectories(pendingDir);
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

    /**
     * 保存用のファイル名を UUID で採番する。
     * ユーザーが付けた元のファイル名を保存名に使わないのは、
     * 同名衝突の回避に加え、"../" 等を含む名前による
     * ディレクトリトラバーサルを防ぐため。元の名前は DB 側に別途保持する。
     *
     * @param originalFilename 元のファイル名 (拡張子の抽出にのみ使う)
     * @return "UUID + 小文字化した拡張子" の保存名
     */
    public String generateStoredName(String originalFilename) {
        return UUID.randomUUID() + extensionOf(originalFilename);
    }

    /**
     * アップロードされたファイルの SHA-256 ハッシュ (16進数64文字) を計算する。
     * 同一ファイルの二重投稿を検出するための指紋として使う (呼び出し側で一意チェックする)。
     *
     * @param file ハッシュ対象のアップロードファイル
     * @return SHA-256 の16進数文字列 (64文字)
     * @throws IOException ファイルの読み取りに失敗した場合
     */
    public String computeSha256(MultipartFile file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            // DigestInputStream で読みながら逐次ハッシュ化し、ファイル全体をメモリに載せない
            try (InputStream in = new DigestInputStream(file.getInputStream(), digest)) {
                in.readAllBytes();
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 は Java 標準で必ず提供されるため、通常ここには到達しない
            throw new IllegalStateException("SHA-256 が利用できません", e);
        }
    }

    /**
     * 一時ディレクトリへ保存する。
     * いきなり本番へ置かないのは、DB保存が失敗した投稿のファイルを
     * 本番に残さないため (流れの全体像は ModService の投稿処理を参照)。
     * なお {@code thumbnail} 引数は保存先の振り分けに使わず、呼び出し側の
     * 意味付け (jar かサムネイルか) を揃えるために受け取っている。
     *
     * @param file アップロードされたファイル
     * @param storedName {@link #generateStoredName(String)} で採番した保存名
     * @param thumbnail サムネイルかどうか (一時保存では保存先は変わらない)
     * @throws IOException 書き込みに失敗した場合 (呼び出し側で一時ファイルの後始末を行う)
     */
    public void saveTemp(MultipartFile file, String storedName, boolean thumbnail) throws IOException {
        Path target = tmpDir.resolve(storedName);
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        log.debug("一時保存: {} ({} bytes)", target, file.getSize());
    }

    /**
     * 一時ファイルを本番ディレクトリへ移動する。移動失敗時は例外を送出する。
     * 削除系メソッドと違いここで例外を飲まないのは、移動の成否によって
     * 呼び出し側が補償処理 (DBレコードの削除や巻き戻し) を行う必要があるため。
     * 一時・本番は同一ストレージ配下のため、通常はコピーでなく移動として処理される。
     *
     * @param storedName 移動対象の保存名
     * @param thumbnail true ならサムネイル用、false なら .jar 用ディレクトリへ移動する
     * @throws IOException 移動に失敗した場合
     */
    public void moveTempToProduction(String storedName, boolean thumbnail) throws IOException {
        Path source = tmpDir.resolve(storedName);
        Path target = productionPath(storedName, thumbnail);
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        log.debug("本番へ移動: {} -> {}", source, target);
    }

    /**
     * 本番ディレクトリのファイルを削除する (存在しなくてもよい)。
     * 削除失敗時に例外を投げずログのみに留めるのは意図的:
     * 呼び出し側では多くの場合 DB 側の処理が完了済みであり、ここで例外を投げると
     * 「DBは消えたのに処理全体が失敗扱い」になってしまうため。
     * 消し損ねたファイルは孤児ファイルとして夜間バッチが回収する前提。
     *
     * @param storedName 保存名 (null の場合は何もしない。サムネイル無しの Mod 等を想定)
     * @param thumbnail true ならサムネイル用、false なら .jar 用ディレクトリを対象にする
     */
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

    // ------------------------------------------------------------------
    // 審査待ちディレクトリ (アップロード申請の隔離領域)
    // ------------------------------------------------------------------

    /**
     * 審査待ちディレクトリへ保存する。
     * アップロード申請で受け取ったファイルは、承認されるまで本番とは別の
     * 隔離領域に置き、ダウンロード対象にも一覧にも出ないようにする。
     * jar とサムネイルは同じディレクトリに置く (保存名は UUID で一意)。
     *
     * @param file アップロードされたファイル
     * @param storedName {@link #generateStoredName(String)} で採番した保存名
     * @throws IOException 書き込みに失敗した場合 (呼び出し側で後始末を行う)
     */
    public void savePending(MultipartFile file, String storedName) throws IOException {
        Path target = pendingDir.resolve(storedName);
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        log.debug("審査待ちへ保存: {} ({} bytes)", target, file.getSize());
    }

    /**
     * 審査待ちファイルを本番ディレクトリへ移動する (承認時の公開処理)。
     * 移動失敗時は例外を送出する。呼び出し側が補償処理 (Mod レコードの削除等) を
     * 行う前提である点は {@link #moveTempToProduction(String, boolean)} と同じ。
     *
     * @param storedName 移動対象の保存名
     * @param thumbnail true ならサムネイル用、false なら .jar 用ディレクトリへ移動する
     * @throws IOException 移動に失敗した場合
     */
    public void movePendingToProduction(String storedName, boolean thumbnail) throws IOException {
        Path source = pendingDir.resolve(storedName);
        Path target = productionPath(storedName, thumbnail);
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        log.debug("審査待ちから本番へ移動: {} -> {}", source, target);
    }

    /**
     * 審査待ちファイルを削除する (存在しなくてもよい)。
     * 却下時の後始末用。例外を飲む理由は {@link #deleteProduction(String, boolean)} と同じで、
     * 消し損ねたファイルは夜間バッチが回収する前提。
     *
     * @param storedName 保存名 (null の場合は何もしない)
     */
    public void deletePending(String storedName) {
        if (storedName == null) {
            return;
        }
        try {
            Files.deleteIfExists(pendingDir.resolve(storedName));
        } catch (IOException e) {
            log.warn("審査待ちファイルの削除に失敗しました (夜間バッチで回収します): {}", storedName, e);
        }
    }

    /** 審査待ちファイルのパスを返す (管理者の内容確認ダウンロード用)。 */
    public Path pendingPath(String storedName) {
        return pendingDir.resolve(storedName);
    }

    public Path getPendingDir() {
        return pendingDir;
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
