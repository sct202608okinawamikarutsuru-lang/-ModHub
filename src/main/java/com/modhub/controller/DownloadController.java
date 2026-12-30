package com.modhub.controller;

import com.modhub.model.Mod;
import com.modhub.service.FileStorageService;
import com.modhub.service.ModService;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * ファイル配信コントローラ。
 *
 * <p>MOD 本体（.jar）のダウンロードと、サムネイル画像の配信を担う。
 * どちらもファイルをメモリに全て読み込まずストリームで返すことで、
 * 大きなファイルでもメモリ使用量を抑える。DB 上に記録はあっても
 * 物理ファイルが欠損している場合は {@link FileNotFoundException} を投げ、
 * {@code GlobalExceptionHandler} により 404 画面へ振り分ける。</p>
 */
@Controller
public class DownloadController {

    private final ModService modService;
    private final FileStorageService fileStorageService;

    public DownloadController(ModService modService, FileStorageService fileStorageService) {
        this.modService = modService;
        this.fileStorageService = fileStorageService;
    }

    /**
     * MOD 本体ファイルをダウンロードさせる。
     *
     * <p>MOD が存在しない場合と、レコードはあるが実ファイルが無い場合を
     * 区別して {@link FileNotFoundException} を投げる（いずれも最終的には 404 画面になるが、
     * メッセージで利用者／管理者が状況を判断できるようにするため）。</p>
     *
     * <p>ダウンロード時のファイル名は、ユーザーがアップロードした元の名前を優先し、
     * 無い場合はサーバ側の保存名を使う。日本語など非 ASCII 文字を含む名前でも
     * 文字化けしないよう、RFC 5987 形式（{@code filename*=UTF-8''...}）で
     * URL エンコードしてヘッダに載せる。なお {@link URLEncoder} は空白を
     * {@code +} に変換するが、ファイル名では空白として扱われないことがあるため
     * {@code %20} へ置き換えている。</p>
     *
     * @param id ダウンロード対象の MOD ID
     * @return jar ファイルを添付として返すレスポンス（Content-Length 付き）
     * @throws IOException ファイルの読み取りに失敗した場合
     */
    @GetMapping("/mods/{id}/download")
    public ResponseEntity<Resource> download(@PathVariable Long id) throws IOException {
        Mod mod = modService.findById(id)
                .orElseThrow(() -> new FileNotFoundException("指定されたMODが見つかりません。"));
        // 第2引数 false は「サムネイル用ディレクトリではない（MOD本体側）」を表す
        Path filePath = fileStorageService.productionPath(mod.getStoredFileName(), false);
        if (!Files.isRegularFile(filePath, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            throw new FileNotFoundException("MODの実ファイルが見つかりません。管理者にお問い合わせください。");
        }
        InputStreamResource resource = new InputStreamResource(Files.newInputStream(filePath));
        String encodedName = URLEncoder.encode(
                mod.getFileName() != null ? mod.getFileName() : mod.getStoredFileName(),
                StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/java-archive"))
                .contentLength(Files.size(filePath))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encodedName)
                .body(resource);
    }

    /**
     * サムネイル画像を配信する。
     *
     * <p>ダウンロードと違い添付ではなく画面表示用に返すため、
     * Content-Disposition は付けず、実際のファイルから判定した
     * Content-Type を使う（判定できない場合は汎用の octet-stream にフォールバック）。</p>
     *
     * @param filename サムネイルのファイル名（UUID + 拡張子を想定）
     * @return 画像ファイルを返すレスポンス
     * @throws IOException ファイルの読み取りに失敗した場合
     */
    @GetMapping("/thumbnails/{filename}")
    public ResponseEntity<Resource> thumbnail(@PathVariable String filename) throws IOException {
        // ファイル名は UUID + 拡張子のみを想定し、パス区切り文字を除去する。
        // これにより "../" 等を使った想定外ディレクトリへのアクセス（パストラバーサル）を防ぐ
        if (!filename.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\.(png|jpg|jpeg|webp)")) {
            throw new FileNotFoundException("サムネイルが見つかりません。");
        }
        if (!modService.isPublicThumbnail(filename)) throw new FileNotFoundException("サムネイルが見つかりません。");
        Path filePath = fileStorageService.productionPath(filename, true);
        if (!Files.exists(filePath)) {
            throw new FileNotFoundException("サムネイルが見つかりません。");
        }
        String contentType = switch (FileStorageService.extensionOf(filename)) {
            case ".png" -> "image/png";
            case ".jpg", ".jpeg" -> "image/jpeg";
            case ".webp" -> "image/webp";
            default -> throw new FileNotFoundException("サムネイルが見つかりません。");
        };
        InputStreamResource resource = new InputStreamResource(Files.newInputStream(filePath));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .contentLength(Files.size(filePath))
                .body(resource);
    }
}
