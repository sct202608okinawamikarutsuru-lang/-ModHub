package com.modhub.exception;

/** 同一ハッシュのファイルが既に投稿されている場合に送出する。 */
public class DuplicateFileException extends RuntimeException {
    public DuplicateFileException(String message) {
        super(message);
    }
}
