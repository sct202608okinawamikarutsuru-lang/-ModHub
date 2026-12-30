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
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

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
    private final long maxBytes;
    private final long minFreeBytes;
    private final boolean scanRequired;
    private final String scanner;

    public FileStorageService(@Value("${app.storage.dir:./uploads}") String storageDir,
                              @Value("${app.storage.max-bytes:536870912}") long maxBytes,
                              @Value("${app.storage.min-free-bytes:104857600}") long minFreeBytes,
                              @Value("${app.upload.scan-required:false}") boolean scanRequired,
                              @Value("${app.upload.scanner:}") String scanner) {
        if (maxBytes <= 0 || minFreeBytes < 0) throw new IllegalArgumentException("ストレージ容量設定が不正です。");
        this.maxBytes = maxBytes;
        this.minFreeBytes = minFreeBytes;
        this.scanRequired = scanRequired;
        this.scanner = scanner;
        this.baseDir = Path.of(storageDir).toAbsolutePath().normalize();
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
        return dot >= 0 ? filename.substring(dot).toLowerCase(Locale.ROOT) : "";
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
                in.transferTo(java.io.OutputStream.nullOutputStream());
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
        saveChecked(file, safePath(tmpDir, storedName));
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
        Path source = safePath(tmpDir, storedName);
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
            Files.deleteIfExists(safePath(tmpDir, storedName));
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
        saveChecked(file, safePath(pendingDir, storedName));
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
        Path source = safePath(pendingDir, storedName);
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
            Files.deleteIfExists(safePath(pendingDir, storedName));
        } catch (IOException e) {
            log.warn("審査待ちファイルの削除に失敗しました (夜間バッチで回収します): {}", storedName, e);
        }
    }

    /** 審査待ちファイルのパスを返す (管理者の内容確認ダウンロード用)。 */
    public Path pendingPath(String storedName) {
        return safePath(pendingDir, storedName);
    }

    public Path getPendingDir() {
        return pendingDir;
    }

    /** 本番ファイルのパスを返す。 */
    public Path productionPath(String storedName, boolean thumbnail) {
        return safePath(thumbnail ? thumbnailsDir : modsDir, storedName);
    }

    public Path getModsDir() {
        return modsDir;
    }

    public Path getThumbnailsDir() {
        return thumbnailsDir;
    }

    /** 同一プロセスの書込みを直列化し、実ファイルの総容量を制限する。 */
    private synchronized void saveChecked(MultipartFile file, Path target) throws IOException {
        long used = 0;
        try (Stream<Path> paths = Files.walk(baseDir)) {
            for (Path p : (Iterable<Path>) paths::iterator) {
                if (Files.isRegularFile(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    used = Math.addExact(used, Files.size(p));
                }
            }
        }
        long available = Files.getFileStore(baseDir).getUsableSpace();
        if (file.getSize() <= 0 || file.getSize() > maxBytes - used
                || available < minFreeBytes || file.getSize() > available - minFreeBytes) {
            throw new IllegalArgumentException("保存容量の上限に達しました。管理者にお問い合わせください。");
        }
        boolean created = false;
        boolean complete = false;
        try {
            Files.createFile(target);
            created = true;
            try (InputStream in = file.getInputStream();
                 var out = Files.newOutputStream(target)) {
                byte[] buffer = new byte[8192];
                long size = 0;
                int n;
                while ((n = in.read(buffer)) != -1) {
                    size += n;
                    if (size > file.getSize()) throw new IOException("ファイルサイズが不正です。");
                    out.write(buffer, 0, n);
                }
                if (size != file.getSize()) throw new IOException("ファイルサイズが不正です。");
            }
            validateStoredFile(target);
            complete = true;
        } finally {
            if (created && !complete) Files.deleteIfExists(target);
        }
    }

    /** 申請時および承認直前に呼び出す。スキャナが利用できない本番では公開しない。 */
    public void validateStoredFile(Path file) throws IOException {
        if (!Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("ファイルが見つかりません。");
        }
        UploadContentValidator.validate(file, extensionOf(file.getFileName().toString()));
        if (scanner.isBlank()) {
            if (scanRequired) throw new IllegalArgumentException("現在ファイル検査が利用できないため、アップロードを停止しています。");
            return;
        }
        Process process;
        try {
            // 管理者が設定した絶対パスの実行ファイルのみ。シェルを介さず、ファイル名を別引数で渡す。
            Path executable = Path.of(scanner);
            if (!executable.isAbsolute()) throw new IOException("invalid scanner path");
            process = new ProcessBuilder(executable.toString(), file.toAbsolutePath().toString())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException ex) {
            log.warn("ファイル検査を起動できません。");
            throw new IllegalArgumentException("現在ファイル検査が利用できません。");
        }
        try {
            if (!process.waitFor(60, TimeUnit.SECONDS) || process.exitValue() != 0) {
                throw new IllegalArgumentException("ファイル検査で安全性を確認できませんでした。");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("ファイル検査が中断されました。");
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private static Path safePath(Path directory, String name) {
        if (name == null || name.isBlank() || name.equals(".") || name.equals("..")
                || name.contains("/") || name.contains("\\") || name.contains(":")) {
            throw new IllegalArgumentException("不正なファイル名です。");
        }
        Path path = directory.resolve(name).normalize();
        if (!directory.equals(path.getParent())) throw new IllegalArgumentException("不正なファイル名です。");
        return path;
    }

    public Path getTmpDir() {
        return tmpDir;
    }
}
