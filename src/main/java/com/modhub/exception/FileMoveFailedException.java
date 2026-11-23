package com.modhub.exception;

/** DB確定後の本番ディレクトリへのファイル移動に失敗した場合に送出する。 */
public class FileMoveFailedException extends RuntimeException {
    public FileMoveFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
