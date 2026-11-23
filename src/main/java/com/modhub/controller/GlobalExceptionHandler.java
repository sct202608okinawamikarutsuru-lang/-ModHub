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
 * 全体エラーハンドリング (設計書 3.6)。
 * DBエラー時はトップ画面へ誘導する専用エラー画面を表示する。
 * ダウンロード時の物理ファイル欠損は 404 画面へルーティングする。
 */
@ControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(FileNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public String handleNotFound(FileNotFoundException e, Model model) {
        model.addAttribute("errorMessage", e.getMessage());
        return "error/404";
    }

    @ExceptionHandler(DataAccessException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public String handleDatabaseError(DataAccessException e, Model model) {
        log.error("データベースエラーが発生しました", e);
        model.addAttribute("errorMessage", "データベースエラーが発生しました。トップ画面へお戻りください。");
        return "error";
    }

    @ExceptionHandler(FileMoveFailedException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public String handleFileMoveFailed(FileMoveFailedException e, Model model) {
        log.error("ファイル移動エラーが発生しました", e);
        model.addAttribute("errorMessage", e.getMessage());
        return "error";
    }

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

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public String handleIllegalArgument(IllegalArgumentException e, Model model) {
        model.addAttribute("errorMessage", e.getMessage());
        return "error/404";
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public String handleGenericError(Exception e, Model model) {
        log.error("予期せぬエラーが発生しました", e);
        model.addAttribute("errorMessage", "予期せぬエラーが発生しました。トップ画面へお戻りください。");
        return "error";
    }
}

/** 403 画面への直接アクセス用。 */
@Controller
class ErrorPageController {

    @GetMapping("/403")
    public String forbidden() {
        return "error/403";
    }
}
