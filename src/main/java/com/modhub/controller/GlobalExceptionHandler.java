package com.modhub.controller;

import com.modhub.exception.FileMoveFailedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.io.FileNotFoundException;

/**
 * アプリ全体の例外ハンドリング (設計書 3.6)。
 *
 * <p>{@link ControllerAdvice} により、どのコントローラで発生した例外も
 * ここに集約され、例外の種類ごとに適切な HTTP ステータスとエラー画面へ
 * 振り分ける。これにより各コントローラに try-catch を散らさずに済む。</p>
 *
 * <p>振り分けの考え方：利用者側の問題（ファイルが無い、権限が無い）は
 * 専用の 404 / 403 画面へ、サーバ側の問題（DB エラー、ファイル移動失敗、
 * 予期せぬ例外）は汎用エラー画面へ誘導する。サーバ側の問題では内部情報を
 * 画面に出さず、詳細はログにのみ残す。</p>
 */
@ControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * 物理ファイルが見つからない場合のハンドラ（主にダウンロード／サムネイル配信）。
     * 例外メッセージは利用者向けに用意された文言のため、そのまま画面に渡す。
     */
    @ExceptionHandler(FileNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public String handleNotFound(FileNotFoundException e, Model model) {
        model.addAttribute("errorMessage", e.getMessage());
        return "error/404";
    }

    /**
     * データベースアクセス失敗時のハンドラ。
     * SQL や接続情報などの内部詳細を画面に漏らさないよう、表示文言は固定文にし、
     * 例外の詳細はログにのみ記録する。
     */
    @ExceptionHandler(DataAccessException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public String handleDatabaseError(DataAccessException e, Model model) {
        log.error("データベースエラーが発生しました", e);
        model.addAttribute("errorMessage", "データベースエラーが発生しました。トップ画面へお戻りください。");
        return "error";
    }

    /**
     * アップロードファイルの保存先への移動に失敗した場合のハンドラ。
     * この例外のメッセージは表示可能な内容として作られているため、そのまま渡す。
     */
    @ExceptionHandler(FileMoveFailedException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public String handleFileMoveFailed(FileMoveFailedException e, Model model) {
        log.error("ファイル移動エラーが発生しました", e);
        model.addAttribute("errorMessage", e.getMessage());
        return "error";
    }

    /**
     * アプリ独自の権限チェック等が投げる {@link SecurityException} 用のハンドラ。
     * Spring Security の {@link AccessDeniedException} とは別物である点に注意
     * （そちらは {@link #handleAccessDenied(AccessDeniedException, Model)} で処理する）。
     */
    @ExceptionHandler(SecurityException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public String handleForbidden(SecurityException e, Model model) {
        model.addAttribute("errorMessage", e.getMessage());
        return "error/403";
    }

    /**
     * @PreAuthorize による所有権チェックの失敗は AccessDeniedException
     * (java.lang.SecurityException ではない) として投げられるため、別途処理する。
     */
    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public String handleAccessDenied(AccessDeniedException e, Model model) {
        model.addAttribute("errorMessage", "この操作を行う権限がありません。");
        return "error/403";
    }

    /**
     * 不正な ID 指定などによる {@link IllegalArgumentException} 用のハンドラ。
     * 本アプリでは主に「指定された MOD が存在しない」ケースで使われるため、
     * 400 ではなく 404 として扱う。ただし各コントローラ内で捕捉済みのもの
     * （フォーム再表示やフラッシュ属性での表示）はここには到達しない。
     */
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public String handleIllegalArgument(IllegalArgumentException e, Model model) {
        model.addAttribute("errorMessage", e.getMessage());
        return "error/404";
    }

    /**
     * 上記のいずれにも当てはまらない予期せぬ例外の最終受け皿（フォールバック）。
     * 原因の特定に必要な情報はログに残し、画面には固定文のみを表示する。
     * より具体的なハンドラが優先されるため、このメソッドに来るのは想定外のケースのみ。
     */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public String handleGenericError(Exception e, Model model) {
        log.error("予期せぬエラーが発生しました", e);
        model.addAttribute("errorMessage", "予期せぬエラーが発生しました。トップ画面へお戻りください。");
        return "error";
    }
}

/**
 * 403 画面への直接アクセス用コントローラ。
 * 例外を経由せず URL から直接 403 テンプレートを表示したい場合に使う。
 */
@Controller
class ErrorPageController {

    /** 403 エラー画面を表示する。 */
    @GetMapping("/403")
    public String forbidden() {
        return "error/403";
    }
}
