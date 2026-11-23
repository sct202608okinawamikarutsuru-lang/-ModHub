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
 * MODダウンロードはファイルストリーム配信。物理ファイル欠損時は 404。
 */
@Controller
public class DownloadController {

    private final ModService modService;
    private final FileStorageService fileStorageService;

    public DownloadController(ModService modService, FileStorageService fileStorageService) {
        this.modService = modService;
        this.fileStorageService = fileStorageService;
    }

    @GetMapping("/mods/{id}/download")
    public ResponseEntity<Resource> download(@PathVariable Long id) throws IOException {
        Mod mod = modService.findById(id)
                .orElseThrow(() -> new FileNotFoundException("指定されたMODが見つかりません。"));
        Path filePath = fileStorageService.productionPath(mod.getStoredFileName(), false);
        if (!Files.exists(filePath)) {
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

    @GetMapping("/thumbnails/{filename}")
    public ResponseEntity<Resource> thumbnail(@PathVariable String filename) throws IOException {
        // ファイル名は UUID + 拡張子のみを想定し、パス区切り文字を除去する
        String safeName = filename.replaceAll("[/\\\\]", "");
        Path filePath = fileStorageService.productionPath(safeName, true);
        if (!Files.exists(filePath)) {
            throw new FileNotFoundException("サムネイルが見つかりません。");
        }
        String contentType = Files.probeContentType(filePath);
        if (contentType == null) {
            contentType = "application/octet-stream";
        }
        InputStreamResource resource = new InputStreamResource(Files.newInputStream(filePath));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .contentLength(Files.size(filePath))
                .body(resource);
    }
}
